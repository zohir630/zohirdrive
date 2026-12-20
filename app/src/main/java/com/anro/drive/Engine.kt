package com.anro.drive

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import java.util.Calendar

/**
 * কমান্ড বোঝা ও চালানো।
 * ক্রম: (১) বুঝিনি-র পর ব্যাখ্যা শেখা → (২) শেখাও/মনে রাখো/ভুলে যাও → (৩) শেখা স্কিল (ফাজি মিল)
 *       → (৪) বিল্ট-ইন কমান্ড → (৫) না বুঝলে জিজ্ঞেস করে শিখে নেওয়া
 */
object Engine {
    @Volatile var awaiting: String? = null
    private val ctx: Context get() = AnroApp.instance

    private val TEACH = listOf("শেখো", "শিখো", "শিখে নাও", "শেখ", "শিখ", "learn", "teach")
    private val SEP = listOf("মানে", "হলে", "বললে", "means")
    private val REMEMBER = listOf("মনে রাখো", "মনে রাখ", "remember")
    private val FORGET = listOf("ভুলে যাও", "forget")
    private val CANCEL = setOf("থাক", "বাদ দাও", "বাদ", "না", "cancel")

    private val OPEN_VERBS = setOf("খোলো", "খুলো", "খোল", "খুলুন", "ওপেন", "open", "launch", "চালাও", "চালু", "যাও")
    private val FILLER = setOf("করো", "কর", "দাও", "দিন", "start", "স্টার্ট", "এ", "একটা", "please", "প্লিজ")
    private val OPEN_WORDS = OPEN_VERBS + FILLER
    private val CALL_WORDS = setOf("কল", "করো", "কর", "দাও", "ফোন", "call", "এ", "একটা")
    private val SEARCH_WORDS = setOf("সার্চ", "search", "খুঁজো", "খোঁজো", "গুগলে", "গুগল", "করো", "কর", "দাও", "এ", "নিয়ে")
    private val YT_WORDS = OPEN_WORDS + setOf("ইউটিউবে", "ইউটিউব", "youtube", "চালু", "খোঁজো", "খুঁজো", "সার্চ", "search", "play", "প্লে", "দেখাও", "থেকে")
    private val CLICK_WORDS = setOf("ক্লিক", "ট্যাপ", "চাপো", "চাপ", "click", "tap", "করো", "কর", "দাও", "এ", "তে", "বাটনে", "বাটন")

    /** বাংলা নাম → অ্যাপের ইংরেজি নাম */
    private val BN_APPS = mapOf(
        "ফেসবুক" to "facebook", "ইউটিউব" to "youtube", "হোয়াটসঅ্যাপ" to "whatsapp",
        "হোয়াটসএপ" to "whatsapp", "ক্যামেরা" to "camera", "ম্যাসেঞ্জার" to "messenger",
        "মেসেঞ্জার" to "messenger", "ক্রোম" to "chrome", "গুগল" to "google",
        "টেলিগ্রাম" to "telegram", "বিকাশ" to "bkash", "নগদ" to "nagad", "রকেট" to "rocket",
        "সেটিংস" to "settings", "গ্যালারি" to "gallery", "ফোন" to "phone", "মেসেজ" to "messages",
        "ক্যালকুলেটর" to "calculator", "ঘড়ি" to "clock", "ম্যাপ" to "maps", "ইমো" to "imo",
        "টিকটক" to "tiktok", "ইনস্টাগ্রাম" to "instagram", "জিমেইল" to "gmail", "প্লে স্টোর" to "play store"
    )

    // ───────────────────────── প্রধান প্রবেশপথ ─────────────────────────

    fun process(raw: String) {
        val t = Text.norm(raw)
        val reply = try {
            route(t)
        } catch (e: SecurityException) {
            "এই কাজের অনুমতি দেওয়া নেই"
        } catch (e: Exception) {
            "একটা সমস্যা হয়েছে"
        }
        Bus.add("🗣 $raw")
        Bus.add("🤖 $reply")
        Brain.log(t, reply)
        Speaker.say(reply)
    }

