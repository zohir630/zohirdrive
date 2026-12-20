package com.anro.drive

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.text.Normalizer
import java.util.Locale

class AnroApp : Application() {
    companion object {
        lateinit var instance: AnroApp
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        Speaker.init(this)
        Brain.start()
    }
}

/** সেটিংস */
object Prefs {
    private fun sp() = AnroApp.instance.getSharedPreferences("anro", Context.MODE_PRIVATE)

    var wake: Boolean
        get() = sp().getBoolean("wake", true)
        set(v) { sp().edit().putBoolean("wake", v).apply() }

    var muteBeep: Boolean
        get() = sp().getBoolean("mute", true)
        set(v) { sp().edit().putBoolean("mute", v).apply() }
}

/** স্ক্রিনে লগ/স্ট্যাটাস দেখানোর জন্য */
object Bus {
    private val lines = ArrayDeque<String>()
        @Volatile var status: String = "বন্ধ"
        private set
    var onChange: (() -> Unit)? = null

    fun add(s: String) {
        synchronized(lines) {
            lines.addLast(s)
            while (lines.size > 80) lines.removeFirst()
        }
        ping()
    }

    fun setStatus(s: String) {
        status = s
        ping()
    }

    fun text(): String = synchronized(lines) { lines.joinToString("\n") }

    private fun ping() {
        Handler(Looper.getMainLooper()).post { onChange?.invoke() }
    }
}

/** বাংলা কণ্ঠে কথা বলা */
object Speaker {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val pending = ArrayDeque<String>()
    private val main = Handler(Looper.getMainLooper())

    @Volatile var speaking = false
    var onFinished: (() -> Unit)? = null

    fun init(ctx: Context) {
        if (tts != null) return
        var engine: TextToSpeech? = null
        engine = TextToSpeech(ctx.applicationContext) { status ->
            val t = engine
            if (status == TextToSpeech.SUCCESS && t != null) {
                val r = t.setLanguage(Locale("bn", "BD"))
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    t.setLanguage(Locale.US)
                }
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { speaking = true }
                    override fun onDone(utteranceId: String?) { finished() }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { finished() }
                })
                ready = true
                while (pending.isNotEmpty()) say(pending.removeFirst())
            }
        }
        tts = engine
    }

    fun say(text: String) {
        val t = tts
        if (t == null || !ready) {
            pending.addLast(text)
            return
        }
        speaking = true
        val r = t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u" + System.nanoTime())
        if (r != TextToSpeech.SUCCESS) finished()
    }

    private fun finished() {
        speaking = false
        main.post { onFinished?.invoke() }
    }
}

/** বাংলা/ইংরেজি টেক্সট সাফ করা ও মেলানো */
object Text {
    private const val BN_DIGITS = "০১২৩৪৫৬৭৮৯"
    private const val PUNCT = "।,.?!;:\"'()[]{}-–—_/\\|…“”‘’"

    fun norm(s: String): String {
        val n = Normalizer.normalize(s, Normalizer.Form.NFC)
            .replace("\u200c", "")
            .replace("\u200d", "")
        val sb = StringBuilder()
        for (ch in n.lowercase(Locale.ROOT)) {
            val d = BN_DIGITS.indexOf(ch)
            when {
                d >= 0 -> sb.append(('0'.code + d).toChar())
                ch in PUNCT -> sb.append(' ')
                else -> sb.append(ch)
            }
        }
        return sb.toString().trim().replace(Regex("\\s+"), " ")
    }

    fun bn(s: String): String =
        s.map { if (it in '0'..'9') BN_DIGITS[it - '0'] else it }.joinToString("")

    fun lev(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            val tmp = prev; prev = cur; cur = tmp
        }
        return prev[b.length]
    }

    fun sim(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        return 1.0 - lev(a, b).toDouble() / maxOf(a.length, b.length)
    }

    /** t যদি prefix দিয়ে শুরু হয়, বাকি অংশ ফেরত দেয় */
    fun stripPrefix(t: String, prefixes: List<String>): String? {
        for (p in prefixes) {
            if (t == p) return ""
            if (t.startsWith("$p ")) return t.substring(p.length + 1).trim()
        }
        return null
    }

    fun stripWords(t: String, words: Set<String>): String =
        t.split(" ").filter { it.isNotBlank() && it !in words }.joinToString(" ")
}
