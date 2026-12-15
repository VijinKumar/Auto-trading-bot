package com.vijin.autobot

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One chart candle in screen pixels (smaller y = higher price). Wicks are the thin lines above/below the body. */
data class Candle(val bull: Boolean, val top: Int, val bottom: Int, val x: Int = 0, val wickTop: Int = top, val wickBottom: Int = bottom)

data class Cwrv(val call: Boolean, val score: Int, val setup: String, val vols: List<Float>, val dirs: List<Boolean>)

/**
 * CWRV = Candlestick Wick Reading with Volume, using NO real volume.
 * Synthetic volume per candle = range x (0.6 + 0.4 x body share): big, decisive candles = high "volume".
 * Volumes are normalised against the average of the 3-4 candles being read (1.0 = average).
 */
object CwrvEngine {
    fun evaluate(cs: List<Candle>): Cwrv {
        val n = cs.size
        val r = cs.map { max(1, it.wickBottom - it.wickTop).toDouble() }
        val b = cs.map { max(0, it.bottom - it.top).toDouble() }
        val br = cs.indices.map { min(1.0, b[it] / r[it]) }
        val uw = cs.indices.map { max(0, cs[it].top - cs[it].wickTop) / r[it] }
        val lw = cs.indices.map { max(0, cs[it].wickBottom - cs[it].bottom) / r[it] }
        val vRaw = cs.indices.map { r[it] * (0.6 + 0.4 * br[it]) }
        val mean = vRaw.average()
        val v = vRaw.map { it / mean }
        val dir = cs.map { if (it.bull) 1.0 else -1.0 }
        val w = doubleArrayOf(0.5, 0.7, 0.85, 1.0).takeLast(n)
        var pSum = 0.0; var wSum = 0.0
        for (i in 0 until n) {
            val p = dir[i] * br[i] * v[i] + (lw[i] - uw[i]) * v[i] * 0.8
            pSum += w[i] * p; wSum += w[i]
        }
        val bias = pSum / wSum
        val L = n - 1
        var setup = ""; var sDir = 0; var bonus = 0
        if (lw[L] >= 0.5 && lw[L] > uw[L] && v[L] >= 1.1) { setup = "WICK REJECTION"; sDir = 1; bonus = 12 }
        else if (uw[L] >= 0.5 && uw[L] > lw[L] && v[L] >= 1.1) { setup = "WICK REJECTION"; sDir = -1; bonus = 12 }
        if (setup.isEmpty() && n >= 3) {
            val pd = dir[L - 1]
            val same = (L - 1 downTo max(0, L - 2)).all { dir[it] == pd }
            if (same && v[L] >= 1.5 && (br[L] < 0.35 || (pd > 0 && uw[L] >= 0.4) || (pd < 0 && lw[L] >= 0.4))) { setup = "CLIMAX REVERSAL"; sDir = -pd.toInt(); bonus = 12 }
        }
        if (setup.isEmpty() && n >= 3) {
            val d = dir[L]
            if ((L downTo L - 2).all { dir[it] == d && br[it] >= 0.5 } && v[L] >= v[L - 1] && v[L - 1] >= v[L - 2] * 0.9) { setup = "VOLUME PUSH"; sDir = d.toInt(); bonus = 10 }
        }
        if (setup.isEmpty() && n >= 3) {
            val d = dir[L - 1]
            if (dir[L - 2] == d && br[L - 1] >= 0.55 && br[L - 2] >= 0.55 && dir[L] == -d && v[L] <= 0.7 && br[L] <= 0.6) { setup = "DRY PULLBACK"; sDir = d.toInt(); bonus = 10 }
        }
        val callDir = if (sDir != 0) sDir else if (bias >= 0) 1 else -1
        val sc = when (setup) {
            "VOLUME PUSH" -> 58.0 + 20.0 * min(1.0, abs(bias)) + 8.0 * min(1.0, max(0.0, v[L] - 1.0))
            "WICK REJECTION" -> {
                val wf = if (sDir > 0) lw[L] else uw[L]
                56.0 + 20.0 * min(1.0, (wf - 0.5) / 0.4) + 10.0 * min(1.0, (v[L] - 1.1) / 0.8) + (if (n >= 2 && dir[L - 1].toInt() == -sDir) 4.0 else 0.0)
            }
            "CLIMAX REVERSAL" -> 54.0 + 16.0 * min(1.0, (v[L] - 1.5) / 0.8) + (if (br[L] < 0.35) 8.0 else 4.0)
            "DRY PULLBACK" -> 56.0 + 14.0 * min(1.0, (0.7 - v[L]) / 0.4) + 8.0 * min(1.0, max(0.0, (br[L - 1] + br[L - 2] - 1.1) / 0.6))
            else -> 48.0 + 18.0 * min(1.0, abs(bias))
        }
        return Cwrv(callDir > 0, sc.toInt().coerceIn(40, 96), setup, v.map { it.toFloat() }, cs.map { it.bull })
    }
}
