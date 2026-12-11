package com.joy.clapfinder

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var tvStatus: TextView
    private lateinit var btnToggleListen: Button
    private lateinit var btnStopAlarm: Button
    private lateinit var tvSensLabel: TextView
    private lateinit var seekSens: SeekBar
    private lateinit var cbDoubleClap: CheckBox
    private lateinit var cbFlash: CheckBox
    private lateinit var cbVibrate: CheckBox

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            syncUi()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        syncUi()
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter(ClapService.BROADCAST_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(stateReceiver, filter)
        }
        syncUi()
    }

    override fun onPause() {
        try {
            unregisterReceiver(stateReceiver)
        } catch (_: Exception) {
        }
        super.onPause()
    }

    private fun checkMicAndStart() {
        val needed = ArrayList<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) {
            requestPermissions(needed.toTypedArray(), 301)
        } else {
            startService(Intent(this, ClapService::class.java).setAction(ClapService.ACTION_START))
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startService(Intent(this, ClapService::class.java).setAction(ClapService.ACTION_START))
        } else {
            Toast.makeText(this, "তালি শোনার জন্য মাইক্রোফোন অনুমতি প্রয়োজন", Toast.LENGTH_LONG).show()
        }
    }

    private fun syncUi() {
        val listening = ClapService.isListening
        val alarming = ClapService.isAlarming

        if (alarming) {
            tvStatus.text = "🔔 তালি শোনা গেছে! ফোন বাজছে..."
            tvStatus.setTextColor(Color.parseColor("#FBBF24"))
            btnStopAlarm.visibility = View.VISIBLE
        } else if (listening) {
            tvStatus.text = "👂 সক্রিয় — তালি দিলেই ফোন বেজে উঠবে"
            tvStatus.setTextColor(Color.parseColor("#34D399"))
            btnStopAlarm.visibility = View.GONE
        } else {
            tvStatus.text = "বন্ধ আছে — চালু করতে নিচের বাটনে ট্যাপ করুন"
            tvStatus.setTextColor(Color.parseColor("#94A3B8"))
            btnStopAlarm.visibility = View.GONE
        }

        btnToggleListen.text = if (listening) "বন্ধ করুন" else "তালি শোনা চালু করুন"
        btnToggleListen.background = roundBg(if (listening) "#DC2626" else "#059669", 16)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F172A"))
            setPadding(dp(20), dp(34), dp(20), dp(20))
        }

        root.addView(makeText("👏 ClapFinder", 24f, "#F8FAFC", bold = true))
        root.addView(makeText("তালি দিলেই রিংটোন ও ফ্ল্যাশ জ্বলে উঠবে", 13f, "#94A3B8"))

        tvStatus = makeText("", 14.5f, "#94A3B8", bold = true).apply {
            background = roundBg("#1E293B", 14, "#334155")
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        root.addView(tvStatus, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })

        btnStopAlarm = Button(this).apply {
            text = "🔇 অ্যালার্ম বন্ধ করুন"
            textSize = 16f
            isAllCaps = false
            setTextColor(Color.parseColor("#0F172A"))
            background = roundBg("#FBBF24", 16)
            visibility = View.GONE
            setOnClickListener {
                startService(Intent(this@MainActivity, ClapService::class.java).setAction(ClapService.ACTION_STOP_ALARM))
            }
        }
        root.addView(btnStopAlarm, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(14) })

        btnToggleListen = Button(this).apply {
            text = "তালি শোনা চালু করুন"
            textSize = 16f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundBg("#059669", 16)
            setOnClickListener {
                if (ClapService.isListening) {
                    startService(Intent(this@MainActivity, ClapService::class.java).setAction(ClapService.ACTION_STOP))
                } else {
                    checkMicAndStart()
                }
            }
        }
        root.addView(btnToggleListen, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(14) })

        // Settings Card
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg("#1E293B", 16, "#334155")
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        val sens = ClapService.getSensitivity(this)
        tvSensLabel = makeText("সংবেদনশীলতা (Sensitivity): $sens%", 13.5f, "#E2E8F0", bold = true)
        card.addView(tvSensLabel)

        seekSens = SeekBar(this).apply {
            max = 75 // maps 20..95
            progress = (sens - 20).coerceIn(0, 75)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val valSens = p + 20
                    tvSensLabel.text = "সংবেদনশীলতা (Sensitivity): $valSens%"
                    if (fromUser) ClapService.setSensitivity(this@MainActivity, valSens)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        card.addView(seekSens, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        cbDoubleClap = makeCheck("২ বার তালি মোড (ভুল অ্যালার্ম কমায়)", ClapService.isDoubleClap(this)) {
            ClapService.setDoubleClap(this, it)
        }
        cbFlash = makeCheck("ফ্ল্যাশলাইট ব্লিঙ্ক করুন", ClapService.isFlashOn(this)) {
            ClapService.setFlashOn(this, it)
        }
        cbVibrate = makeCheck("ভাইব্রেশন চালু রাখুন", ClapService.isVibrateOn(this)) {
            ClapService.setVibrateOn(this, it)
        }

        card.addView(cbDoubleClap, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        card.addView(cbFlash, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        card.addView(cbVibrate, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        root.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        setContentView(root)
    }

    private fun makeCheck(label: String, checked: Boolean, onChanged: (Boolean) -> Unit): CheckBox {
        return CheckBox(this).apply {
            text = label
            isChecked = checked
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 13.5f
            setOnCheckedChangeListener { _, isChecked -> onChanged(isChecked) }
        }
    }

    private fun makeText(txt: String, size: Float, colorHex: String, bold: Boolean = false): TextView {
        return TextView(this).apply {
            text = txt
            textSize = size
            setTextColor(Color.parseColor(colorHex))
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
    }

    private fun roundBg(colorHex: String, radiusDp: Int, strokeHex: String? = null): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(colorHex))
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeHex != null) setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
}
