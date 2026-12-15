package com.vijin.autobot

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.*
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private val req = 7
    private lateinit var prefs: SharedPreferences
    private lateinit var modeChip: TextView
    private val bg = Color.parseColor("#0B0820")
    private val accent = Color.parseColor("#B388FF")
    private val green = Color.parseColor("#3DDC84")
    private val red = Color.parseColor("#FF4D6D")
    private val amber = Color.parseColor("#FFB74D")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun hex(c: Int) = String.format("#%06X", c and 0xFFFFFF)
    private fun rounded(c: String, r: Int, stroke: String? = null) = GradientDrawable().apply {
        setColor(Color.parseColor(c)); cornerRadius = dp(r).toFloat(); if (stroke != null) setStroke(dp(1), Color.parseColor(stroke))
    }
    private fun txt(s: String, sz: Float, col: Int = Color.WHITE, bold: Boolean = false) =
        TextView(this).apply { text = s; textSize = sz; setTextColor(col); if (bold) typeface = Typeface.DEFAULT_BOLD }
    private fun pill(label: String, col: Int, onClick: () -> Unit) = txt(label, 12f, col, true).apply {
        gravity = Gravity.CENTER; setPadding(dp(14), dp(7), dp(14), dp(7)); background = rounded("#22FFFFFF", 16, hex(col)); setOnClickListener { onClick() }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        prefs = getSharedPreferences("cfg", Context.MODE_PRIVATE)
        window.statusBarColor = bg; window.navigationBarColor = bg
    }

    override fun onResume() { super.onResume(); build() }

    private fun accessibilityOn(): Boolean {
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return s.contains("$packageName/")
    }

    private fun refreshChip() {
        val auto = prefs.getBoolean("auto", false); val real = prefs.getBoolean("allowReal", false)
        val c = if (!auto) accent else if (real) red else green
        modeChip.text = if (!auto) "PAPER MODE" else if (real) "AUTO · REAL" else "AUTO · DEMO"
        modeChip.setTextColor(c); modeChip.background = rounded("#22FFFFFF", 12, hex(c))
    }

    private fun box(root: LinearLayout, title: String): LinearLayout {
        val b = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = rounded("#16123F", 18, "#2A2470"); setPadding(dp(16), dp(14), dp(16), dp(14)) }
        b.addView(txt(title, 11f, accent, true))
        root.addView(b, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        return b
    }

    private fun setupRow(parent: LinearLayout, title: String, ok: Boolean, okText: String, badText: String, action: String, go: () -> Unit) {
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, 0) }
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(txt(title, 14f, Color.WHITE, true))
        c.addView(txt(if (ok) "● $okText" else "○ $badText", 11f, if (ok) green else amber))
        r.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(pill(if (ok) "Review" else action, if (ok) Color.LTGRAY else accent, go))
        parent.addView(r)
    }

    private fun stepper(parent: LinearLayout, label: String, key: String, def: Int, lo: Int, hi: Int, step: Int = 1) {
        var v = prefs.getInt(key, def).coerceIn(lo, hi)
        val value = txt("$v", 16f, Color.WHITE, true).apply { gravity = Gravity.CENTER; minWidth = dp(44) }
        fun set(n: Int) { v = n.coerceIn(lo, hi); value.text = "$v"; prefs.edit().putInt(key, v).apply() }
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(12), 0, 0) }
        r.addView(txt(label, 13f, Color.LTGRAY), LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(pill("−", accent) { set(v - step) }); r.addView(value); r.addView(pill("+", accent) { set(v + step) })
        parent.addView(r)
    }

    private fun switchRow(parent: LinearLayout, title: String, sub: String, key: String, def: Boolean, warn: Boolean = false) {
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(12), 0, 0) }
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(txt(title, 14f, Color.WHITE, true)); c.addView(txt(sub, 11f, Color.GRAY))
        val sw = Switch(this).apply { isChecked = prefs.getBoolean(key, def) }
        sw.setOnCheckedChangeListener { _, on ->
            if (warn && on) {
                AlertDialog.Builder(this).setTitle("Trade with REAL money?")
                    .setMessage("The bot will be allowed to place trades on a real account. Results are not guaranteed and you can lose your whole balance.")
                    .setPositiveButton("Enable") { _, _ -> prefs.edit().putBoolean(key, true).apply(); refreshChip() }
                    .setNegativeButton("Cancel") { _, _ -> sw.isChecked = false }
                    .setOnCancelListener { sw.isChecked = false }.show()
            } else { prefs.edit().putBoolean(key, on).apply(); refreshChip() }
        }
        r.addView(c, LinearLayout.LayoutParams(0, -2, 1f)); r.addView(sw); parent.addView(r)
    }

    private fun build() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(20), dp(16), dp(28)) }
        setContentView(ScrollView(this).apply { setBackgroundColor(bg); addView(root) })

        // header
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val logo = ImageView(this).apply { setImageResource(R.drawable.eagle_logo); scaleType = ImageView.ScaleType.FIT_CENTER }
        head.addView(logo, LinearLayout.LayoutParams(dp(64), dp(64)))
        val tcol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        tcol.addView(txt("AutoBot Pro", 24f, Color.WHITE, true)); tcol.addView(txt("V3.5 · Quotex & Pocket Option scanner", 11f, Color.GRAY))
        head.addView(tcol, LinearLayout.LayoutParams(0, -2, 1f))
        modeChip = txt("", 11f, accent, true).apply { setPadding(dp(10), dp(5), dp(10), dp(5)) }
        head.addView(modeChip); refreshChip()
        root.addView(head)

        // setup
        val setup = box(root, "SETUP")
        setupRow(setup, "Display over other apps", Settings.canDrawOverlays(this), "Granted", "Required", "Enable") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        setupRow(setup, "Auto-tap service", accessibilityOn(), "Enabled", (if (prefs.getBoolean("auto", false)) "REQUIRED - turn on again after each app update" else "Needed only for auto-place"), "Enable") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }

        // results
        val res = box(root, "RESULTS")
        val w = prefs.getInt("paperWins", 0); val l = prefs.getInt("paperLosses", 0); val d = prefs.getInt("paperDraws", 0)
        val rate = if (w + l > 0) w * 100 / (w + l) else 0
        val pr = prefs.getString("paperProfit", "0")?.toDoubleOrNull() ?: 0.0
        res.addView(txt("PROFIT  " + (if (pr >= 0) "+" else "-") + (prefs.getString("cur", "") ?: "") + String.format(Locale.US, "%,.2f", Math.abs(pr)), 20f, if (pr >= 0) green else red, true).apply { setPadding(0, dp(6), 0, 0) })
        val stats = LinearLayout(this).apply { setPadding(0, dp(8), 0, dp(4)) }
        fun stat(n: String, label: String, c: Int) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            addView(txt(n, 26f, c, true)); addView(txt(label, 10f, Color.GRAY))
        }
        stats.addView(stat("$w", "WINS", green), LinearLayout.LayoutParams(0, -2, 1f))
        stats.addView(stat("$l", "LOSSES", red), LinearLayout.LayoutParams(0, -2, 1f))
        stats.addView(stat("$d", "DRAWS", Color.LTGRAY), LinearLayout.LayoutParams(0, -2, 1f))
        stats.addView(stat("$rate%", "WIN RATE", accent), LinearLayout.LayoutParams(0, -2, 1f))
        res.addView(stats)
        res.addView(BarView(this).apply { color = green; progress = rate / 100f }, LinearLayout.LayoutParams(-1, dp(6)).apply { topMargin = dp(4); bottomMargin = dp(8) })
        val hist = runCatching { JSONArray(prefs.getString("paperHistory", "[]") ?: "[]") }.getOrElse { JSONArray() }
        if (hist.length() == 0) res.addView(txt("No trades yet. Results appear here after each trade.", 12f, Color.GRAY))
        for (i in hist.length() - 1 downTo maxOf(0, hist.length() - 6)) {
            val o = hist.getJSONObject(i)
            val rr = o.optString("result"); val c = when (rr) { "WIN" -> green; "LOSS" -> red; else -> Color.LTGRAY }
            val dl = if (o.isNull("delta")) "" else " " + String.format(Locale.US, "%+.2f", o.optDouble("delta"))
            val row = LinearLayout(this).apply { setPadding(0, dp(5), 0, dp(5)) }
            val left = SimpleDateFormat("HH:mm", Locale.US).format(Date(o.optLong("time"))) + "  " + o.optString("asset", "—") + "  " + (if (o.optString("direction") == "CALL") "▲" else "▼")
            row.addView(txt(left, 12f, Color.WHITE), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(txt(rr + dl, 12f, c, true))
            res.addView(row)
        }
        if (hist.length() > 0) res.addView(pill("Reset results", Color.LTGRAY) {
            prefs.edit().remove("paperWins").remove("paperLosses").remove("paperDraws").remove("paperUnknown").remove("paperLossRun").remove("paperHistory").remove("paperProfit").putLong("statsSince", System.currentTimeMillis()).apply(); build()
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })

        // strategy
        val st = box(root, "STRATEGY")
        st.addView(txt("Engine: CWRV. Reads the wicks and bodies of the last 3-4 candles and builds its own volume from candle range and body. Trades only on a named setup.", 11f, Color.GRAY))
        val minScore = prefs.getInt("minScore", 80).coerceIn(70, 100)
        val scoreRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, 0) }
        val scoreVal = txt("$minScore", 16f, Color.WHITE, true)
        scoreRow.addView(txt("Minimum score to trade", 13f, Color.LTGRAY), LinearLayout.LayoutParams(0, -2, 1f)); scoreRow.addView(scoreVal)
        st.addView(scoreRow)
        st.addView(SeekBar(this).apply {
            max = 30; progress = minScore - 70
            progressTintList = ColorStateList.valueOf(accent); thumbTintList = ColorStateList.valueOf(accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { scoreVal.text = "${70 + p}"; prefs.edit().putInt("minScore", 70 + p).apply() }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })
        stepper(st, "Stop after N losses in a row", "maxLoss", 3, 1, 10)
        stepper(st, "Max trades per session", "maxTrades", 20, 1, 100)
        stepper(st, "Candle timeframe, seconds (0 = same as trade time)", "tf", 0, 0, 300, 5)

        val ap = box(root, "AUTO PAIR (BETA)")
        switchRow(ap, "Auto-select best pair", "Scans several pairs, then switches to the highest-scoring one", "autoPair", false)
        stepper(ap, "Pairs to compare", "huntN", 5, 2, 12)
        stepper(ap, "Minimum payout %", "minPayout", 80, 50, 95, 5)
        switchRow(ap, "Include OTC pairs", "OTC markets (open 24/7)", "huntOtc", true)
        switchRow(ap, "Include real pairs", "Real markets (weekdays only)", "huntReal", true)

        // trading mode
        val tm = box(root, "TRADING MODE")
        switchRow(tm, "Match trade time to candle", "Auto-trade only when the broker trade time equals the chart candle (M1 candle = 1 min trade)", "matchTf", true)
        switchRow(tm, "Auto-place BUY / SELL", "Taps the button when a new candle starts and the score is high enough", "auto", false)
        switchRow(tm, "Allow REAL account", "Off = trades only while a Demo account is on screen", "allowReal", false, warn = true)
        switchRow(tm, "Neon scan animation", "Visual effect while scanning (blinks briefly during screen reads)", "scanFx", true)

        // actions
        root.addView(txt("START BOT  ▶", 16f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(16), 0, dp(16))
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Color.parseColor("#7C4DFF"), Color.parseColor("#FF4DE1"))).apply { cornerRadius = dp(16).toFloat() }
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) { Toast.makeText(this@MainActivity, "Allow display over other apps first", Toast.LENGTH_LONG).show(); return@setOnClickListener }
                val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                startActivityForResult(mpm.createScreenCaptureIntent(), req)
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        root.addView(txt("STOP BOT", 14f, red, true).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(13), 0, dp(13)); background = rounded("#11FF4D6D", 16, hex(red))
            setOnClickListener { startService(Intent(this@MainActivity, OverlayService::class.java).setAction("STOP")) }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        root.addView(txt("After Start, a round button floats over your apps. Open Quotex or Pocket Option with the pair and Time visible, then tap the round button to scan. Tap it again to show or hide the panel. Long-press it to exit.", 11f, Color.GRAY).apply { setPadding(0, dp(14), 0, 0) })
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