    private fun route(t: String): String {
        if (t.isBlank()) return "আবার বলুন"

        // (১) আগের বার না বুঝলে এখন ব্যাখ্যা শুনছি
        awaiting?.let { orig ->
            awaiting = null
            if (t in CANCEL) return "ঠিক আছে"
            val r = run(t, 0) ?: return "এটাও বুঝিনি। পরে শিখিয়ে দেবেন"
            Brain.learnSkill(orig, t)
            return "শিখে নিলাম। $r"
        }

        // (২) শেখাও: "শেখো গান ছাড়ো মানে ইউটিউবে গান চালাও"
        Text.stripPrefix(t, TEACH)?.let { rest ->
            val padded = " $rest "
            var best = -1
            var bestSep = ""
            for (s in SEP) {
                val i = padded.indexOf(" $s ")
                if (i > 0 && (best < 0 || i < best)) { best = i; bestSep = s }
            }
            if (best < 0) return "এভাবে বলুন: শেখো, আপনার কথা, মানে, কাজ"
            val trig = padded.substring(1, best).trim()
            val cmd = padded.substring(best + bestSep.length + 2).trim()
            if (trig.isEmpty() || cmd.isEmpty()) return "কী শিখব বুঝলাম না"
            if (!Brain.learnSkill(trig, cmd)) return "ক্লাউডে যুক্ত নই, তাই শিখতে পারলাম না"
            return "শিখে নিলাম। এখন থেকে $trig বললে $cmd করব"
        }

        // মনে রাখো: "মনে রাখো আমার গাড়ির নম্বর হলো ১২৩৪"
        Text.stripPrefix(t, REMEMBER)?.let { rest ->
            if (rest.isBlank()) return "কী মনে রাখব?"
            val m = Regex("^(.+?)\\s+(হলো|হল|হচ্ছে|is)\\s+(.+)$").find(rest)
            val (k, v) = if (m != null) m.groupValues[1] to m.groupValues[3]
            else ("নোট " + System.currentTimeMillis()) to rest
            return if (Brain.remember(k, v)) "মনে রাখলাম" else "ক্লাউডে যুক্ত নই"
        }

        // ভুলে যাও
        Text.stripPrefix(t, FORGET)?.let { rest ->
            return if (Brain.forgetSkill(rest)) "ভুলে গেলাম" else "এটা শিখিনি"
        }

        // কী কী শিখেছ
        if (t.contains("কী কী শিখেছ") || t.contains("কি কি শিখেছ")) {
            val s = Brain.skills
            if (s.isEmpty()) return "এখনো কিছু শেখাননি"
            val top = s.sortedByDescending { it.count }.take(5).joinToString(", ") { it.trigger }
            return "${Text.bn(s.size.toString())}টা জিনিস শিখেছি। যেমন: $top"
        }

        // মনে রাখা তথ্য খোঁজা: "আমার গাড়ির নম্বর কত"
        if (Brain.facts.isNotEmpty()) {
            val q = Regex("^(.+?)\\s+(কী|কি|কত|কোনটা|কে|কোথায়|কখন)$").find(t)?.groupValues?.get(1)
            if (q != null) {
                val f = Brain.facts.entries
                    .map { it to Text.sim(it.key, q) }
                    .filter { it.second >= 0.75 }
                    .maxByOrNull { it.second }
                if (f != null) return "${f.first.key} হলো ${f.first.value}"
            }
        }

        // (৩)+(৪) স্কিল বা বিল্ট-ইন
        run(t, 0)?.let { return it }

        // (৫) বুঝিনি → জিজ্ঞেস করে শিখব
        awaiting = t
        return "বুঝিনি। এটা শুনলে কী করব? বলে দিন, আমি শিখে নেব"
    }

    // ───────────────────────── স্কিল + বিল্ট-ইন ─────────────────────────

    private fun run(t: String, depth: Int): String? {
        if (depth > 3) return null
        val hit = Brain.skills
            .map { it to Text.sim(it.trigger, t) }
            .filter { it.second >= 0.8 }
            .maxWithOrNull(compareBy<Pair<Brain.Skill, Double>>({ it.second }, { it.first.count }))
        if (hit != null) {
            Brain.bump(hit.first.id)
            return chain(hit.first.command, depth + 1)
        }
        return builtin(t)
    }

    private fun chain(cmd: String, depth: Int): String {
        val parts = cmd.split(Regex("\\s+(তারপর|এরপর|then)\\s+"))
        val out = parts.mapNotNull { run(Text.norm(it), depth) }
        return out.joinToString(". ").ifBlank { "করা গেল না" }
    }

    private fun builtin(t: String): String? {
        val w = t.split(" ").filter { it.isNotBlank() }
        fun has(vararg k: String) = k.any { t.contains(it) }

        if (has("ঘুমাও", "চুপ হও", "বন্ধ হও", "stop listening")) {
            ListenService.stop(ctx)
            return "ঠিক আছে, ঘুমাচ্ছি"
        }

        if (has("টর্চ", "torch", "flashlight", "ফ্ল্যাশলাইট", "ফ্লাশ")) {
            return torch(!has("নিভা", "নেভা", "বন্ধ", "off"))
        }

        if (has("কয়টা বাজে", "কটা বাজে", "সময় কত", "what time")) return timeText()
        if (has("তারিখ", "কি বার", "কী বার", "what date")) return dateText()

        if (has("আওয়াজ", "ভলিউম", "volume", "সাউন্ড")) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val dir = when {
                has("বাড়া", "বেশি", "increase") -> AudioManager.ADJUST_RAISE
                has("কমা", "কম", "decrease") -> AudioManager.ADJUST_LOWER
                has("মিউট", "বন্ধ", "mute") -> AudioManager.ADJUST_MUTE
                else -> return "আওয়াজ বাড়াব না কমাব?"
            }
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
            return "ঠিক আছে"
        }

