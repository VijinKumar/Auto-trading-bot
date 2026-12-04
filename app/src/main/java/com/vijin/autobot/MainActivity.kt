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
    

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        val prefs = getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(24), dp(20), dp(20)) }
        setContentView(ScrollView(this).apply { addView(root) })
        fun label(t: String) = TextView(this).apply { text = t; textSize = 15f; setPadding(0, dp(12), 0, dp(2)) }
        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }
        root.addView(TextView(this).apply { text = "AutoBot Pro V2.2"; textSize = 24f })
        root.addView(label("SIMULATION ONLY. No broker orders. Scores and results are chart estimates."))
        root.addView(btn("1. Allow display over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        root.addView(label("Minimum score to trade"))
        etScore = EditText(this).apply { setText(90.toString()); inputType = 2 }
        root.addView(etScore)
        root.addView(label("Stop after N losses in a row"))
        etLoss = EditText(this).apply { setText(prefs.getInt("maxLoss", 3).toString()); inputType = 2 }
        root.addView(etLoss)
        root.addView(label("Timeframe and expiration are read automatically when visible."))
        root.addView(btn("3. Start bot") {
            if (!Settings.canDrawOverlays(this)) { Toast.makeText(this, "Do step 1 first", Toast.LENGTH_LONG).show(); return@btn }
            prefs.edit().putInt("minScore", (etScore.text.toString().toIntOrNull() ?: 90).coerceIn(90, 100))
                .putInt("maxLoss", etLoss.text.toString().toIntOrNull() ?: 3)
                .putBoolean("auto", false).apply()
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            startActivityForResult(mpm.createScreenCaptureIntent(), req)
        })
        root.addView(btn("Stop bot") { startService(Intent(this, OverlayService::class.java).setAction("STOP")) })
        root.addView(label("Open Quotex or Pocket Option. Keep the asset and Timer visible. Chart scanning starts automatically when recognized. Move the panel away from the candles; gear provides optional manual chart selection."))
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
