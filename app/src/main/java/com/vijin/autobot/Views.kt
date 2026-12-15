package com.vijin.autobot

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.View

class ScoreRingView(c: Context) : View(c) {
    var score = 0
        set(v) { field = v; invalidate() }
    var accent = Color.parseColor("#FF4D6D")
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(cv: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = minOf(width, height) / 2f - 4f
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f
        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0 - 90)
            p.color = if (i < score * 60 / 100) accent else Color.parseColor("#44FFFFFF")
            cv.drawLine((cx + Math.cos(a) * (r - 9)).toFloat(), (cy + Math.sin(a) * (r - 9)).toFloat(),
                (cx + Math.cos(a) * r).toFloat(), (cy + Math.sin(a) * r).toFloat(), p)
        }
        p.style = Paint.Style.FILL; p.color = Color.WHITE; p.textAlign = Paint.Align.CENTER
        p.isFakeBoldText = true; p.textSize = r * 0.62f
        cv.drawText("$score", cx, cy + r * 0.15f, p)
        p.textSize = r * 0.2f
        cv.drawText("SCORE", cx, cy + r * 0.5f, p)
    }
}

class BarView(c: Context) : View(c) {
    var progress = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var color = Color.parseColor("#FF4D6D")
        set(v) { field = v; invalidate() }
    var trackColor = Color.parseColor("#33FFFFFF")
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(cv: Canvas) {
        val r = height / 2f
        p.color = trackColor
        cv.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, p)
        p.color = color
        cv.drawRoundRect(0f, 0f, width * progress, height.toFloat(), r, r, p)
    }
}

/** Neon scan effect drawn over the chart area while the bot is hunting for a setup. */
class ScanFxView(c: Context) : View(c) {
    private var top0 = 0f
    private var bot0 = 0f
    private var t = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1800; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }
    fun setRegion(a: Float, b: Float) { top0 = a; bot0 = b }
    fun start() { if (!anim.isStarted) anim.start() }
    fun stop() { anim.cancel() }
    private fun band(cv: Canvas, y: Float, half: Float, rgb: Int) {
        val c = rgb and 0x00FFFFFF
        p.shader = LinearGradient(0f, y - half, 0f, y + half, intArrayOf(c, (0x99 shl 24) or c, c), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        cv.drawRect(0f, y - half, width.toFloat(), y + half, p)
        p.shader = null
    }
    override fun onDraw(cv: Canvas) {
        if (bot0 <= top0) return
        val w = width.toFloat()
        p.style = Paint.Style.FILL
        band(cv, top0, 26 * d, 0x00E5FF); band(cv, bot0, 26 * d, 0xFF4DE1)
        p.color = Color.parseColor("#00E5FF"); cv.drawRect(0f, top0 - d, w, top0 + d, p)
        p.color = Color.parseColor("#FF4DE1"); cv.drawRect(0f, bot0 - d, w, bot0 + d, p)
        val y = top0 + (bot0 - top0) * t
        band(cv, y, 40 * d, 0x00E5FF)
        p.color = Color.WHITE; cv.drawRect(0f, y - d, w, y + d, p)
        p.textAlign = Paint.Align.CENTER; p.isFakeBoldText = true; p.color = Color.WHITE
        p.setShadowLayer(14 * d, 0f, 0f, Color.parseColor("#00E5FF"))
        val cy = (top0 + bot0) / 2
        p.textSize = 26 * d
        cv.drawText("AutoBot Pro", w / 2, cy, p)
        p.textSize = 13 * d; p.letterSpacing = 0.5f; p.alpha = (120 + 135 * t).toInt()
        cv.drawText("SCANNING", w / 2, cy + 28 * d, p)
        p.clearShadowLayer(); p.alpha = 255; p.letterSpacing = 0f
    }
}

/** Tiny bar chart of the synthetic CWRV volume of the last 3-4 candles (green = bull candle, red = bear). */
class VolBarsView(c: Context) : View(c) {
    private var vols: List<Float> = emptyList()
    private var dirs: List<Boolean> = emptyList()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    fun set(v: List<Float>, d: List<Boolean>) { vols = v; dirs = d; invalidate() }
    override fun onDraw(cv: Canvas) {
        val n = vols.size
        if (n == 0) { p.color = Color.parseColor("#33FFFFFF"); cv.drawRoundRect(0f, height - 3f, width.toFloat(), height.toFloat(), 3f, 3f, p); return }
        val mx = (vols.maxOrNull() ?: 0.01f).coerceAtLeast(0.01f)
        val gap = width * 0.08f
        val bw = (width - gap * (n - 1)) / n
        for (i in 0 until n) {
            val hgt = height * (0.18f + 0.82f * vols[i] / mx)
            val l = i * (bw + gap)
            p.color = if (dirs[i]) Color.parseColor("#3DDC84") else Color.parseColor("#FF4D6D")
            cv.drawRoundRect(l, height - hgt, l + bw, height.toFloat(), 4f, 4f, p)
        }
    }
}
