package com.vijin.autobot

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.util.DisplayMetrics
import android.view.*
import android.widget.*
import androidx.core.app.ServiceCompat

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var prefs: SharedPreferences
    private val h = Handler(Looper.getMainLooper())
    private var proj: MediaProjection? = null
    private var reader: ImageReader? = null
    private var vd: VirtualDisplay? = null
    private var panel: View? = null
    private var calib: View? = null
    private lateinit var body: LinearLayout
    private lateinit var ring: ScoreRingView
    private lateinit var bar: BarView
    private lateinit var tvSig: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvStats: TextView
    private var wins = 0; private var losses = 0; private var lossRun = 0
    private var inTrade = false; private var tradeCall = false; private var entryY = 0
    private var tradeEnd = 0L; private var cooldown = 0L
    private var lastSig: Signal? = null

    private val green = Color.parseColor("#3DDC84")
    private val red = Color.parseColor("#FF4D6D")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun exp() = prefs.getInt("exp", 15)
    private fun shape(c: String, r: Int, stroke: String? = null) = GradientDrawable().apply {
        setColor(Color.parseColor(c)); cornerRadius = dp(r).toFloat()
        if (stroke != null) setStroke(dp(1), Color.parseColor(stroke))
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        if (proj != null) return START_NOT_STICKY
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = getSharedPreferences("cfg", MODE_PRIVATE)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("bot", "Bot", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "bot").setContentTitle("AutoBot running").setSmallIcon(android.R.drawable.ic_media_play).build()
        ServiceCompat.startForeground(this, 1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        @Suppress("DEPRECATION")
        val data: Intent? = i?.getParcelableExtra("data")
        if (data == null) { stopSelf(); return START_NOT_STICKY }
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        proj = mpm.getMediaProjection(i.getIntExtra("code", 0), data)
        proj!!.registerCallback(object : MediaProjection.Callback() { override fun onStop() { h.post { stopSelf() } } }, h)
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        reader = ImageReader.newInstance(dm.widthPixels, dm.heightPixels, PixelFormat.RGBA_8888, 2)
        vd = proj!!.createVirtualDisplay("cap", dm.widthPixels, dm.heightPixels, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, null)
        buildPanel()
        h.postDelayed(tick, 1000)
        return START_NOT_STICKY
    }

    private val tick = object : Runnable {
        override fun run() {
            try { if (calib == null) step() } catch (e: Exception) { tvStatus.text = "Err: ${e.message}" }
            h.postDelayed(this, 1000)
        }
    }

    private fun analyzeNow(): Signal? {
        val l = prefs.getInt("cL", 0); val t = prefs.getInt("cT", 0); val r = prefs.getInt("cR", 0); val b = prefs.getInt("cB", 0)
        if (r - l < 50 || b - t < 50) return null
        val img = reader?.acquireLatestImage() ?: return lastSig
        val bmp = try {
            val pl = img.planes[0]
            val full = Bitmap.createBitmap(pl.rowStride / pl.pixelStride, img.height, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(pl.buffer)
            val x0 = l.coerceIn(0, img.width - 1); val y0 = t.coerceIn(0, img.height - 1)
            Bitmap.createBitmap(full, x0, y0, (r - l).coerceAtMost(img.width - x0), (b - t).coerceAtMost(img.height - y0))
        } finally { img.close() }
        lastSig = ChartAnalyzer.analyze(bmp)
        return lastSig
    }

    private fun step() {
        val now = System.currentTimeMillis()
        val sig = analyzeNow()
        if (sig == null) {
            if (!inTrade) tvStatus.text = if (prefs.getInt("cR", 0) - prefs.getInt("cL", 0) < 50) "Tap ⚙ to calibrate" else "Scanning…"
            return
        }
        ring.score = sig.score
        val col = if (sig.call) green else red
        ring.accent = col; bar.color = col
        tvSig.text = if (sig.call) "▲ CALL" else "▼ PUT"
        tvSig.setTextColor(col)
        if (inTrade) {
            val left = tradeEnd - now
            bar.progress = 1f - left / (exp() * 1000f)
            if (left <= 0) finishTrade(sig, now)
            return
        }
        bar.progress = 0f
        val maxLoss = prefs.getInt("maxLoss", 3)
        if (lossRun >= maxLoss) { tvStatus.text = "STOPPED: loss limit"; return }
        if (sig.score >= prefs.getInt("minScore", 85) && now > cooldown) {
            if (prefs.getBoolean("auto", false)) enter(sig, now)
            else tvStatus.text = "TAP ${if (sig.call) "BUY" else "SELL"} NOW"
        } else tvStatus.text = "WAITING FOR SETUP"
    }

    private fun enter(sig: Signal, now: Long) {
        val tap = AutoTapService.instance
        if (tap == null) { tvStatus.text = "Enable accessibility"; return }
        val x = prefs.getInt(if (sig.call) "bx" else "sx", 0); val y = prefs.getInt(if (sig.call) "by" else "sy", 0)
        if (x == 0 && y == 0) { tvStatus.text = "Tap ⚙ to calibrate"; return }
        tap.tap(x.toFloat(), y.toFloat())
        inTrade = true; tradeCall = sig.call; entryY = sig.closeY; tradeEnd = now + exp() * 1000L
        tvStatus.text = if (sig.call) "BUY PLACED" else "SELL PLACED"
    }

    private fun finishTrade(sig: Signal, now: Long) {
        inTrade = false; cooldown = now + 3000
        val diff = if (tradeCall) entryY - sig.closeY else sig.closeY - entryY
        val res = when { diff >= 2 -> 1; diff <= -2 -> -1; else -> 0 }
        if (res == 1) { wins++; lossRun = 0 } else if (res == -1) { losses++; lossRun++ }
        tvStats.text = "W $wins · L $losses"
        showResult(res)
    }

    private fun showResult(res: Int) {
        val c = if (res == 1) green else if (res == -1) red else Color.LTGRAY
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(18), dp(28), dp(18)); background = shape("#F0101A3A", 20, "#88FFFFFF")
        }
        box.addView(TextView(this).apply { text = if (res == 1) "✓" else if (res == -1) "✕" else "="; textSize = 44f; setTextColor(c); gravity = Gravity.CENTER })
        box.addView(TextView(this).apply { text = if (res == 1) "TRADE WIN" else if (res == -1) "TRADE LOSS" else "DRAW"; textSize = 22f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD })
        box.addView(TextView(this).apply { text = "${if (tradeCall) "BUY" else "SELL"} · ${exp()} SEC · estimated from chart"; textSize = 12f; setTextColor(Color.LTGRAY) })
        val lp = WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.CENTER }
        wm.addView(box, lp)
        h.postDelayed({ runCatching { wm.removeView(box) } }, 4000)
    }

    private fun buildPanel() {
        val lp = WindowManager.LayoutParams(dp(290), -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = dp(12); y = dp(120) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(10)); background = shape("#EE1B1245", 18, "#66B388FF") }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun icon(t: String, f: () -> Unit) = TextView(this).apply { text = t; setTextColor(Color.WHITE); textSize = 16f; setPadding(dp(8), 0, dp(8), 0); setOnClickListener { f() } }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(this).apply { text = "AutoBot"; setTextColor(Color.parseColor("#D49BFF")); textSize = 13f; typeface = Typeface.DEFAULT_BOLD }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(icon("⚙") { startCalibration() })
        head.addView(icon("–") { body.visibility = if (body.visibility == View.VISIBLE) View.GONE else View.VISIBLE })
        head.addView(icon("✕") { stopSelf() })
        var ox = 0; var oy = 0; var tx = 0f; var ty = 0f
        head.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { ox = lp.x; oy = lp.y; tx = e.rawX; ty = e.rawY }
                MotionEvent.ACTION_MOVE -> { lp.x = ox + (e.rawX - tx).toInt(); lp.y = oy + (e.rawY - ty).toInt(); wm.updateViewLayout(root, lp) }
            }
            true
        }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        ring = ScoreRingView(this)
        row.addView(ring, LinearLayout.LayoutParams(dp(92), dp(92)))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        tvSig = TextView(this).apply { text = "SCANNING"; textSize = 22f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD }
        col.addView(tvSig)
        col.addView(TextView(this).apply { text = "${exp()}S"; textSize = 14f; setTextColor(Color.LTGRAY) })
        row.addView(col)
        bar = BarView(this)
        tvStatus = TextView(this).apply { text = "Tap ⚙ to calibrate"; textSize = 10f; setTextColor(Color.LTGRAY); typeface = Typeface.DEFAULT_BOLD }
        tvStats = TextView(this).apply { text = "W 0 · L 0"; textSize = 10f; setTextColor(Color.LTGRAY) }
        val foot = LinearLayout(this)
        foot.addView(tvStatus, LinearLayout.LayoutParams(0, -2, 1f)); foot.addView(tvStats)
        body.addView(row)
        body.addView(bar, LinearLayout.LayoutParams(-1, dp(5)).apply { topMargin = dp(8); bottomMargin = dp(4) })
        body.addView(foot)
        root.addView(head); root.addView(body)
        panel = root
        wm.addView(root, lp)
    }

    private fun startCalibration() {
        val steps = listOf("Tap the BUY button", "Tap the SELL button", "Drag from chart top-left to bottom-right")
        var step = 0; var sx = 0f; var sy = 0f
        panel?.visibility = View.GONE
        val tv = TextView(this).apply { text = steps[0]; setTextColor(Color.WHITE); textSize = 20f; gravity = Gravity.CENTER; setBackgroundColor(Color.parseColor("#B0000000")) }
        tv.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY }
                MotionEvent.ACTION_UP -> {
                    val ed = prefs.edit()
                    when (step) {
                        0 -> ed.putInt("bx", sx.toInt()).putInt("by", sy.toInt())
                        1 -> ed.putInt("sx", sx.toInt()).putInt("sy", sy.toInt())
                        else -> ed.putInt("cL", minOf(sx, e.rawX).toInt()).putInt("cT", minOf(sy, e.rawY).toInt())
                            .putInt("cR", maxOf(sx, e.rawX).toInt()).putInt("cB", maxOf(sy, e.rawY).toInt())
                    }
                    ed.apply(); step++
                    if (step > 2) { wm.removeView(tv); calib = null; panel?.visibility = View.VISIBLE } else tv.text = steps[step]
                }
            }
            true
        }
        calib = tv
        wm.addView(tv, WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT))
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        if (::wm.isInitialized) { runCatching { wm.removeView(panel) }; runCatching { wm.removeView(calib) } }
        runCatching { vd?.release() }; runCatching { reader?.close() }; runCatching { proj?.stop() }
        super.onDestroy()
    }
}
