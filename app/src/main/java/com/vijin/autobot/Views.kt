package com.vijin.autobot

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
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(cv: Canvas) {
        val r = height / 2f
        p.color = Color.parseColor("#33FFFFFF")
        cv.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, p)
        p.color = color
        cv.drawRoundRect(0f, 0f, width * progress, height.toFloat(), r, r, p)
    }
}
