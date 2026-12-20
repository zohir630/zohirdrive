package com.anro.drive

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var statusTv: TextView
    private lateinit var logTv: TextView
    private lateinit var toggle: Button
    private lateinit var scroll: ScrollView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun btn(label: String, onClick: () -> Unit) = Button(this).apply {
        this.text = label
        isAllCaps = false
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B1220"))
            setPadding(dp(16), dp(36), dp(16), dp(16))
        }

        root.addView(TextView(this).apply {
            text = "আনরো ড্রাইভ"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        })

        statusTv = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#9FB3C8"))
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(10))
        }
        root.addView(statusTv)

        toggle = Button(this).apply {
            isAllCaps = false
            textSize = 18f
            setOnClickListener {
                if (ListenService.running) {
                    ListenService.stop(this@MainActivity)
                } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    askPerms()
                } else {
                    ListenService.start(this@MainActivity)
                }
                postDelayed({ render() }, 500)
            }
        }
        root.addView(toggle)

        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(btn("১. অনুমতি") { askPerms() })
        row1.addView(btn("২. ওভারলে") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        root.addView(row1)

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(btn("৩. ব্যাটারি") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        })
        row2.addView(btn("৪. অ্যাক্সেসিবিলিটি") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(row2)

        root.addView(CheckBox(this).apply {
            text = "ওয়েক ওয়ার্ড “আনরো” দিয়ে ডাকলে তবেই শুনবে"
            setTextColor(Color.WHITE)
            isChecked = Prefs.wake
            setOnCheckedChangeListener { _, c -> Prefs.wake = c }
        })
        root.addView(CheckBox(this).apply {
            text = "শোনার সময় “টুং” শব্দ মিউট (নোটিফিকেশন স্ট্রিম)"
            setTextColor(Color.WHITE)
            isChecked = Prefs.muteBeep
            setOnCheckedChangeListener { _, c -> Prefs.muteBeep = c }
        })

        val input = EditText(this).apply {
            hint = "টাইপ করে কমান্ড/শেখান (যেমন: শেখো গান মানে ইউটিউব খোলো)"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            textSize = 14f
        }
        root.addView(input)
        root.addView(Button(this).apply {
            text = "পাঠান"
            setOnClickListener {
                val s = input.text.toString().trim()
                if (s.isNotEmpty()) {
                    Engine.process(s)
                    input.setText("")
                }
            }
        })

        logTv = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#D6E2F0"))
        }
        scroll = ScrollView(this).apply {
            addView(logTv)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(scroll)

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        Bus.onChange = { render() }
        render()
    }

    override fun onPause() {
        Bus.onChange = null
        super.onPause()
    }

    private fun render() {
        val uid = Brain.uid
        statusTv.text = Bus.status + if (uid != null) "  •  ☁ যুক্ত" else "  •  ☁ যুক্ত নয়"
        toggle.text = if (ListenService.running) "⏹  থামান" else "🎙  শুরু করুন"
        logTv.text = Bus.text()
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun askPerms() {
        val p = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE
        )
        if (Build.VERSION.SDK_INT >= 33) p.add("android.permission.POST_NOTIFICATIONS")
        requestPermissions(p.toTypedArray(), 1)
    }
}
