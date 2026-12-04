package com.vijin.autobot

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.*

class MainActivity : Activity() {
    private val req = 7
    private lateinit var etScore: EditText
    private lateinit var etLoss: EditText
    private lateinit var etExp: EditText
    private lateinit var swAuto: Switch

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        val prefs = getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(24), dp(20), dp(20)) }
        setContentView(ScrollView(this).apply { addView(root) })
        fun label(t: String) = TextView(this).apply { text = t; textSize = 15f; setPadding(0, dp(12), 0, dp(2)) }
        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }
        root.addView(TextView(this).apply { text = "AutoBot Overlay"; textSize = 24f })
        root.addView(label("Use a DEMO account first. Scores are heuristics, not win probabilities."))
        root.addView(btn("1. Allow display over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        root.addView(btn("2. Enable auto-tap (Accessibility)") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        root.addView(label("Minimum score to trade"))
        etScore = EditText(this).apply { setText(prefs.getInt("minScore", 85).toString()); inputType = 2 }
        root.addView(etScore)
        root.addView(label("Stop after N losses in a row"))
        etLoss = EditText(this).apply { setText(prefs.getInt("maxLoss", 3).toString()); inputType = 2 }
        root.addView(etLoss)
        root.addView(label("Expiry seconds (must match the time set in your trading app)"))
        etExp = EditText(this).apply { setText(prefs.getInt("exp", 15).toString()); inputType = 2 }
        root.addView(etExp)
        swAuto = Switch(this).apply { text = "Auto-tap BUY/SELL (off = signals only)"; isChecked = prefs.getBoolean("auto", false) }
        root.addView(swAuto)
        root.addView(btn("3. Start bot") {
            if (!Settings.canDrawOverlays(this)) { Toast.makeText(this, "Do step 1 first", Toast.LENGTH_LONG).show(); return@btn }
            prefs.edit().putInt("minScore", etScore.text.toString().toIntOrNull() ?: 85)
                .putInt("maxLoss", etLoss.text.toString().toIntOrNull() ?: 3)
                .putInt("exp", etExp.text.toString().toIntOrNull() ?: 15)
                .putBoolean("auto", swAuto.isChecked).apply()
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            startActivityForResult(mpm.createScreenCaptureIntent(), req)
        })
        root.addView(btn("Stop bot") { startService(Intent(this, OverlayService::class.java).setAction("STOP")) })
        root.addView(label("After starting, open your trading app, tap the gear icon on the panel, and calibrate: BUY button, SELL button, then drag over the candle area. Keep the panel off the buttons and the chart."))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(r: Int, res: Int, data: Intent?) {
        super.onActivityResult(r, res, data)
        if (r == req && res == RESULT_OK && data != null) {
            startForegroundService(Intent(this, OverlayService::class.java).putExtra("code", res).putExtra("data", data))
            moveTaskToBack(true)
        }
    }
}
