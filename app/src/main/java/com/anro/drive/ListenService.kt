package com.anro.drive

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * ফোরগ্রাউন্ড সার্ভিস: স্ক্রিন বন্ধ/লক থাকলেও মাইকে শুনতে থাকে।
 * "আনরো" বলে ডাকলে (বা ওয়েক ওয়ার্ড বন্ধ থাকলে সরাসরি) কমান্ড Engine-এ যায়।
 */
class ListenService : Service(), RecognitionListener {

    companion object {
        const val ACTION_STOP = "com.anro.drive.STOP"
        @Volatile var running = false

        fun start(c: Context) {
            val i = Intent(c, ListenService::class.java)
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, ListenService::class.java))
        }

        private val WAKE = setOf("আনরো", "অনরো", "এনরো", "আনরু", "অ্যানরো", "anro", "anrodrive", "andro")
    }

    private val h = Handler(Looper.getMainLooper())
    private val starter = Runnable { startListening() }
    private var recognizer: SpeechRecognizer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var windowUntil = 0L
    private var muted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(1, n)
        }
        running = true
        Bus.setStatus("শুনছি…")
        Bus.add("🎙 আনরো ড্রাইভ চালু")

        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "anro:listen").also { it.acquire() }

        setBeepMuted(true)

        Speaker.onFinished = {
            windowUntil = SystemClock.elapsedRealtime() + 8000
            restartSoon(400)
        }
        Speaker.say("আনরো ড্রাইভ চালু হয়েছে")
        restartSoon(6000) // TTS কাজ না করলেও যেন শোনা শুরু হয়
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        h.removeCallbacksAndMessages(null)
        try { recognizer?.destroy() } catch (e: Exception) {}
        recognizer = null
        Speaker.onFinished = null
        setBeepMuted(false)
        try { wakeLock?.release() } catch (e: Exception) {}
        Bus.setStatus("বন্ধ")
        Bus.add("⏹ আনরো ড্রাইভ বন্ধ")
        super.onDestroy()
    }

    // ───────────────────────── শোনা ─────────────────────────

    private fun restartSoon(ms: Long) {
        h.removeCallbacks(starter)
        h.postDelayed(starter, ms)
    }

    private fun startListening() {
        if (!running) return
        if (Speaker.speaking) { restartSoon(1000); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Bus.add("⚠ মাইকের অনুমতি নেই")
            stopSelf()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Bus.add("⚠ এই ফোনে স্পিচ রিকগনিশন নেই (Google অ্যাপ লাগবে)")
            restartSoon(10000)
            return
        }
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { it.setRecognitionListener(this) }
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            }
            recognizer!!.startListening(i)
            Bus.setStatus("শুনছি…")
        } catch (e: Exception) {
            restartSoon(2000)
        }
    }

    override fun onResults(results: Bundle?) {
        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
        if (list.isEmpty()) { restartSoon(200); return }

        val now = SystemClock.elapsedRealtime()
        val inWindow = now < windowUntil || Engine.awaiting != null
        var cmd: String? = null

        if (!Prefs.wake || inWindow) {
            cmd = list[0]
        } else {
            for (cand in list) {
                val r = stripWake(cand)
                if (r != null) { cmd = r; break }
            }
        }

        val c: String? = cmd
        if (c == null) {                                 // ডাক ছিল না, উপেক্ষা
            restartSoon(200)
        } else if (c.isBlank()) {                        // শুধু "আনরো"
            windowUntil = now + 8000
            Speaker.say("জি, বলুন")
            restartSoon(15000)
        } else {
            windowUntil = now + 8000
            Engine.process(c)
            restartSoon(if (Speaker.speaking) 15000 else 300)
        }
    }

    private fun stripWake(raw: String): String? {
        val w = Text.norm(raw).split(" ").filter { it.isNotBlank() }
        for ((i, tok) in w.withIndex()) {
            val hit = tok in WAKE ||
                (tok != "আরো" && (Text.sim(tok, "আনরো") >= 0.75 || Text.sim(tok, "anro") >= 0.75))
            if (hit) {
                var rest = w.drop(i + 1)
                if (rest.isNotEmpty() && (rest[0] == "ড্রাইভ" || rest[0] == "drive")) rest = rest.drop(1)
                return rest.joinToString(" ")
            }
        }
        return null
    }

    override fun onError(error: Int) {
        when (error) {
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> restartSoon(200)
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                try { recognizer?.destroy() } catch (e: Exception) {}
                recognizer = null
                restartSoon(1500)
            }
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                Bus.add("⚠ মাইকের অনুমতি নেই")
                stopSelf()
            }
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_SERVER -> {
                Bus.setStatus("ইন্টারনেট সমস্যা, আবার চেষ্টা করছি…")
                restartSoon(3000)
            }
            else -> restartSoon(1000)
        }
    }

    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onPartialResults(partialResults: Bundle?) {}
    override fun onEvent(eventType: Int, params: Bundle?) {}

    // ───────────────────────── সহায়ক ─────────────────────────

    /** রিকগনাইজার চালু হওয়ার "টুং" শব্দ কমাতে নোটিফিকেশন/সিস্টেম স্ট্রিম মিউট */
    private fun setBeepMuted(mute: Boolean) {
        if (mute && (!Prefs.muteBeep || muted)) return
        if (!mute && !muted) return
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val dir = if (mute) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
            am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, dir, 0)
            am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, dir, 0)
            muted = mute
        } catch (e: Exception) {
        }
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("anro", "আনরো ড্রাইভ", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ListenService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        @Suppress("DEPRECATION")
        return Notification.Builder(this, "anro")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("আনরো ড্রাইভ শুনছে")
            .setContentText("“আনরো” বলে ডাকুন")
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_media_pause, "বন্ধ করুন", stop)
            .setOngoing(true)
            .build()
    }
}
