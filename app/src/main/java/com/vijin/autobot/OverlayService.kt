package com.vijin.autobot

import android.animation.ValueAnimator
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
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.DisplayMetrics
import android.util.TypedValue
import android.text.TextUtils
import android.view.*
import android.widget.*
import androidx.core.app.ServiceCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var prefs: SharedPreferences
    private val h = Handler(Looper.getMainLooper())
    private var proj: MediaProjection? = null
    private var reader: ImageReader? = null
    private var vd: VirtualDisplay? = null
    private var panel: View? = null
    private var bubble: View? = null
    private var fx: ScanFxView? = null
    private var calib: View? = null
    private var resultView: View? = null
    private lateinit var panelLp: WindowManager.LayoutParams
    private lateinit var bubbleLp: WindowManager.LayoutParams
    private lateinit var root: LinearLayout
    private lateinit var bubbleRing: GradientDrawable
    private lateinit var ring: ScoreRingView
    private lateinit var bar: BarView
    private lateinit var tvPair: TextView
    private lateinit var tvBadge: TextView
    private lateinit var tvOtc: TextView
    private lateinit var tvTf: TextView
    private lateinit var tvSig: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvTimer: TextView
    private lateinit var tvStart: TextView
    private lateinit var tvStats: TextView
    private var scrW = 0; private var scrH = 0
    private var scanning = false
    private var wins = 0; private var losses = 0; private var draws = 0; private var unknown = 0; private var lossRun = 0
    private var inTrade = false; private var tradeCall = false; private var entryY = 0
    private var tradeEnd = 0L; private var cooldown = 0L; private var tradeDuration = 0
    private var tradeMarket: MarketContext? = null
    private var tradeRegion: Rect? = null
    private var armed = false; private var armedCall = false; private var entryAt = 0L; private var entryWall = 0L
    private var armedCtx: MarketContext? = null
    private var lastSig: Signal? = null; private var lastSigAt = 0L
    private var balance: Double? = null; private var balBefore: Double? = null; private var balMid: Double? = null
    private var live = false; private var placed = 0
    private val ocr = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private var busy = false
    private var market: MarketContext? = null
    private var candidate: MarketContext? = null
    private var confirmations = 0
    private var chartRegion: Rect? = null
    private var buyPt: Point? = null; private var sellPt: Point? = null; private var demoShown = false
    private var tintMode = -1
    private var acct = ""
    private var preScore = 0
    private var confirming = false
    private var lastControlY: Int? = null
    private val offsets = ArrayDeque<Long>()
    private var brokerOffset = 0L
    private var armedTf = 0
    private lateinit var tvTitle: TextView

    private val green = Color.parseColor("#3DDC84")
    private val red = Color.parseColor("#FF4D6D")
    private val purple = Color.parseColor("#B388FF")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun shape(c: String, r: Int, stroke: String? = null) = GradientDrawable().apply {
        setColor(Color.parseColor(c)); cornerRadius = dp(r).toFloat()
        if (stroke != null) setStroke(dp(1), Color.parseColor(stroke))
    }
    private fun clock(ms: Long) = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(ms))
    private fun mmss(ms: Long): String { val s = ((ms + 999) / 1000).coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }
    private fun durShort(s: Int) = if (s >= 3600) "${s / 3600}H" else if (s >= 60) "${s / 60}M" else "${s}S"
    private fun durLong(s: Int) = if (s >= 3600) "${s / 3600} HR" else if (s >= 60) "${s / 60} MIN" else "$s SEC"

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
        scrW = dm.widthPixels; scrH = dm.heightPixels
        reader = ImageReader.newInstance(scrW, scrH, PixelFormat.RGBA_8888, 2)
        vd = proj!!.createVirtualDisplay("cap", scrW, scrH, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, null)
        buildFx(); buildPanel(); buildBubble()
        h.postDelayed(tick, 1000); h.post(fast)
        return START_NOT_STICKY
    }

    // ---------- loops ----------
    private val tick = object : Runnable {
        override fun run() {
            try { if (calib == null && (scanning || inTrade)) captureStep() } catch (e: Exception) { tvStatus.text = "Err: ${e.message}" }
            h.postDelayed(this, 1000)
        }
    }

    private val fast = object : Runnable {
        override fun run() {
            val nowEl = SystemClock.elapsedRealtime()
            if (armed) {
                val left = entryAt - nowEl
                tvTimer.text = if (left > 0) "CLOSE IN ${mmss(left)}" else "CONFIRMING…"
                val fr = armedTf * 1000L
                bar.progress = if (fr > 0) 1f - left.coerceIn(0, fr) / fr.toFloat() else 0f
                if (left <= 0 && !confirming) {
                    confirming = true; tvStatus.text = "CANDLE CLOSED · CONFIRMING SCORE"
                    h.postDelayed({ tryConfirm(0) }, 350)
                }
            } else if (inTrade) {
                val left = tradeEnd - nowEl
                tvTimer.text = if (left > 0) "CLOSES IN ${mmss(left)}" else "SETTLING…"
                bar.progress = 1f - left.coerceAtLeast(0) / (tradeDuration * 1000f)
            }
            h.postDelayed(this, 100)
        }
    }

    private fun captureStep() {
        val f = fx
        if (f != null && f.visibility == View.VISIBLE) {
            f.alpha = 0f
            h.postDelayed({ try { step() } catch (e: Exception) { tvStatus.text = "Err: ${e.message}" } finally { f.alpha = 1f } }, 90)
        } else step()
    }

    // ---------- capture + OCR ----------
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

    private fun overlayRects(): List<Rect> = listOf(panel, bubble).mapNotNull { v ->
        if (v == null || v.visibility != View.VISIBLE) null else {
            val l = IntArray(2); v.getLocationOnScreen(l); Rect(l[0], l[1], l[0] + v.width, l[1] + v.height)
        }
    }

    private fun chart(bmp: Bitmap, controlY: Int?): Signal? {
        val l = prefs.getInt("cL", 0); val t = prefs.getInt("cT", 0)
        val r = prefs.getInt("cR", 0); val b = prefs.getInt("cB", 0)
        val manual = l >= 0 && t >= 0 && r <= bmp.width && b <= bmp.height && r - l >= 50 && b - t >= 50
        val rect = if (manual) Rect(l, t, r, b) else {
            val bottom = controlY ?: return null
            Rect((bmp.width * .14).toInt(), (bmp.height * .12).toInt(), (bmp.width * .84).toInt(), bottom - (bmp.height * .025).toInt())
        }
        if (rect.width() < 50 || rect.height() < 80 || rect.bottom > bmp.height) return null
        chartRegion = Rect(rect)
        val crop = Bitmap.createBitmap(bmp, rect.left, rect.top, rect.width(), rect.height()).copy(Bitmap.Config.ARGB_8888, true)
        try {
            for (m in overlayRects()) {
                if (m.intersect(rect)) { m.offset(-rect.left, -rect.top); Canvas(crop).drawRect(m, Paint().apply { color = Color.BLACK }) }
            }
            return ChartAnalyzer.analyze(crop)
        } finally { crop.recycle() }
    }

    private fun step() {
        if (busy || resultView != null) return
        val bmp = capture()
        val capturedAt = SystemClock.elapsedRealtime()
        val capturedWall = System.currentTimeMillis()
        if (bmp == null) {
            if (inTrade && capturedAt >= tradeEnd + 6000) settle(2, null, null)
            return
        }
        busy = true
        ocr.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { rec -> onOcr(rec, bmp, capturedAt, capturedWall) }
            .addOnFailureListener { candidate = null; confirmations = 0; market = null; tvStatus.text = "OCR unavailable"; if (inTrade && SystemClock.elapsedRealtime() >= tradeEnd + 6000) settle(2, null, null) }
            .addOnCompleteListener { bmp.recycle(); busy = false }
    }

    private fun onOcr(rec: Text, bmp: Bitmap, capturedAt: Long, capturedWall: Long) {
        if (proj == null || calib != null) return
        val rects = overlayRects()
        val visible = rec.textBlocks.flatMap { it.lines }.filter { ln -> val bb = ln.boundingBox; bb == null || rects.none { r -> Rect.intersects(r, bb) } }
        val lines = visible.sortedBy { it.boundingBox?.top ?: 0 }.map { it.text }
        fun only(re: Regex): Point? {
            val m = visible.filter { re.containsMatchIn(it.text) && (it.boundingBox?.top ?: 0) > bmp.height * .5 }.mapNotNull { it.boundingBox }
            return if (m.size == 1) Point(m[0].centerX(), m[0].centerY()) else null
        }
        buyPt = only(Regex("(?i)\\b(buy|up)\\b")); sellPt = only(Regex("(?i)\\b(sell|down)\\b"))
        demoShown = visible.any { (it.boundingBox?.top ?: 0) < bmp.height * .25 && Regex("(?i)\\bdemo\\b").containsMatchIn(it.text) }
        if (demoShown) acct = "DEMO" else if (visible.any { (it.boundingBox?.top ?: 9999) < bmp.height * .25 && Regex("(?i)\\b(live|real)\\b").containsMatchIn(it.text) }) acct = "LIVE"
        tvTitle.text = "AutoBot Pro" + (if (acct.isNotEmpty()) " · $acct" else "")
        val numRe = Regex("""(\d{1,3}(?:[ ,]\d{3})+|\d+)\.\d{2}\b""")
        val bal = visible.filter { (it.boundingBox?.top ?: 9999) < bmp.height * .22 }
            .firstNotNullOfOrNull { numRe.find(it.text)?.value?.replace(",", "")?.replace(" ", "")?.toDoubleOrNull() }
        if (bal != null) balance = bal
        Regex("""(\d{2}):(\d{2}):(\d{2})[^0-9]{0,40}?UTC\s*([+-])(\d{1,2})(?::(\d{2}))?""").find(lines.joinToString("\n"))?.let { m ->
            val secs = m.groupValues[1].toInt() * 3600 + m.groupValues[2].toInt() * 60 + m.groupValues[3].toInt()
            val offMin = (if (m.groupValues[4] == "-") -1 else 1) * (m.groupValues[5].toInt() * 60 + (m.groupValues[6].toIntOrNull() ?: 0))
            val day = 86_400_000L
            var utcMs = (capturedWall / day) * day + (secs - offMin * 60) * 1000L
            utcMs += Math.round((capturedWall - utcMs).toDouble() / day) * day
            val off = utcMs + 500 - capturedWall
            if (abs(off) < 60_000) { offsets.addLast(off); if (offsets.size > 9) offsets.removeFirst(); brokerOffset = offsets.sorted()[offsets.size / 2] }
        }
        val ctx = MarketReader.parse(lines)
        val controlY = visible.filter { Regex("(?i)timer|investment|pending trade|payout").containsMatchIn(it.text) }.mapNotNull { it.boundingBox?.top }.filter { it > bmp.height * .45 }.minOrNull()
        if (controlY != null) lastControlY = controlY
        val now = SystemClock.elapsedRealtime()
        if (now - capturedAt > 2500) { candidate = null; confirmations = 0; return }
        if (ctx != null && ctx == candidate) confirmations++ else { candidate = ctx; confirmations = if (ctx == null) 0 else 1 }
        market = if (confirmations >= 2) ctx else null
        showMarket()
        if (inTrade) { handleTrade(bmp, controlY, now, bal); return }
        if (!scanning) return
        val mk = market
        val sig = if (mk != null) chart(bmp, controlY) else null
        if (sig == null || mk == null) {
            ring.score = 0; setPill("WAIT", Color.LTGRAY)
            if (armed && !confirming) disarm("Market lost - rescanning")
            tvStatus.text = if (mk == null) "Reading pair / timer…" else "Searching candle area…"
            return
        }
        lastSig = sig; lastSigAt = now
        ring.score = sig.score
        val col = if (sig.call) green else red
        ring.accent = col; bar.color = col
        setPill(if (sig.call) "▲ CALL" else "▼ PUT", col); tint(if (sig.call) 1 else 2); setBubble(col)
        if (lossRun >= prefs.getInt("maxLoss", 3).coerceAtLeast(1)) { if (armed) disarm(""); tvStatus.text = "STOPPED: loss limit"; return }
        val good = sig.score >= minScore()
        if (armed) {
            if (confirming) return
            if (!good || sig.call != armedCall) disarm("Setup lost - rescanning")
            else { preScore = sig.score; tvStatus.text = "${if (sig.call) "CALL" else "PUT"} ${sig.score} · CONFIRM AT CANDLE CLOSE" }
            return
        }
        val frMs = tfOf(mk) * 1000L
        val toClose = if (frMs > 0) frMs - (brokerNow() % frMs) else 15_000L
        if (toClose > 15_000L) {
            val wait = mmss(toClose - 15_000L)
            tvStatus.text = "SCORE ${sig.score} · ANALYSIS IN $wait"; tvTimer.text = "ANALYSIS $wait"; return
        }
        tvTimer.text = ""
        if (toClose < 1500L) { tvStatus.text = "NEXT CANDLE · WAITING"; return }
        if (good && now >= cooldown) {
            val blk = autoBlocker(sig)
            if (blk != null) tvStatus.text = blk else arm(sig, mk, now)
        } else tvStatus.text = if (good) "COOLDOWN…" else "SCORE ${sig.score} < ${minScore()} · NO SETUP YET"
    }

    // ---------- trade flow ----------
    private fun brokerNow() = System.currentTimeMillis() + brokerOffset
    private fun expOf(ctx: MarketContext) = if (ctx.expiry > 0) ctx.expiry else prefs.getInt("tf", 0).let { if (it > 0) it else 15 }
    private fun tfOf(ctx: MarketContext) = if (ctx.frame > 0) ctx.frame else prefs.getInt("tf", 0).let { if (it > 0) it else expOf(ctx) }
    private fun minScore() = prefs.getInt("minScore", 80).coerceIn(70, 100)

    private fun autoBlocker(sig: Signal): String? {
        if (!prefs.getBoolean("auto", false)) return null
        return when {
            AutoTapService.instance == null -> "ENABLE ACCESSIBILITY - TAP HERE"
            !demoShown && !prefs.getBoolean("allowReal", false) -> "SWITCH TO DEMO ACCOUNT (or allow REAL)"
            (if (sig.call) buyPt else sellPt) == null -> "BUY/SELL BUTTON NOT FOUND - MOVE PANEL"
            placed >= prefs.getInt("maxTrades", 20) -> "TRADE LIMIT REACHED"
            else -> null
        }
    }
    private fun arm(sig: Signal, ctx: MarketContext, now: Long) {
        val tfSec = tfOf(ctx)
        armedTf = tfSec
        val fr = tfSec * 1000L
        val wall = brokerNow()
        var b = if (fr > 0) (wall / fr + 1) * fr else wall + 1500
        if (fr > 0 && b - wall < 1500) b += fr
        entryWall = b; entryAt = SystemClock.elapsedRealtime() + (b - wall)
        armed = true; confirming = false; preScore = sig.score; armedCall = sig.call; armedCtx = ctx
        tvStatus.text = "${if (sig.call) "CALL" else "PUT"} ${sig.score} · CONFIRM AT CANDLE CLOSE"
        tvStart.text = "NEXT CANDLE ${clock(entryWall)}"
        syncFx()
    }

    private fun disarm(msg: String) {
        armed = false; confirming = false; tvStatus.text = msg; tvTimer.text = ""; tvStart.text = ""; bar.progress = 0f; syncFx()
    }

    private fun tryConfirm(attempt: Int) {
        if (!armed) return
        val bmp = capture()
        if (bmp == null) {
            if (attempt < 12) h.postDelayed({ tryConfirm(attempt + 1) }, 120) else disarm("No fresh screen - skipped")
            return
        }
        val sg = try { chart(bmp, lastControlY) } finally { bmp.recycle() }
        val cx = armedCtx; val nowEl = SystemClock.elapsedRealtime()
        armed = false; confirming = false
        if (sg == null || cx == null) { disarm("Confirmation failed - rescanning"); return }
        lastSig = sg; lastSigAt = nowEl
        when {
            sg.call != armedCall -> { cooldown = nowEl + 2000; disarm("NOT CONFIRMED · direction changed"); return }
            sg.score < preScore || sg.score < minScore() -> { cooldown = nowEl + 2000; disarm("NOT CONFIRMED · score ${sg.score} < $preScore"); return }
        }
        tvStatus.text = "CONFIRMED ${sg.score} · PLACING"
        if (!enter(sg, cx, nowEl)) disarm(tvStatus.text.toString())
    }

    private fun enter(sig: Signal, ctx: MarketContext, now: Long): Boolean {
        if (inTrade) return false
        live = prefs.getBoolean("auto", false)
        if (live) {
            val msg = autoBlocker(sig)
            if (msg != null) { tvStatus.text = msg; return false }
            val pt = if (sig.call) buyPt else sellPt
            AutoTapService.instance!!.tap(pt!!.x.toFloat(), pt.y.toFloat()); placed++
        }
        balBefore = balance; balMid = null
        inTrade = true; tradeCall = sig.call; entryY = sig.closeY
        tradeMarket = ctx; tradeRegion = chartRegion?.let { Rect(it) }; tradeDuration = expOf(ctx); tradeEnd = now + tradeDuration * 1000L
        prefs.edit().putBoolean("paperPending", true).apply()
        tvStatus.text = if (live) (if (sig.call) "BUY PLACED" else "SELL PLACED") else if (sig.call) "PAPER BUY PLACED" else "PAPER SELL PLACED"
        tvStart.text = "STARTED ${clock(System.currentTimeMillis())}"
        syncFx()
        return true
    }

    private fun handleTrade(bmp: Bitmap, controlY: Int?, now: Long, bal: Double?) {
        val bb = balBefore
        if (now < tradeEnd) {
            if (balMid == null && bb != null && bal != null && abs(bal - bb) > 0.004) balMid = bal
            return
        }
        val bm = balMid
        if (bb != null && bm != null && bal != null) {
            if (bal > bm + 0.004) { val d = bal - bb; settle(if (d > 0.004) 1 else 0, d, bal); return }
            if (now >= tradeEnd + 4500) settle(-1, bal - bb, bal)
            return
        }
        if (now >= tradeEnd + 2500) {
            val sg = if (market != null) chart(bmp, controlY) else null
            val diff = if (sg == null) null else if (tradeCall) entryY - sg.closeY else sg.closeY - entryY
            settle(when { diff == null -> 2; diff >= 2 -> 1; diff <= -2 -> -1; else -> 0 }, null, bal)
        }
    }

    private fun settle(res: Int, delta: Double?, bal: Double?) {
        if (!inTrade) return
        inTrade = false; cooldown = SystemClock.elapsedRealtime() + 6000
        when (res) { 1 -> { wins++; lossRun = 0 }; -1 -> { losses++; lossRun++ }; 0 -> draws++; else -> unknown++ }
        val record = org.json.JSONObject().put("time", System.currentTimeMillis()).put("broker", tradeMarket?.broker).put("asset", tradeMarket?.asset)
            .put("frame", tradeMarket?.frame).put("expiry", tradeDuration).put("direction", if (tradeCall) "CALL" else "PUT")
            .put("live", live).put("delta", delta ?: org.json.JSONObject.NULL)
            .put("result", when (res) { 1 -> "WIN"; -1 -> "LOSS"; 0 -> "DRAW"; else -> "UNKNOWN" })
        val history = runCatching { org.json.JSONArray(prefs.getString("paperHistory", "[]") ?: "[]") }.getOrElse { org.json.JSONArray() }
        history.put(record); while (history.length() > 200) history.remove(0)
        prefs.edit().putBoolean("paperPending", false).putInt("paperWins", wins).putInt("paperLosses", losses).putInt("paperDraws", draws)
            .putInt("paperUnknown", unknown).putInt("paperLossRun", lossRun).putString("paperHistory", history.toString()).apply()
        refreshStats(); tvTimer.text = ""; tvStart.text = ""; bar.progress = 0f
        tvStatus.text = "SCANNING…"
        showResult(res, delta, bal)
        syncFx()
    }

    // ---------- UI ----------
    private fun showMarket() {
        val m = market
        val otc = m != null && m.asset.endsWith("OTC")
        tvPair.text = if (m == null) "Detecting market…" else m.asset
        tvPair.setTextColor(if (otc) Color.parseColor("#FFB74D") else Color.WHITE)
        tvOtc.visibility = View.GONE
        tvBadge.visibility = View.GONE
        tvTf.text = m?.let { (if (it.expiry > 0) durShort(it.expiry) else "—") + (if (otc) " · OTC" else "") } ?: ""
        if (!armed && !inTrade) tvStart.text = if (MarketReader.debug.isEmpty()) "" else "OCR: " + MarketReader.debug
    }

    private fun tint(m: Int) {
        if (m == tintMode) return
        tintMode = m
        val end = Color.parseColor("#EE1B1245")
        val start = when (m) { 1 -> Color.parseColor("#EE0E5A3E"); 2 -> Color.parseColor("#EEA81E52"); else -> Color.parseColor("#EE3A1F8F") }
        root.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(start, end)).apply { cornerRadius = dp(20).toFloat(); setStroke(dp(1), Color.parseColor("#88FFFFFF")) }
    }

    private fun setPill(t: String, c: Int) {
        tvSig.text = t; tvSig.setTextColor(c)
        tvSig.background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(Color.parseColor("#22FFFFFF")); setStroke(dp(2), c) }
    }

    private fun setBubble(c: Int) { if (::bubbleRing.isInitialized) bubbleRing.setStroke(dp(3), c) }

    private fun syncFx() {
        val f = fx ?: return
        val want = scanning && !inTrade && !armed && resultView == null && calib == null && prefs.getBoolean("scanFx", true)
        if (want) {
            if (f.visibility != View.VISIBLE) {
                val r = chartRegion
                f.setRegion((r?.top ?: (scrH * .12).toInt()).toFloat(), (r?.bottom ?: (scrH * .66).toInt()).toFloat())
                f.alpha = 1f; f.visibility = View.VISIBLE; f.start()
            }
        } else if (f.visibility == View.VISIBLE) { f.visibility = View.INVISIBLE; f.stop() }
    }

    private fun onBubbleTap() {
        if (calib != null) return
        if (!scanning) {
            scanning = true; panel?.visibility = View.VISIBLE; tvStatus.text = "SCANNING…"; setPill("SCAN", purple)
            placePanel()
        } else {
            val show = panel?.visibility != View.VISIBLE
            if (show) placePanel()
            panel?.visibility = if (show) View.VISIBLE else View.GONE
        }
        syncFx()
    }

    private fun placePanel() {
        val pw = dp(300)
        val right = bubbleLp.x + dp(66)
        panelLp.x = if (right + pw <= scrW) right else maxOf(0, bubbleLp.x - pw - dp(8))
        panelLp.y = maxOf(0, bubbleLp.y - dp(8))
        runCatching { wm.updateViewLayout(root, panelLp) }
    }

    private fun refreshStats() {
        val sb = SpannableStringBuilder()
        val hist = runCatching { org.json.JSONArray(prefs.getString("paperHistory", "[]") ?: "[]") }.getOrElse { org.json.JSONArray() }
        for (i in maxOf(0, hist.length() - 5) until hist.length()) {
            val c = when (hist.getJSONObject(i).optString("result")) { "WIN" -> green; "LOSS" -> red; else -> Color.LTGRAY }
            val st = sb.length; sb.append("● "); sb.setSpan(ForegroundColorSpan(c), st, st + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val tot = wins + losses
        sb.append(" $wins W · $losses L" + (if (tot > 0) " · ${wins * 100 / tot}%" else ""))
        tvStats.text = sb
    }

    private fun stopScan() {
        scanning = false; if (armed) disarm("")
        panel?.visibility = View.GONE; ring.score = 0; tint(0); setPill("SCAN", purple); setBubble(purple); syncFx()
    }

    private fun buildFx() {
        val v = ScanFxView(this); v.visibility = View.INVISIBLE; fx = v
        wm.addView(v, WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT))
    }

    private fun buildBubble() {
        bubbleLp = WindowManager.LayoutParams(dp(58), dp(58), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = dp(8); y = dp(220) }
        bubbleRing = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#101A3A")); setStroke(dp(3), purple) }
        val iv = ImageView(this).apply {
            setImageResource(R.drawable.bubble_logo); scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) { o.setOval(0, 0, v.width, v.height) } }
        }
        val fl = FrameLayout(this).apply { background = bubbleRing; setPadding(dp(5), dp(5), dp(5), dp(5)) }
        fl.addView(iv, FrameLayout.LayoutParams(-1, -1))
        var ox = 0; var oy = 0; var tx = 0f; var ty = 0f; var moved = false; var downAt = 0L
        fl.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { ox = bubbleLp.x; oy = bubbleLp.y; tx = e.rawX; ty = e.rawY; moved = false; downAt = e.eventTime }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - tx; val dy = e.rawY - ty
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    if (moved) { bubbleLp.x = ox + dx.toInt(); bubbleLp.y = oy + dy.toInt(); wm.updateViewLayout(fl, bubbleLp) }
                }
                MotionEvent.ACTION_UP -> if (!moved) { if (e.eventTime - downAt > 800) stopSelf() else onBubbleTap() }
            }
            true
        }
        bubble = fl
        wm.addView(fl, bubbleLp)
    }

    private fun buildPanel() {
        panelLp = WindowManager.LayoutParams(dp(300), -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = dp(12); y = dp(120) }
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(12)) }
        tint(0)
        fun icon(t: String, f: () -> Unit) = TextView(this).apply { text = t; setTextColor(Color.WHITE); textSize = 16f; setPadding(dp(8), 0, dp(8), 0); setOnClickListener { f() } }
        fun tv(sz: Float, col: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply { textSize = sz; setTextColor(col); if (bold) typeface = Typeface.DEFAULT_BOLD }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        tvTitle = tv(13f, Color.parseColor("#E0A8FF"), true).apply { text = "AutoBot Pro" }
        head.addView(tvTitle, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(icon("⚙") { startCalibration() })
        head.addView(icon("–") { panel?.visibility = View.GONE })
        head.addView(icon("✕") { if (!inTrade) stopScan() })
        var ox = 0; var oy = 0; var tx = 0f; var ty = 0f
        head.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { ox = panelLp.x; oy = panelLp.y; tx = e.rawX; ty = e.rawY }
                MotionEvent.ACTION_MOVE -> { panelLp.x = ox + (e.rawX - tx).toInt(); panelLp.y = oy + (e.rawY - ty).toInt(); wm.updateViewLayout(root, panelLp) }
            }
            true
        }
        ring = ScoreRingView(this)
        tvPair = tv(16f, Color.WHITE, true).apply { text = "Detecting market…"; maxLines = 1; setAutoSizeTextTypeUniformWithConfiguration(11, 16, 1, TypedValue.COMPLEX_UNIT_SP) }
        tvOtc = tv(20f, Color.WHITE, true).apply { text = "OTC"; visibility = View.GONE }
        tvBadge = tv(9f, Color.BLACK, true).apply { setPadding(dp(7), dp(2), dp(7), dp(2)); visibility = View.GONE }
        tvTf = tv(13f, Color.LTGRAY, true).apply { setPadding(dp(8), 0, 0, 0) }
        tvSig = tv(18f, Color.WHITE, true).apply { setPadding(dp(16), dp(5), dp(16), dp(5)); gravity = Gravity.CENTER }
        setPill("SCAN", purple)
        val badgeRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; addView(tvBadge); addView(tvTf) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        val pairRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; addView(tvPair, LinearLayout.LayoutParams(-1, -2)); addView(tvOtc, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(6) }) }
        col.addView(pairRow, LinearLayout.LayoutParams(-1, -2)); col.addView(badgeRow, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(3) })
        col.addView(tvSig, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) })
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(ring, LinearLayout.LayoutParams(dp(92), dp(92))); row.addView(col, LinearLayout.LayoutParams(dp(180), -2))
        bar = BarView(this)
        tvStatus = tv(10f, Color.LTGRAY, true).apply { text = "Tap bubble to scan"; setPadding(0, dp(5), 0, dp(5)) }
        tvStatus.setOnClickListener { if (tvStatus.text.contains("ACCESSIBILITY")) startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        tvTimer = tv(13f, Color.WHITE, true)
        tvStart = tv(10f, Color.LTGRAY).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
        tvStats = tv(10f, Color.LTGRAY)
        val r3 = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        r3.addView(tvStatus, LinearLayout.LayoutParams(0, -2, 1f)); r3.addView(tvTimer)
        val r4 = LinearLayout(this)
        r4.addView(tvStart, LinearLayout.LayoutParams(0, -2, 1f)); r4.addView(tvStats)
        root.addView(head); root.addView(row)
        root.addView(bar, LinearLayout.LayoutParams(-1, dp(5)).apply { topMargin = dp(8); bottomMargin = dp(4) })
        root.addView(r3); root.addView(r4)
        root.visibility = View.GONE
        refreshStats()
        panel = root
        wm.addView(root, panelLp)
    }

    private fun showResult(res: Int, delta: Double?, bal: Double?) {
        val c = when (res) { 1 -> green; -1 -> red; else -> Color.LTGRAY }
        val title = when (res) { 1 -> "TRADE WIN"; -1 -> "TRADE LOSS"; 0 -> "DRAW"; else -> "RESULT UNKNOWN" }
        val amt = if (delta != null) (if (delta >= 0) "+$" else "-$") + "%,.2f".format(abs(delta)) else "ESTIMATED"
        fun t(s: String, sz: Float, col: Int, bold: Boolean = true) = TextView(this).apply { text = s; textSize = sz; setTextColor(col); if (bold) typeface = Typeface.DEFAULT_BOLD }
        fun cell(label: String, value: String, vc: Int = Color.WHITE) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(6), dp(12), dp(6))
            addView(t(label, 9f, Color.LTGRAY)); addView(t(value, 13f, vc))
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(18), dp(10), dp(18), dp(16)); background = shape("#F2101A3A", 22, "#99FFFFFF") }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(t("AutoBot Pro", 13f, Color.parseColor("#E0A8FF")), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(t("✕", 16f, Color.WHITE).apply { setPadding(dp(8), dp(4), dp(4), dp(4)); setOnClickListener { runCatching { wm.removeView(box) }; resultView = null; syncFx() } })
        box.addView(head, LinearLayout.LayoutParams(-1, -2))
        val badge = t(when (res) { 1 -> "✓"; -1 -> "✕"; else -> "=" }, 34f, c).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#22FFFFFF")); setStroke(dp(3), c) }
        }
        box.addView(badge, LinearLayout.LayoutParams(dp(72), dp(72)).apply { topMargin = dp(10) })
        box.addView(t(title, 20f, c).apply { setPadding(0, dp(8), 0, 0) })
        box.addView(t(amt, 30f, Color.WHITE))
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = shape("#33FFFFFF", 14, "#44FFFFFF") }
        val r1 = LinearLayout(this); val r2 = LinearLayout(this)
        r1.addView(cell("ASSET", tradeMarket?.asset ?: "—"), LinearLayout.LayoutParams(0, -2, 1f))
        r1.addView(cell("DIRECTION", if (tradeCall) "BUY" else "SELL", if (tradeCall) green else red), LinearLayout.LayoutParams(0, -2, 1f))
        r2.addView(cell("DURATION", durLong(tradeDuration)), LinearLayout.LayoutParams(0, -2, 1f))
        r2.addView(cell("BALANCE", if (bal != null) "$" + "%,.2f".format(bal) else "—"), LinearLayout.LayoutParams(0, -2, 1f))
        grid.addView(r1); grid.addView(r2)
        box.addView(grid, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        box.addView(t("✓ AUTO CLOSE", 11f, c).apply { setPadding(dp(14), dp(4), dp(14), dp(4)); background = shape("#22FFFFFF", 16, "#88" + String.format("%06X", c and 0xFFFFFF)) },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10) })
        val pb = BarView(this).apply { color = c }
        box.addView(pb, LinearLayout.LayoutParams(-1, dp(4)).apply { topMargin = dp(8) })
        ValueAnimator.ofFloat(0f, 1f).apply { duration = 6000; addUpdateListener { pb.progress = it.animatedValue as Float }; start() }
        val lp = WindowManager.LayoutParams(dp(300), -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.CENTER }
        wm.addView(box, lp)
        resultView = box
        h.postDelayed({ if (resultView === box) { runCatching { wm.removeView(box) }; resultView = null; syncFx() } }, 6000)
    }

    private fun startCalibration() {
        if (inTrade) return
        var sx = 0f; var sy = 0f
        panel?.visibility = View.GONE
        val tv = TextView(this).apply { text = "Drag from chart top-left to bottom-right"; setTextColor(Color.WHITE); textSize = 20f; gravity = Gravity.CENTER; setBackgroundColor(Color.parseColor("#B0000000")) }
        calib = tv; syncFx()
        tv.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY }
                MotionEvent.ACTION_UP -> {
                    prefs.edit().putInt("cL", minOf(sx, e.rawX).toInt()).putInt("cT", minOf(sy, e.rawY).toInt())
                        .putInt("cR", maxOf(sx, e.rawX).toInt()).putInt("cB", maxOf(sy, e.rawY).toInt()).apply()
                    wm.removeView(tv); calib = null; panel?.visibility = View.VISIBLE; syncFx()
                }
            }
            true
        }
        wm.addView(tv, WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT))
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        if (inTrade) { prefs.edit().putBoolean("paperPending", true).apply(); inTrade = false }
        ocr.close()
        if (::wm.isInitialized) { for (v in listOf(panel, bubble, fx, calib, resultView)) runCatching { wm.removeView(v) } }
        runCatching { vd?.release() }; runCatching { reader?.close() }; runCatching { proj?.stop() }; proj = null
        super.onDestroy()
    }
}
