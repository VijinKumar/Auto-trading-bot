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
    private lateinit var etMax: EditText
    private lateinit var swAuto: Switch
    private lateinit var swReal: Switch
    private lateinit var swFx: Switch
    

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        val prefs = getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(24), dp(20), dp(20)) }
        setContentView(ScrollView(this).apply { addView(root) })
        fun label(t: String) = TextView(this).apply { text = t; textSize = 15f; setPadding(0, dp(12), 0, dp(2)) }
        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }
        root.addView(TextView(this).apply { text = "AutoBot Pro V2.4"; textSize = 24f })
        root.addView(label("Default is paper mode. Turn on auto-trading below to place real BUY/SELL taps. Scores and results are chart estimates, not predictions."))
        root.addView(btn("1. Allow display over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        root.addView(btn("2. Enable auto-tap (Accessibility)") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        root.addView(label("Minimum score to trade"))
        etScore = EditText(this).apply { setText(90.toString()); inputType = 2 }
        root.addView(etScore)
        root.addView(label("Stop after N losses in a row"))
        etLoss = EditText(this).apply { setText(prefs.getInt("maxLoss", 3).toString()); inputType = 2 }
        root.addView(etLoss)
        root.addView(label("Max trades per session"))
        etMax = EditText(this).apply { setText(prefs.getInt("maxTrades", 20).toString()); inputType = 2 }
        root.addView(etMax)
        swAuto = Switch(this).apply { text = "Auto-place BUY/SELL trades"; isChecked = prefs.getBoolean("auto", false) }
        root.addView(swAuto)
        swReal = Switch(this).apply { text = "Allow REAL account (off = demo account only)"; isChecked = prefs.getBoolean("allowReal", false) }
        root.addView(swReal)
        swFx = Switch(this).apply { text = "Neon scan animation"; isChecked = prefs.getBoolean("scanFx", true) }
        root.addView(swFx)
        root.addView(label("Timeframe and expiration are read automatically when visible."))
        root.addView(btn("3. Start bot") {
            if (!Settings.canDrawOverlays(this)) { Toast.makeText(this, "Do step 1 first", Toast.LENGTH_LONG).show(); return@btn }
            prefs.edit().putInt("minScore", (etScore.text.toString().toIntOrNull() ?: 90).coerceIn(90, 100))
                .putInt("maxLoss", etLoss.text.toString().toIntOrNull() ?: 3)
                .putInt("maxTrades", (etMax.text.toString().toIntOrNull() ?: 20).coerceAtLeast(1))
                .putBoolean("auto", swAuto.isChecked).putBoolean("allowReal", swReal.isChecked).putBoolean("scanFx", swFx.isChecked).apply()
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            startActivityForResult(mpm.createScreenCaptureIntent(), req)
        })
        root.addView(btn("Stop bot") { startService(Intent(this, OverlayService::class.java).setAction("STOP")) })
        root.addView(label("After Start, a round AutoBot button floats over your apps. Open Quotex or Pocket Option (pair and Time visible), then tap the round button to start scanning. Tap it again to show or hide the panel; long-press it to exit."))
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
