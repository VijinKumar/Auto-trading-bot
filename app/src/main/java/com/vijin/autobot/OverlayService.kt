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
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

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
    private val ocr = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private var busy = false
    private var market: MarketContext? = null
    private var candidate: MarketContext? = null
    private var confirmations = 0
    private var tradeMarket: MarketContext? = null
    private var tradeDuration = 0
    private var unknown = 0
    private var buyPt: Point? = null
    private var sellPt: Point? = null
    private var demoShown = false
    private var live = false
    private var placed = 0
    private var draws = 0
    private var resultView: View? = null
    private var chartRegion: Rect? = null
    private var tradeRegion: Rect? = null
    private lateinit var tvMarket: TextView
    private lateinit var tvDuration: TextView

    private val green = Color.parseColor("#3DDC84")
    private val red = Color.parseColor("#FF4D6D")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun exp() = tradeDuration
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
        wins = prefs.getInt("paperWins", 0); losses = prefs.getInt("paperLosses", 0)
        draws = prefs.getInt("paperDraws", 0); unknown = prefs.getInt("paperUnknown", 0)
        lossRun = prefs.getInt("paperLossRun", 0)
        if (prefs.getBoolean("paperPending", false)) {
            unknown++; prefs.edit().putBoolean("paperPending", false).putInt("paperUnknown", unknown).apply()
        }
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

    private fun capture(): Bitmap? {
        val img = reader?.acquireLatestImage() ?: return null
        return try {
            val pl = img.planes[0]
            val full = Bitmap.createBitmap(pl.rowStride / pl.pixelStride, img.height, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(pl.buffer)
            val cropped = Bitmap.createBitmap(full, 0, 0, img.width, img.height)
            if (cropped !== full) full.recycle()
            cropped
        } finally { img.close() }
    }

    private fun chart(bmp: Bitmap, controlY: Int?): Signal? {
        val l = prefs.getInt("cL", 0); val t = prefs.getInt("cT", 0)
        val r = prefs.getInt("cR", 0); val b = prefs.getInt("cB", 0)
        val manual = l >= 0 && t >= 0 && r <= bmp.width && b <= bmp.height && r-l >= 50 && b-t >= 50
        val rect = if (manual) Rect(l,t,r,b) else {
            val bottom = controlY ?: return null
            Rect((bmp.width*.14).toInt(),(bmp.height*.12).toInt(),(bmp.width*.84).toInt(),bottom-(bmp.height*.025).toInt())
        }
        if(rect.width()<50 || rect.height()<80 || rect.bottom>bmp.height)return null
        chartRegion=Rect(rect)
        val crop = Bitmap.createBitmap(bmp,rect.left,rect.top,rect.width(),rect.height()).copy(Bitmap.Config.ARGB_8888,true)
        try {
            val location=IntArray(2)
            panel?.getLocationOnScreen(location)
            panel?.let { p ->
                val mask=Rect(location[0],location[1],location[0]+p.width,location[1]+p.height)
                if(mask.intersect(rect)){
                    mask.offset(-rect.left,-rect.top)
                    Canvas(crop).drawRect(mask,Paint().apply { color=Color.BLACK })
                }
            }
            return ChartAnalyzer.analyze(crop)
        } finally { crop.recycle() }
    }

    private fun step() {
        if (busy) return
        val bmp = capture()
        if (bmp == null) {
            if (inTrade && SystemClock.elapsedRealtime() >= tradeEnd) settle(null)
            else if (!inTrade) { candidate=null; confirmations=0; tvStatus.text="Waiting for fresh screen" }
            return
        }
        val capturedAt = SystemClock.elapsedRealtime()
        busy = true
        ocr.process(InputImage.fromBitmap(bmp,0))
            .addOnSuccessListener { recognized ->
                if (proj == null || calib != null) return@addOnSuccessListener
                val location=IntArray(2)
                panel?.getLocationOnScreen(location)
                val p=panel
                val bounds=if(p!=null) Rect(location[0],location[1],location[0]+p.width,location[1]+p.height) else Rect()
                val visible=recognized.textBlocks.flatMap { it.lines }.filter { line -> line.boundingBox?.let { !Rect.intersects(it,bounds) } ?: true }
                val lines=visible.sortedBy { it.boundingBox?.top ?: 0 }.map { it.text }
                fun only(re: Regex): Point? {
                    val m = visible.filter { re.containsMatchIn(it.text) && (it.boundingBox?.top ?: 0) > bmp.height * .5 }.mapNotNull { it.boundingBox }
                    return if (m.size == 1) Point(m[0].centerX(), m[0].centerY()) else null
                }
                buyPt = only(Regex("(?i)\\b(buy|up)\\b")); sellPt = only(Regex("(?i)\\b(sell|down)\\b"))
                demoShown = visible.any { (it.boundingBox?.top ?: 0) < bmp.height * .25 && Regex("(?i)\\bdemo\\b").containsMatchIn(it.text) }
                val ctx=MarketReader.parse(lines)
                val controlY=visible.filter { Regex("(?i)timer|investment|pending trade|payout").containsMatchIn(it.text) }.mapNotNull { it.boundingBox?.top }.filter { it>bmp.height*.45 }.minOrNull()
                val now = SystemClock.elapsedRealtime()
                if (now-capturedAt > 2500) { candidate=null; confirmations=0; if(inTrade && now>=tradeEnd) settle(null); return@addOnSuccessListener }
                if (ctx != null && ctx == candidate) confirmations++ else { candidate=ctx; confirmations=if(ctx==null)0 else 1 }
                market=if(confirmations>=2)ctx else null
                tvMarket.text=market?.let { "${it.broker} · ${it.asset}" } ?: "Platform / asset not confirmed"
                tvDuration.text=market?.let { "Chart ${if(it.frame==0) "?" else "${it.frame}s"} · Exp ${it.expiry}s" } ?: "Timeframe / expiry unknown"
                val sig=if(market!=null) chart(bmp,controlY) else null
                if (inTrade) {
                    if (ctx != tradeMarket || sig==null || chartRegion!=tradeRegion) { settle(null); return@addOnSuccessListener }
                    bar.progress=1f-(tradeEnd-now)/(tradeDuration*1000f)
                    if(now>=tradeEnd) settle(if(now-tradeEnd<=2500) sig else null)
                    return@addOnSuccessListener
                }
                if(sig==null || market==null) { ring.score=0; tvSig.text="WAIT"; tvStatus.text=if(market==null) "Reading asset / timer…" else "Searching candle area…"; return@addOnSuccessListener }
                ring.score=sig.score
                val col=if(sig.call)green else red
                ring.accent=col; bar.color=col
                tvSig.text=if(sig.call)"▲ CALL" else "▼ PUT"
                tvSig.setTextColor(col)
                bar.progress=0f
                if(lossRun>=prefs.getInt("maxLoss",3).coerceAtLeast(1)) { tvStatus.text="STOPPED: loss limit"; return@addOnSuccessListener }
                if(sig.score>=prefs.getInt("minScore",90).coerceIn(90,100) && now>=cooldown && resultView==null) enter(sig,market!!,now)
                else tvStatus.text="WAITING FOR SETUP"
            }
            .addOnFailureListener { candidate=null; confirmations=0; market=null; if(inTrade) settle(null); tvStatus.text="OCR unavailable" }
            .addOnCompleteListener { bmp.recycle(); busy=false }
    }

    private fun enter(sig:Signal, ctx:MarketContext, now:Long) {
        if(inTrade)return
        live = prefs.getBoolean("auto", false)
        if (live) {
            val svc = AutoTapService.instance
            val pt = if (sig.call) buyPt else sellPt
            when {
                svc == null -> { tvStatus.text = "Enable accessibility (step 2)"; return }
                pt == null -> { tvStatus.text = "BUY/SELL not found - move panel off buttons"; return }
                !demoShown && !prefs.getBoolean("allowReal", false) -> { tvStatus.text = "DEMO account required"; return }
                placed >= prefs.getInt("maxTrades", 20) -> { tvStatus.text = "Trade limit reached"; return }
            }
            svc!!.tap(pt!!.x.toFloat(), pt.y.toFloat()); placed++
        }
        inTrade=true; tradeCall=sig.call; entryY=sig.closeY
        tradeMarket=ctx; tradeRegion=chartRegion?.let { Rect(it) }; tradeDuration=ctx.expiry; tradeEnd=now+tradeDuration*1000L
        prefs.edit().putBoolean("paperPending",true).apply()
        tvStatus.text=if(live) (if(sig.call)"BUY PLACED" else "SELL PLACED") else if(sig.call)"PAPER CALL ACTIVE" else "PAPER PUT ACTIVE"
    }

    private fun settle(sig:Signal?) {
        if(!inTrade)return
        inTrade=false; cooldown=SystemClock.elapsedRealtime()+5000
        val diff=if(sig==null)null else if(tradeCall)entryY-sig.closeY else sig.closeY-entryY
        val res=when { diff==null -> 2; diff>=2 -> 1; diff<=-2 -> -1; else -> 0 }
        when(res){1->{wins++;lossRun=0};-1->{losses++;lossRun++};0->draws++;else->unknown++}
        val record=org.json.JSONObject().put("time",System.currentTimeMillis()).put("broker",tradeMarket?.broker).put("asset",tradeMarket?.asset).put("frame",tradeMarket?.frame).put("expiry",tradeDuration).put("direction",if(tradeCall)"CALL" else "PUT").put("result",when(res){1->"EST_WIN";-1->"EST_LOSS";0->"EST_DRAW";else->"UNKNOWN"})
        val history=runCatching{org.json.JSONArray(prefs.getString("paperHistory","[]") ?: "[]")}.getOrElse{org.json.JSONArray()}
        history.put(record); while(history.length()>200)history.remove(0)
        prefs.edit().putBoolean("paperPending",false).putInt("paperWins",wins).putInt("paperLosses",losses).putInt("paperDraws",draws).putInt("paperUnknown",unknown).putInt("paperLossRun",lossRun).putString("paperHistory",history.toString()).apply()
        tvStats.text="W $wins · L $losses · ? $unknown"
        showResult(res)
    }

    private fun showResult(res: Int) {
        val c = if (res == 1) green else if (res == -1) red else Color.LTGRAY
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(18), dp(28), dp(18)); background = shape("#F0101A3A", 20, "#88FFFFFF")
        }
        box.addView(TextView(this).apply { text = if (res == 1) "✓" else if (res == -1) "✕" else "="; textSize = 44f; setTextColor(c); gravity = Gravity.CENTER })
        box.addView(TextView(this).apply { text = if (res == 1) (if(live)"TRADE WIN (EST.)" else "PAPER WIN (EST.)") else if (res == -1) (if(live)"TRADE LOSS (EST.)" else "PAPER LOSS (EST.)") else if(res==2) "UNKNOWN" else "DRAW (EST.)"; textSize = 22f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD })
        box.addView(TextView(this).apply { text = "${if (tradeCall) "BUY" else "SELL"} · ${exp()} SEC · estimated from chart"; textSize = 12f; setTextColor(Color.LTGRAY) })
        val lp = WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.CENTER }
        wm.addView(box, lp)
        resultView=box
        h.postDelayed({ runCatching { wm.removeView(box) }; resultView=null }, 4000)
    }

    private fun buildPanel() {
        val lp = WindowManager.LayoutParams(dp(290), -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = dp(12); y = dp(120) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(10)); background = shape("#EE1B1245", 18, "#66B388FF") }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun icon(t: String, f: () -> Unit) = TextView(this).apply { text = t; setTextColor(Color.WHITE); textSize = 16f; setPadding(dp(8), 0, dp(8), 0); setOnClickListener { f() } }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(this).apply { text = if (prefs.getBoolean("auto", false)) "AutoBot Pro · AUTO" else "AutoBot Pro · PAPER"; setTextColor(Color.parseColor("#D49BFF")); textSize = 13f; typeface = Typeface.DEFAULT_BOLD }, LinearLayout.LayoutParams(0, -2, 1f))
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
        tvDuration=TextView(this).apply { text="Timeframe / expiry unknown"; textSize=11f; setTextColor(Color.LTGRAY) }; col.addView(tvDuration)
        row.addView(col)
        bar = BarView(this)
        tvStatus = TextView(this).apply { text = "Tap ⚙ to calibrate"; textSize = 10f; setTextColor(Color.LTGRAY); typeface = Typeface.DEFAULT_BOLD }
        tvStats = TextView(this).apply { text = "W $wins · L $losses · ? $unknown"; textSize = 10f; setTextColor(Color.LTGRAY) }
        val foot = LinearLayout(this)
        foot.addView(tvStatus, LinearLayout.LayoutParams(0, -2, 1f)); foot.addView(tvStats)
        tvMarket=TextView(this).apply { text="Detecting market…"; textSize=12f; setTextColor(Color.LTGRAY) }
        body.addView(tvMarket)
        body.addView(row)
        body.addView(bar, LinearLayout.LayoutParams(-1, dp(5)).apply { topMargin = dp(8); bottomMargin = dp(4) })
        body.addView(foot)
        root.addView(head); root.addView(body)
        panel = root
        wm.addView(root, lp)
    }

    private fun startCalibration() {
        if(inTrade)return
        val steps = listOf("Drag from chart top-left to bottom-right")
        var step = 2; var sx = 0f; var sy = 0f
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
                    if (step > 2) { wm.removeView(tv); calib = null; panel?.visibility = View.VISIBLE } else tv.text = steps[0]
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
        if(inTrade) { prefs.edit().putBoolean("paperPending",true).apply(); inTrade=false }
        ocr.close()
        if (::wm.isInitialized) { runCatching { wm.removeView(panel) }; runCatching { wm.removeView(calib) }; runCatching { wm.removeView(resultView) } }
        runCatching { vd?.release() }; runCatching { reader?.close() }; runCatching { proj?.stop() }; proj=null
        super.onDestroy()
    }
}
