package com.vijin.autobot

import android.animation.ValueAnimator
import android.app.*
import android.content.*
import android.content.res.ColorStateList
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
    private var lastMarketAt = 0L
    private lateinit var hero: LinearLayout
    private lateinit var statsBox: LinearLayout
    private lateinit var statsFull: LinearLayout
    private lateinit var tvMini: TextView
    private lateinit var tvProfit: TextView
    private lateinit var tvStatsPair: TextView
    private lateinit var tvSince: TextView
    private lateinit var tvTrades: TextView
    private lateinit var tvWins: TextView
    private lateinit var tvLosses: TextView
    private lateinit var tvRate: TextView
    private lateinit var tvDots: TextView
    private lateinit var rateBar: BarView
    private lateinit var tvStop: TextView
    private lateinit var volBars: VolBarsView
    private lateinit var tvSetup: TextView
    private var pillAnim = false
    private var profit = 0.0
    private var curSym = ""
    private var lastPrice = ""
    private var stopAfterTrade = false
    private var statTick = 0
    private var brokerOffMin = Int.MIN_VALUE
    private val frameVotes = ArrayDeque<Int>()
    private var frameAuto = 0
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
        profit = prefs.getString("paperProfit", "0")?.toDoubleOrNull() ?: 0.0
        curSym = prefs.getString("cur", "") ?: ""
        if (prefs.getLong("statsSince", 0L) == 0L) prefs.edit().putLong("statsSince", System.currentTimeMillis()).apply()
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
        buildFx(); buildPanel(); buildBubble(); buildHint()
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
            if (pillAnim) { val k = ((nowEl / 350) % 4).toInt(); tvSig.text = "ANALYZING" + ".".repeat(k) + "\u2007".repeat(3 - k) }
            if (++statTick % 50 == 0) refreshStatsCard()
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

    private fun overlayRects(): List<Rect> = listOf(panel, bubble, hint).mapNotNull { v ->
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
            .addOnSuccessListener { rec -> try { onOcr(rec, bmp, capturedAt, capturedWall) } catch (e: Exception) { tvStatus.text = "ERR: ${e.javaClass.simpleName} ${e.message}" } }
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
        visible.firstOrNull { (it.boundingBox?.top ?: 9999) < bmp.height * .22 && numRe.containsMatchIn(it.text) }?.text
            ?.let { t -> Regex("[\u20B9\$\u20AC\u00A3]").find(t)?.value }
            ?.let { if (it != curSym) { curSym = it; prefs.edit().putString("cur", it).apply() } }
        val priceRe = Regex("""^\d{1,6}[.,]\d{3,5}$""")
        visible.filter { ln -> val bb = ln.boundingBox; bb != null && bb.left > bmp.width * .8 && priceRe.matches(ln.text.trim()) }
            .firstOrNull { ln ->
                val bb = ln.boundingBox!!
                val px = bmp.getPixel((bb.left - 8).coerceIn(0, bmp.width - 1), bb.centerY().coerceIn(0, bmp.height - 1))
                Color.blue(px) > 190 && Color.red(px) < 90 && Color.green(px) in 90..200
            }?.let { lastPrice = it.text.trim() }
        Regex("""(\d{2}):(\d{2}):(\d{2})[^0-9]{0,40}?UTC\s*([+-])(\d{1,2})(?::(\d{2}))?""").find(lines.joinToString("\n"))?.let { m ->
            val secs = m.groupValues[1].toInt() * 3600 + m.groupValues[2].toInt() * 60 + m.groupValues[3].toInt()
            val offMin = (if (m.groupValues[4] == "-") -1 else 1) * (m.groupValues[5].toInt() * 60 + (m.groupValues[6].toIntOrNull() ?: 0))
            val day = 86_400_000L
            var utcMs = (capturedWall / day) * day + (secs - offMin * 60) * 1000L
            utcMs += Math.round((capturedWall - utcMs).toDouble() / day) * day
            val off = utcMs + 500 - capturedWall
            brokerOffMin = offMin
            if (abs(off) < 60_000) { offsets.addLast(off); if (offsets.size > 9) offsets.removeFirst(); brokerOffset = offsets.sorted()[offsets.size / 2] }
        }
        val ctx = MarketReader.parse(lines)
        val controlY = visible.filter { Regex("(?i)timer|investment|pending trade|payout").containsMatchIn(it.text) }.mapNotNull { it.boundingBox?.top }.filter { it > bmp.height * .45 }.minOrNull()
        if (controlY != null) lastControlY = controlY
        val now = SystemClock.elapsedRealtime()
        if (now - capturedAt > 6000) { candidate = null; confirmations = 0; return }
        if (ctx != null && ctx == candidate) confirmations++ else { candidate = ctx; confirmations = if (ctx == null) 0 else 1 }
        val okCtx = if (confirmations >= 2) ctx else null
        if (okCtx != null) { market = okCtx; lastMarketAt = now }
        else if (market == null || now - lastMarketAt >= 5000 || (ctx != null && ctx != market)) market = null
        showMarket()
        if (hs != H.READ) updateSelPt(visible, bmp)
        if (hs != H.NONE && scanning && !inTrade) { huntStep(visible, bmp, controlY, now); return }
        if (inTrade) { handleTrade(bmp, controlY, now, bal); return }
        if (!scanning) return
        if (prefs.getBoolean("autoPair", false) && hs == H.NONE && !armed && selPt != null && AutoTapService.instance != null && now >= cooldown &&
            (huntAfterTrade || lastHuntAt == 0L || now - lastHuntAt > 120_000L)) { startHunt(now); return }
        val mk = market
        val sig = if (mk != null) chart(bmp, controlY) else null
        if (sig == null || mk == null) {
            ring.score = 0; setPill("WAIT", Color.LTGRAY); volBars.set(emptyList(), emptyList())
            if (armed && !confirming) disarm("Market lost - rescanning")
            tvStatus.text = if (mk == null) "No market · ${MarketReader.why}" else "Searching candle area…"
            return
        }
        lastSig = sig; lastSigAt = now
        learnFrame(sig, visible)
        volBars.set(sig.vols, sig.dirs)
        tvSetup.text = (if (sig.setup.isEmpty()) "no setup · bias" else sig.setup) + (if (sig.call) " ▲" else " ▼")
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


    // ---------- auto pair hunt (beta) ----------
    private enum class H { NONE, OPEN, READ, LOAD, SCORE }
    private data class Row(val name: String, val payout: Int, val pt: Point)
    private var hs = H.NONE
    private var hWait = 0L; private var hLoadAt = 0L; private var hTries = 0; private var hScrolls = 0; private var hIdx = 0
    private var hCands = listOf<String>()
    private var hTarget: String? = null
    private var hPick = false
    private val hRes = HashMap<String, Int>()
    private val hSamples = ArrayList<Int>()
    private var selPt: Point? = null
    private var lastHuntAt = 0L
    private var huntAfterTrade = false
    private var panelWas = false

    private var hint: TextView? = null
    private fun say(s: String) { tvStatus.text = s; hint?.let { it.text = s; it.visibility = View.VISIBLE } }
    private fun buildHint() {
        val t = TextView(this).apply {
            textSize = 11f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), dp(3), dp(10), dp(3)); background = shape("#E6101A3A", 12, "#66B388FF"); visibility = View.GONE
        }
        hint = t
        wm.addView(t, WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = dp(4) })
    }

    private fun updateSelPt(visible: List<Text.Line>, bmp: Bitmap) {
        val re = Regex("(?i)\\b[A-Z]{3}\\s*/\\s*[A-Z]{3}")
        val r = visible.filter { (it.boundingBox?.top ?: 0) > bmp.height * .6 && (it.boundingBox?.top ?: 0) < bmp.height * .85 && re.containsMatchIn(it.text) }.mapNotNull { it.boundingBox }.minByOrNull { it.top }
        if (r != null) selPt = Point(r.centerX(), r.centerY())
    }

    private fun parseRows(visible: List<Text.Line>): List<Row> {
        val pairRe = Regex("""(?i)\b([A-Z]{3})\s*/\s*([A-Z]{3})(?![A-Za-z])(\s*\(\s*(?:[O0]|[.…]|$)|\s+O(?:TC?)?(?![A-Za-z0-9]))?""")
        val payRe = Regex("""(\d{2,3})\s*%""")
        val out = ArrayList<Row>()
        for (ln in visible) {
            val bb = ln.boundingBox ?: continue
            val m = pairRe.find(ln.text) ?: continue
            val name = m.groupValues[1].uppercase() + "/" + m.groupValues[2].uppercase() + (if (m.groupValues[3].isNotEmpty()) " OTC" else "")
            var pay = payRe.find(ln.text)?.groupValues?.get(1)?.toIntOrNull()
            if (pay == null) {
                pay = visible.firstOrNull { o -> o !== ln && (o.boundingBox?.let { b2 -> abs(b2.centerY() - bb.centerY()) < bb.height() * 0.8 && b2.left > bb.right - 10 } == true) && payRe.containsMatchIn(o.text) }
                    ?.let { payRe.find(it.text)?.groupValues?.get(1)?.toIntOrNull() }
            }
            out.add(Row(name, pay ?: 0, Point(bb.centerX(), bb.centerY())))
        }
        return out.distinctBy { it.name }
    }

    private fun startHunt(now: Long) {
        hs = H.OPEN; hCands = emptyList(); hIdx = 0; hRes.clear(); hPick = false; hTarget = null; hWait = 0L
        panelWas = panel?.visibility == View.VISIBLE
        panel?.visibility = View.INVISIBLE
        syncFx(); say("AUTO PAIR · scanning pairs…")
    }

    private fun endHunt(msg: String, now: Long) {
        hs = H.NONE; hPick = false; lastHuntAt = now; huntAfterTrade = false
        if (panelWas) panel?.visibility = View.VISIBLE
        syncFx(); say(msg)
        h.postDelayed({ hint?.visibility = View.GONE }, 2500)
    }

    private fun nextOrPick(now: Long) { if (hIdx < hCands.size) { hs = H.OPEN; hWait = now + 300 } else pickBest(now) }

    private fun pickBest(now: Long) {
        val best = hRes.maxByOrNull { it.value }
        if (best == null) { endHunt("No pair could be scored", now); return }
        hTarget = best.key; hPick = true
        if (market?.asset == best.key) endHunt("BEST PAIR · ${best.key} · score ${best.value}", now) else { hs = H.OPEN; hWait = now + 300 }
    }

    private fun huntStep(visible: List<Text.Line>, bmp: Bitmap, controlY: Int?, now: Long) {
        if (now < hWait) return
        val svc = AutoTapService.instance
        if (svc == null) { endHunt("ENABLE ACCESSIBILITY (auto pair needs it)", now); return }
        when (hs) {
            H.OPEN -> {
                val p = selPt
                if (p == null || p.y < bmp.height * .5 || p.y > bmp.height * .86) { endHunt("Pair selector not found", now); return }
                svc.tap(p.x.toFloat(), p.y.toFloat()); hs = H.READ; hWait = now + 1100; hTries = 0; hScrolls = 0
            }
            H.READ -> {
                val sp = selPt
                val rows = parseRows(visible).filter { r -> r.pt.y > bmp.height * .12 && r.pt.y < bmp.height * .86 && (sp == null || abs(sp.y - r.pt.y) > 70) }
                if (rows.size < 2) {
                    if (++hTries > 3) endHunt("Pair list not found", now) else hWait = now + 800
                    return
                }
                if (hCands.isEmpty() && !hPick) {
                    val minPay = prefs.getInt("minPayout", 80)
                    val otcOk = prefs.getBoolean("huntOtc", true); val realOk = prefs.getBoolean("huntReal", true)
                    hCands = rows.filter { (it.payout == 0 || it.payout >= minPay) && (if (it.name.endsWith("OTC")) otcOk else realOk) }
                        .sortedByDescending { it.payout }.take(prefs.getInt("huntN", 5).coerceIn(2, 12)).map { it.name }
                    if (hCands.isEmpty()) { svc.back(); endHunt("No pairs match the payout filter", now); return }
                }
                val target = if (hPick) hTarget else hCands.getOrNull(hIdx)
                if (target == null) { svc.back(); pickBest(now); return }
                hTarget = target
                val row = rows.firstOrNull { it.name == target }
                if (row == null) {
                    if (hScrolls++ < 3) { svc.swipe(bmp.width / 2f, bmp.height * .72f, bmp.width / 2f, bmp.height * .38f); hWait = now + 900 }
                    else { svc.back(); if (hPick) endHunt("Best pair not visible in list", now) else { hIdx++; nextOrPick(now) } }
                    return
                }
                say("AUTO PAIR · " + (if (hPick) "selecting best" else "${hIdx + 1}/${hCands.size}") + " · $target")
                svc.tap(row.pt.x.toFloat(), row.pt.y.toFloat()); hs = H.LOAD; hLoadAt = now; hWait = now + 1800
            }
            H.LOAD -> {
                val mk = market
                if (mk != null && mk.asset == hTarget) {
                    if (hPick) endHunt("BEST PAIR · $hTarget · score ${hRes[hTarget] ?: 0}", now) else { hSamples.clear(); hs = H.SCORE }
                } else if (now - hLoadAt > 7000) {
                    if (hPick) endHunt("Could not switch pair", now) else { hIdx++; nextOrPick(now) }
                }
            }
            H.SCORE -> {
                val sg = chart(bmp, controlY)
                if (sg != null) hSamples.add(sg.score)
                if (hSamples.size >= 2 || now - hLoadAt > 10000) {
                    val t = hTarget
                    if (t != null && hSamples.isNotEmpty()) hRes[t] = hSamples.sum() / hSamples.size
                    hIdx++; nextOrPick(now)
                }
            }
            else -> {}
        }
    }

    // ---------- trade flow ----------
    private fun brokerNow() = System.currentTimeMillis() + brokerOffset
    private fun remainingToClose(): Int? {
        val c = MarketReader.closeSec
        if (c < 0 || brokerOffMin == Int.MIN_VALUE) return null
        val nowSec = (((brokerNow() / 1000) + brokerOffMin * 60L) % 86400 + 86400) % 86400
        var r = (c - nowSec).toInt(); if (r < 0) r += 86400
        return if (r in 2..43200) r else null
    }
    private fun autoTf() = prefs.getInt("tf", 0).let { if (it > 0) it else if (frameAuto > 0) frameAuto else 0 }
    private fun expOf(ctx: MarketContext) = if (ctx.expiry > 0) ctx.expiry else (remainingToClose() ?: autoTf().let { if (it > 0) it else 15 })
    private fun tfOf(ctx: MarketContext) = if (ctx.frame > 0) ctx.frame else autoTf().let { if (it > 0) it else if (ctx.expiry > 0) ctx.expiry else 60 }
    private fun frameKnown(mk: MarketContext) = if (mk.frame > 0) mk.frame else autoTf()
    private fun tradeTimeMismatch(mk: MarketContext, atEntry: Boolean): String? {
        val tf = frameKnown(mk)
        if (tf <= 0 || !prefs.getBoolean("matchTf", true)) return null
        val act = if (mk.expiry > 0) mk.expiry else if (atEntry) remainingToClose() else null
        if (act == null) return null
        return if (abs(act - tf) > maxOf(4, tf / 10)) "TRADE TIME ${durShort(act)} ≠ CANDLE ${durShort(tf)} · SET ${durShort(tf)}" else null
    }
    private fun frameLabel(s: Int) = if (s < 60) "S$s" else if (s < 3600) "M${s / 60}" else "H${s / 3600}"

    private fun axisPxPerMin(visible: List<Text.Line>, rect: Rect): Double? {
        val re = Regex("""^\s*(\d{1,2}):(\d{2})(?::(\d{2}))?\s*$""")
        val raw = visible.mapNotNull { ln ->
            val bb = ln.boundingBox ?: return@mapNotNull null
            if (bb.top < rect.bottom - 150 || bb.top > rect.bottom + 120) return@mapNotNull null
            val m = re.matchEntire(ln.text.trim()) ?: return@mapNotNull null
            val hh = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt()
            if (hh > 23 || mi > 59) return@mapNotNull null
            Triple(bb.centerX(), bb.top, hh * 60.0 + mi + (m.groupValues[3].toIntOrNull() ?: 0) / 60.0)
        }
        if (raw.size < 2) return null
        val medTop = raw.map { it.second }.sorted()[raw.size / 2]
        val labs = raw.filter { abs(it.second - medTop) < 30 }.sortedBy { it.first }
        val rates = ArrayList<Double>()
        for (i in 1 until labs.size) {
            var dm = labs[i].third - labs[i - 1].third; if (dm < 0) dm += 1440.0
            val dx = labs[i].first - labs[i - 1].first
            if (dm > 0.01 && dm <= 720 && dx > 20) rates.add(dx / dm)
        }
        if (rates.isEmpty()) return null
        rates.sort(); return rates[rates.size / 2]
    }

    private fun learnFrame(sig: Signal, visible: List<Text.Line>) {
        val r = chartRegion ?: return
        if (sig.pitch <= 0.0) return
        val ppm = axisPxPerMin(visible, r) ?: return
        val sec = sig.pitch / ppm * 60.0
        val best = intArrayOf(5, 10, 15, 30, 60, 120, 180, 300, 600, 900, 1800, 3600).minByOrNull { abs(Math.log(sec / it)) } ?: return
        if (abs(Math.log(sec / best)) > 0.25) return
        frameVotes.addLast(best); if (frameVotes.size > 7) frameVotes.removeFirst()
        frameAuto = frameVotes.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: best
    }
    private fun minScore() = prefs.getInt("minScore", 80).coerceIn(70, 100)

    private fun autoBlocker(sig: Signal): String? {
        if (!prefs.getBoolean("auto", false)) return null
        market?.let { tradeTimeMismatch(it, false) }?.let { return it }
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
            val tm = tradeTimeMismatch(ctx, true)
            if (tm != null) { tvStatus.text = tm; return false }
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
        inTrade = false; huntAfterTrade = true; cooldown = SystemClock.elapsedRealtime() + 6000
        when (res) { 1 -> { wins++; lossRun = 0 }; -1 -> { losses++; lossRun++ }; 0 -> draws++; else -> unknown++ }
        if (delta != null) { profit += delta; prefs.edit().putString("paperProfit", profit.toString()).apply() }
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
        if (stopAfterTrade || !prefs.getBoolean("series", true)) { stopAfterTrade = false; h.postDelayed({ if (!inTrade) stopScan() }, 6500) }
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
        tvTf.text = m?.let { mm ->
            val tfv = if (mm.frame > 0) mm.frame else autoTf()
            val trade = if (mm.expiry > 0) durShort(mm.expiry) else if (MarketReader.closeSec >= 0) "→" + "%02d:%02d".format(MarketReader.closeSec / 3600, MarketReader.closeSec % 3600 / 60) else "—"
            (if (tfv > 0) frameLabel(tfv) else "M?") + " · " + trade + (if (otc) " · OTC" else "")
        } ?: ""
        if (!armed && !inTrade) tvStart.text = if (m != null && lastPrice.isNotEmpty()) "● ${m.asset} · $lastPrice" else if (MarketReader.debug.isEmpty()) "" else "OCR: " + MarketReader.debug
        if (::tvStatsPair.isInitialized) tvStatsPair.text = m?.asset ?: "—"
    }

    private fun tint(m: Int) {
        if (m == tintMode) return
        tintMode = m
        val end = Color.parseColor("#EE1B1245")
        val start = when (m) { 1 -> Color.parseColor("#EE0E5A3E"); 2 -> Color.parseColor("#EEA81E52"); else -> Color.parseColor("#EE3A1F8F") }
        root.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(start, end)).apply { cornerRadius = dp(20).toFloat(); setStroke(dp(1), Color.parseColor("#88FFFFFF")) }
        applyHero(m)
    }

    private fun applyHero(m: Int) {
        if (!::hero.isInitialized) return
        val (a, b, s) = when (m) { 1 -> Triple("#0E5A3E", "#0B2A33", "#3DDC84"); 2 -> Triple("#7A1E4A", "#1B1245", "#FF4D6D"); else -> Triple("#0E3B3F", "#0B2A33", "#5CE1E6") }
        hero.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.parseColor(a), Color.parseColor(b))).apply { cornerRadius = dp(16).toFloat(); setStroke(dp(2), Color.parseColor(s)) }
    }

    private fun setPill(t: String, c: Int) {
        pillAnim = (t == "SCAN" || t == "WAIT")
        tvSig.text = if (pillAnim) "ANALYZING" else t
        tvSig.setTextColor(c)
        tvSig.background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(Color.parseColor("#22FFFFFF")); setStroke(dp(2), c) }
    }

    private fun setBubble(c: Int) { if (::bubbleRing.isInitialized) bubbleRing.setStroke(dp(3), c) }

    private fun syncFx() {
        val f = fx ?: return
        val want = scanning && !inTrade && !armed && hs == H.NONE && resultView == null && calib == null && prefs.getBoolean("scanFx", true)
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

    private fun sinceText(): String {
        val s = prefs.getLong("statsSince", 0L); if (s == 0L) return ""
        val mins = ((System.currentTimeMillis() - s) / 60000).toInt()
        return "since " + SimpleDateFormat("HH:mm", Locale.US).format(Date(s)) + " · " + (if (mins >= 60) "${mins / 60}h " else "") + "${mins % 60}m"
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
        refreshStatsCard()
    }

    private fun refreshStatsCard() {
        if (!::statsBox.isInitialized) return
        val tot = wins + losses
        val rate = if (tot > 0) wins * 100 / tot else 0
        val pc = if (profit >= 0) green else red
        val ptxt = (if (profit >= 0) "+" else "-") + curSym + "%,.2f".format(abs(profit))
        val open = prefs.getBoolean("statsOpen", false)
        tvProfit.text = ptxt; tvProfit.setTextColor(pc)
        tvMini.text = "$ptxt · $rate% · ${wins}W ${losses}L  " + (if (open) "▴" else "▾"); tvMini.setTextColor(pc)
        tvTrades.text = "${wins + losses + draws}"; tvWins.text = "$wins"; tvLosses.text = "$losses"
        tvRate.text = "$rate%"; rateBar.progress = rate / 100f
        tvSince.text = sinceText()
        val hist = runCatching { org.json.JSONArray(prefs.getString("paperHistory", "[]") ?: "[]") }.getOrElse { org.json.JSONArray() }
        val sb = SpannableStringBuilder()
        for (i in maxOf(0, hist.length() - 12) until hist.length()) {
            val c = when (hist.getJSONObject(i).optString("result")) { "WIN" -> green; "LOSS" -> red; else -> Color.LTGRAY }
            val st = sb.length; sb.append("● "); sb.setSpan(ForegroundColorSpan(c), st, st + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        tvDots.text = sb
        statsFull.visibility = if (open) View.VISIBLE else View.GONE
    }

    private fun resetStats() {
        if (inTrade) return
        wins = 0; losses = 0; draws = 0; unknown = 0; lossRun = 0; profit = 0.0
        prefs.edit().remove("paperHistory").putInt("paperWins", 0).putInt("paperLosses", 0).putInt("paperDraws", 0).putInt("paperUnknown", 0)
            .putInt("paperLossRun", 0).putString("paperProfit", "0").putLong("statsSince", System.currentTimeMillis()).apply()
        refreshStats()
    }

    private fun buildStatsCard(): LinearLayout {
        fun t(s: String, sz: Float, col: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply { text = s; textSize = sz; setTextColor(col); if (bold) typeface = Typeface.DEFAULT_BOLD }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = shape("#33000000", 14, "#33FFFFFF"); setPadding(dp(10), dp(6), dp(10), dp(8)) }
        tvMini = t("", 12f, green, true)
        tvMini.setOnClickListener { prefs.edit().putBoolean("statsOpen", !prefs.getBoolean("statsOpen", false)).apply(); refreshStatsCard() }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(t("STATS", 10f, Color.parseColor("#E0A8FF"), true).apply { setPadding(0, 0, dp(8), 0) })
        top.addView(tvMini, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(t("↺", 16f, Color.WHITE, true).apply { setPadding(dp(8), 0, dp(4), 0); setOnClickListener { resetStats() } })
        box.addView(top)
        statsFull = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        tvProfit = t("+0.00", 26f, green, true)
        tvStatsPair = t("—", 12f, Color.WHITE, true).apply { setPadding(dp(10), dp(3), dp(10), dp(3)); background = shape("#33FFFFFF", 12, "#55FFFFFF") }
        tvSince = t("", 10f, Color.LTGRAY)
        tvTrades = t("0", 18f, Color.WHITE, true); tvWins = t("0", 18f, green, true); tvLosses = t("0", 18f, red, true)
        fun tile(v: TextView, l: String) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(4), dp(6), dp(4), dp(6)); background = shape("#26FFFFFF", 10)
            addView(v); addView(t(l, 8f, Color.LTGRAY, true))
        }
        val tiles = LinearLayout(this)
        tiles.addView(tile(tvTrades, "TRADES"), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(4) })
        tiles.addView(tile(tvWins, "WINS"), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(4) })
        tiles.addView(tile(tvLosses, "LOSSES"), LinearLayout.LayoutParams(0, -2, 1f))
        tvRate = t("0%", 12f, green, true)
        val rr = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        rr.addView(t("WIN RATE", 9f, Color.LTGRAY, true), LinearLayout.LayoutParams(0, -2, 1f)); rr.addView(tvRate)
        rateBar = BarView(this).apply { color = green; trackColor = Color.parseColor("#66FF4D6D") }
        tvDots = t("", 14f)
        statsFull.addView(t("PROFIT", 9f, Color.LTGRAY, true).apply { setPadding(0, dp(6), 0, 0) })
        statsFull.addView(tvProfit)
        val chipRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        chipRow.addView(tvStatsPair); chipRow.addView(tvSince.apply { setPadding(dp(8), 0, 0, 0) })
        statsFull.addView(chipRow, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
        statsFull.addView(tiles, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        statsFull.addView(rr, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        statsFull.addView(rateBar, LinearLayout.LayoutParams(-1, dp(6)).apply { topMargin = dp(3) })
        statsFull.addView(tvDots, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        box.addView(statsFull)
        statsBox = box
        return box
    }

    private fun stopScan() {
        scanning = false; hs = H.NONE; if (armed) disarm("")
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
        row.addView(ring, LinearLayout.LayoutParams(dp(84), dp(84))); row.addView(col, LinearLayout.LayoutParams(dp(166), -2))
        bar = BarView(this)
        tvStatus = tv(10f, Color.LTGRAY, true).apply { text = "Tap bubble to scan"; setPadding(0, dp(5), 0, dp(5)) }
        tvStatus.setOnClickListener { if (tvStatus.text.contains("ACCESSIBILITY")) startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        tvTimer = tv(13f, Color.WHITE, true)
        tvStart = tv(10f, Color.LTGRAY).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
        tvStats = tv(10f, Color.LTGRAY)
        val r3 = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        r3.addView(tvStatus, LinearLayout.LayoutParams(0, -2, 1f)); r3.addView(tvTimer)
        val r4 = LinearLayout(this)
        r4.addView(tvStart, LinearLayout.LayoutParams(0, -2, 1f))
        statsBox = buildStatsCard()
        hero = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        hero.addView(row); applyHero(0)
        root.addView(head)
        root.addView(statsBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        root.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        volBars = VolBarsView(this)
        tvSetup = tv(10f, Color.LTGRAY, true).apply { text = "CWRV · reading last 3-4 candles"; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
        val cwRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(8), dp(4), 0) }
        cwRow.addView(tv(9f, Color.parseColor("#E0A8FF"), true).apply { text = "CWRV VOL"; setPadding(0, 0, dp(8), 0) })
        cwRow.addView(volBars, LinearLayout.LayoutParams(dp(64), dp(26)))
        cwRow.addView(tvSetup, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) })
        root.addView(cwRow)
        root.addView(bar, LinearLayout.LayoutParams(-1, dp(5)).apply { topMargin = dp(8); bottomMargin = dp(4) })
        root.addView(r3); root.addView(r4)
        val cb = CheckBox(this).apply {
            text = "Series · press STOP to stop"; textSize = 11f; setTextColor(Color.LTGRAY); isChecked = prefs.getBoolean("series", true)
            buttonTintList = ColorStateList.valueOf(purple)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("series", on).apply() }
        }
        root.addView(cb, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        tvStop = tv(14f, Color.WHITE, true).apply {
            text = "■  STOP"; gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(10)); background = shape("#66FFFFFF", 12, "#88FFFFFF")
            setOnClickListener { if (inTrade) { stopAfterTrade = true; tvStatus.text = "STOP after this trade" } else stopScan() }
        }
        root.addView(tvStop, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        root.addView(tv(9f, Color.parseColor("#FFC857"), true).apply { text = "⚠ Informational signal · not financial advice · trade at your own risk"; gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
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
        if (::wm.isInitialized) { for (v in listOf(panel, bubble, hint, fx, calib, resultView)) runCatching { wm.removeView(v) } }
        runCatching { vd?.release() }; runCatching { reader?.close() }; runCatching { proj?.stop() }; proj = null
        super.onDestroy()
    }
}