        // স্ক্রিন নিয়ন্ত্রণ (Accessibility)
        if (has("হোম", "পিছনে", "পেছনে", "ব্যাক", "রিসেন্ট", "নোটিফিকেশন", "লক করো", "স্ক্রিন লক",
                "স্ক্রল", "স্ক্রিনে কী", "স্ক্রিন পড়ো", "ক্লিক", "ট্যাপ", "চাপো", "লেখো", "টাইপ")
        ) {
            val acc = AnroAccessibility.instance
                ?: return "এর জন্য অ্যাক্সেসিবিলিটি চালু করতে হবে। অ্যাপের অ্যাক্সেসিবিলিটি বোতাম চাপুন"
            return when {
                has("হোম") -> { acc.global(AccessibilityService.GLOBAL_ACTION_HOME); "হোমে এলাম" }
                has("পিছনে", "পেছনে", "ব্যাক") -> { acc.global(AccessibilityService.GLOBAL_ACTION_BACK); "পিছনে গেলাম" }
                has("রিসেন্ট") -> { acc.global(AccessibilityService.GLOBAL_ACTION_RECENTS); "সাম্প্রতিক অ্যাপ দেখাচ্ছি" }
                has("নোটিফিকেশন") -> { acc.global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS); "নোটিফিকেশন খুললাম" }
                has("লক করো", "স্ক্রিন লক") ->
                    if (Build.VERSION.SDK_INT >= 28) {
                        acc.global(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN); "স্ক্রিন লক করলাম"
                    } else "এই ফোনে লক করা যাবে না"
                has("স্ক্রিনে কী", "স্ক্রিন পড়ো") -> acc.readScreen()
                has("স্ক্রল") ->
                    if (acc.scroll(!has("উপরে", "আপ"))) "স্ক্রল করলাম" else "স্ক্রল করার কিছু পেলাম না"
                has("লেখো", "টাইপ") -> {
                    val txt = Text.stripPrefix(t, listOf("লেখো", "টাইপ করো", "টাইপ", "type"))
                        ?: Text.stripWords(t, setOf("লেখো", "টাইপ", "করো"))
                    if (txt.isBlank()) "কী লিখব?"
                    else if (acc.typeText(txt)) "লিখলাম" else "লেখার ঘর পেলাম না"
                }
                else -> {
                    val target = Text.stripWords(t, CLICK_WORDS)
                    if (target.isBlank()) "কোথায় ক্লিক করব?"
                    else if (acc.clickText(target)) "ক্লিক করলাম"
                    else "'$target' স্ক্রিনে পেলাম না"
                }
            }
        }

        // কল
        if (has("কল করো", "কল দাও", "ফোন করো", "call ", "কল কর")) {
            val target = Text.stripWords(t, CALL_WORDS).removeSuffix("কে").trim()
            if (target.isBlank()) return "কাকে কল করব?"
            val digits = target.replace(" ", "")
            if (Regex("^\\+?[0-9]{6,}$").matches(digits)) return dial(digits, digits)
            val c = findContact(target) ?: return "'$target' নামে কাউকে পেলাম না"
            return dial(c.second, c.first)
        }

        // ইউটিউব সার্চ/প্লে
        if (has("ইউটিউব", "youtube")) {
            val q = Text.stripWords(t, YT_WORDS)
            if (q.isNotBlank()) {
                openUrl("https://www.youtube.com/results?search_query=" + Uri.encode(q))
                return "ইউটিউবে $q খুঁজছি"
            }
        }

        // গুগল সার্চ
        if (has("সার্চ", "খুঁজো", "খোঁজো", "গুগলে", "search")) {
            val q = Text.stripWords(t, SEARCH_WORDS)
            if (q.isBlank()) return "কী খুঁজব?"
            openUrl("https://www.google.com/search?q=" + Uri.encode(q))
            return "$q খুঁজছি"
        }

        // সেটিংস
        if (has("ওয়াইফাই", "wifi", "ওয়াই ফাই")) { startAct(Intent(Settings.ACTION_WIFI_SETTINGS)); return "ওয়াইফাই সেটিংস খুললাম" }
        if (has("ব্লুটুথ", "bluetooth")) { startAct(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); return "ব্লুটুথ সেটিংস খুললাম" }

        // অ্যাপ খোলা
        if (w.any { it in OPEN_VERBS }) {
            val name = Text.stripWords(t, OPEN_WORDS)
            if (name.isNotBlank()) {
                val r = findApp(name) ?: return "'$name' নামে অ্যাপ পেলাম না"
                return launch(r.first)
            }
        }
        // শুধু অ্যাপের নাম বললেও খুলবে
        if (w.size <= 3) {
            val r = findApp(t)
            if (r != null && r.second >= 0.85) return launch(r.first)
        }

        if (has("তুমি কে", "তোমার নাম", "who are you")) return "আমি আনরো ড্রাইভ, আপনার ভয়েস সহকারী"
        if (has("আসসালামু", "সালাম", "হ্যালো", "hello")) return "ওয়ালাইকুম আসসালাম, বলুন"

        return null
    }

    // ───────────────────────── কাজের ফাংশন ─────────────────────────

    private fun startAct(i: Intent) {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun openUrl(url: String) = startAct(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    private fun findApp(name: String): Pair<ResolveInfo, Double>? {
        val pm = ctx.packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(q, 0)
        val en = BN_APPS.entries
            .filter { name.startsWith(it.key) }
            .maxByOrNull { it.key.length }?.value ?: name
        var best: ResolveInfo? = null
        var bs = 0.0
        for (ri in apps) {
            val label = ri.loadLabel(pm).toString().lowercase()
            val pkg = ri.activityInfo.packageName.lowercase()
            var s = 0.0
            for (c in listOf(name, en)) {
                val v = when {
                    label == c -> 1.0
                    c.length >= 3 && label.contains(c) -> 0.9
                    c.length >= 4 && pkg.contains(c) -> 0.8
                    else -> Text.sim(label, c)
                }
                if (v > s) s = v
            }
            if (s > bs) { bs = s; best = ri }
        }
        return if (best != null && bs >= 0.6) best to bs else null
    }

    private fun launch(ri: ResolveInfo): String {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setClassName(ri.activityInfo.packageName, ri.activityInfo.name)
        startAct(i)
        return "${ri.loadLabel(pm)} খুলছি"
    }

    private fun findContact(name: String): Pair<String, String>? {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val cols = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        var best: Pair<String, String>? = null
        var bs = 0.0
        ctx.contentResolver.query(uri, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val n = c.getString(0) ?: continue
                val num = c.getString(1) ?: continue
                val ln = Text.norm(n)
                val s = if (ln.contains(name)) 0.95 else Text.sim(ln, name)
                if (s > bs) { bs = s; best = n to num }
            }
        }
        return if (bs >= 0.7) best else null
    }

    private fun dial(number: String, label: String): String {
        val granted = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        startAct(Intent(if (granted) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))
        return "$label কে কল করছি"
    }

    private fun torch(on: Boolean): String {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "এই ফোনে ফ্ল্যাশ পেলাম না"
        cm.setTorchMode(id, on)
        return if (on) "টর্চ জ্বালালাম" else "টর্চ নিভালাম"
    }

    private fun timeText(): String {
        val c = Calendar.getInstance()
        val h24 = c.get(Calendar.HOUR_OF_DAY)
        val m = c.get(Calendar.MINUTE)
        val p = when (h24) {
            in 4..5 -> "ভোর"
            in 6..11 -> "সকাল"
            in 12..14 -> "দুপুর"
            in 15..16 -> "বিকাল"
            in 17..18 -> "সন্ধ্যা"
            else -> "রাত"
        }
        var h = h24 % 12
        if (h == 0) h = 12
        return "এখন $p ${Text.bn(h.toString())}টা ${Text.bn(m.toString())} মিনিট"
    }

    private fun dateText(): String {
        val days = arrayOf("রবিবার", "সোমবার", "মঙ্গলবার", "বুধবার", "বৃহস্পতিবার", "শুক্রবার", "শনিবার")
        val months = arrayOf("জানুয়ারি", "ফেব্রুয়ারি", "মার্চ", "এপ্রিল", "মে", "জুন", "জুলাই", "আগস্ট", "সেপ্টেম্বর", "অক্টোবর", "নভেম্বর", "ডিসেম্বর")
        val c = Calendar.getInstance()
        return "আজ ${days[c.get(Calendar.DAY_OF_WEEK) - 1]}, " +
            "${Text.bn(c.get(Calendar.DAY_OF_MONTH).toString())} ${months[c.get(Calendar.MONTH)]} " +
            Text.bn(c.get(Calendar.YEAR).toString())
    }
}
