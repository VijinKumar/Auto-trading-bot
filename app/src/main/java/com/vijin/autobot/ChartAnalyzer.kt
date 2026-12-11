package com.vijin.autobot

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class Candle(val bull: Boolean, val top: Int, val bottom: Int, val x: Int = 0)
data class Signal(val call: Boolean, val score: Int, val closeY: Int, val pitch: Double = 0.0)

/** Reads candle colours from a screenshot of the chart area. The score is a heuristic, NOT a win probability. */
object ChartAnalyzer {
    private fun bull(p: Int): Boolean {
        val r = Color.red(p); val g = Color.green(p); val b = Color.blue(p)
        return (g >= 105 && g > r * 1.35 && g > b * 1.15) || (g >= 170 && b >= 170 && r <= 150 && abs(g - b) <= 40)
    }
    private fun bear(p: Int) = Color.red(p) >= 145 && Color.red(p) > Color.green(p)*1.45 && Color.red(p) > Color.blue(p)*1.35

    fun analyze(bmp: Bitmap): Signal? {
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val bu = IntArray(w); val be = IntArray(w)
        for (y in 0 until h) { val o = y * w; for (x in 0 until w) { val p = px[o + x]; if (bull(p)) bu[x]++ else if (bear(p)) be[x]++ } }
        val candles = ArrayList<Candle>()
        val maxW = max(60, w / 8)
        var x = 0
        while (x < w) {
            val t = when { bu[x] >= 6 && bu[x] >= be[x] -> 1; be[x] >= 6 -> -1; else -> 0 }
            if (t == 0) { x++; continue }
            var e = x
            while (e + 1 < w) {
                val n = if (t == 1) bu[e + 1] >= 6 && bu[e + 1] >= be[e + 1] else be[e + 1] >= 6 && be[e + 1] > bu[e + 1]
                if (n) e++ else break
            }
            val cw = e - x + 1
            if (cw in 5..maxW) {
                var top = -1; var bot = -1
                for (y in 0 until h) {
                    var c = 0; val o = y * w
                    for (xx in x..e) { val p = px[o + xx]; if (if (t == 1) bull(p) else bear(p)) c++ }
                    if (c >= cw * 0.6) { if (top < 0) top = y; bot = y }
                }
                if (top >= 0) candles.add(Candle(t == 1, top, bot, (x + e) / 2))
            }
            x = e + 1
        }
        if (candles.size < 3) return null
        val l = candles.takeLast(5)
        val last = l.last()
        var streak = 0
        for (c in l.asReversed()) { if (c.bull == last.bull) streak++ else break }
        streak = min(streak, 4)
        val avg = l.map { max(1, it.bottom - it.top) }.average()
        val m = l.takeLast(4).sumOf { (if (it.bull) 1.0 else -1.0) * max(1, it.bottom - it.top) } / avg
        val agree = (m > 0) == last.bull
        val score = (50 + streak * 8 + (if (agree) min(15.0, abs(m) * 5) else -10.0)).toInt().coerceIn(40, 99)
        val gaps = candles.map { it.x }.zipWithNext { a, b -> (b - a).toDouble() }.sorted()
        val pitch = if (gaps.size >= 3) gaps[gaps.size / 2] else 0.0
        return Signal(last.bull, score, if (last.bull) last.top else last.bottom, pitch)
    }
}
