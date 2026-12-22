package com.autofisher.app

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class ButtonFeatures(
    val avgLum: Float,
    val whiteRatio: Float,
    val centerWhiteRatio: Float,
    val blueRatio: Float
)

data class MinigameDetection(
    val visible: Boolean,
    val greenTopNorm: Float = 0f,
    val greenBottomNorm: Float = 0f,
    val fishDetected: Boolean = false,
    val fishYNorm: Float = 0.5f,
    val confidence: Float = 0f
)

class GameDetector {
    private var trackPixels = IntArray(0)
    private var rowGreen = BooleanArray(0)
    private var rowScore = FloatArray(0)

    private fun lum(c: Int): Float =
        0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)

    private fun isGreenFill(c: Int): Boolean {
        val r = Color.red(c)
        val g = Color.green(c)
        val b = Color.blue(c)
        return g > 72 && (g - r) > 18 && (g - b) > 10
    }

    private fun isBrightCream(c: Int): Boolean {
        val r = Color.red(c)
        val g = Color.green(c)
        val b = Color.blue(c)
        return r > 185 && g > 175 && b > 140 && abs(r - g) < 35
    }

    private fun isWhiteGlow(c: Int): Boolean {
        val r = Color.red(c)
        val g = Color.green(c)
        val b = Color.blue(c)
        return r > 205 && g > 220 && b > 230
    }

    fun analyzeMinigame(
        bmp: Bitmap,
        w: Int,
        h: Int,
        cfg: AppConfig
    ): MinigameDetection {
        val left = (cfg.trackLeft * w).toInt().coerceIn(2, w - 10)
        val right = (cfg.trackRight * w).toInt().coerceIn(left + 8, w - 3)
        val top = (cfg.trackTop * h).toInt().coerceIn(2, h - 20)
        val bottom = (cfg.trackBottom * h).toInt().coerceIn(top + 20, h - 3)

        val tw = right - left
        val th = bottom - top
        if (tw < 10 || th < 30) return MinigameDetection(false)

        // Validasi bingkai krem di kiri/kanan kolom air agar tidak false positive di rumput hijau
        val frameOffset = max(3, (tw * 0.16f).toInt())
        val leftProbeX = (left - frameOffset).coerceIn(0, w - 1)
        val rightProbeX = (right + frameOffset).coerceIn(0, w - 1)
        var creamHits = 0
        val probeYs = floatArrayOf(0.15f, 0.50f, 0.85f)
        for (ry in probeYs) {
            val py = (top + (th * ry).toInt()).coerceIn(0, h - 1)
            if (isBrightCream(bmp.getPixel(leftProbeX, py))) creamHits++
            if (isBrightCream(bmp.getPixel(rightProbeX, py))) creamHits++
        }
        if (creamHits < 3) return MinigameDetection(false)

        val needed = tw * th
        if (trackPixels.size < needed) trackPixels = IntArray(needed)
        if (rowGreen.size < th) rowGreen = BooleanArray(th)
        if (rowScore.size < th) rowScore = FloatArray(th)

        bmp.getPixels(trackPixels, 0, tw, left, top, tw, th)

        // 1. Deteksi kotak hijau lewat strip pinggir kiri & kanan (aman dari siluet ikan di tengah)
        val sideXs = intArrayOf(
            (tw * 0.08f).toInt().coerceIn(0, tw - 1),
            (tw * 0.12f).toInt().coerceIn(0, tw - 1),
            (tw * 0.16f).toInt().coerceIn(0, tw - 1),
            (tw * 0.84f).toInt().coerceIn(0, tw - 1),
            (tw * 0.88f).toInt().coerceIn(0, tw - 1),
            (tw * 0.92f).toInt().coerceIn(0, tw - 1)
        )

        var tealLumSum = 0f
        var tealLumCount = 0
        var darkTealCount = 0
        var nonGreenRows = 0

        for (y in 0 until th) {
            val rowOff = y * tw
            var gCount = 0
            for (sx in sideXs) {
                if (isGreenFill(trackPixels[rowOff + sx])) gCount++
            }
            val isG = gCount >= 3
            rowGreen[y] = isG

            if (!isG) {
                nonGreenRows++
                val cL = trackPixels[rowOff + sideXs[0]]
                val cR = trackPixels[rowOff + sideXs[5]]
                val lAvg = (lum(cL) + lum(cR)) * 0.5f
                if (lAvg > 25f && lAvg < 120f) {
                    tealLumSum += lAvg
                    tealLumCount++
                }
                if (Color.blue(cL) >= Color.red(cL) + 6 && lum(cL) < 125f) darkTealCount++
            }
        }

        // Cari rentang vertikal hijau terpanjang (toleransi celah 2 piksel)
        var bestLen = 0
        var bestStart = -1
        var bestEnd = -1
        var curStart = -1
        var gap = 0
        for (y in 0 until th) {
            if (rowGreen[y]) {
                if (curStart == -1) curStart = y
                gap = 0
                val len = y - curStart + 1
                if (len > bestLen) {
                    bestLen = len
                    bestStart = curStart
                    bestEnd = y
                }
            } else if (curStart != -1) {
                gap++
                if (gap > 2) curStart = -1
            }
        }

        val minBarH = (th * 0.06f).toInt()
        val maxBarH = (th * 0.72f).toInt()
        if (bestStart == -1 || bestLen < minBarH || bestLen > maxBarH) {
            return MinigameDetection(false)
        }
        if (nonGreenRows > 15 && darkTealCount < nonGreenRows * 0.30f) {
            return MinigameDetection(false)
        }

        val bgTealLum = if (tealLumCount > 0) tealLumSum / tealLumCount else 52f

        // 2. Deteksi siluet ikan hitam di strip tengah (0.22..0.78 lebar kolom)
        val innerStart = (tw * 0.22f).toInt().coerceIn(0, tw - 2)
        val innerEnd = (tw * 0.78f).toInt().coerceIn(innerStart + 1, tw - 1)
        val innerStep = max(1, (innerEnd - innerStart) / 14)

        val outerProbeXs = intArrayOf(
            (tw * 0.05f).toInt().coerceIn(0, tw - 1),
            (tw * 0.10f).toInt().coerceIn(0, tw - 1),
            (tw * 0.90f).toInt().coerceIn(0, tw - 1),
            (tw * 0.95f).toInt().coerceIn(0, tw - 1)
        )

        var innerSampleCount = 0
        run {
            var sx = innerStart
            while (sx <= innerEnd) {
                innerSampleCount++
                sx += innerStep
            }
        }

        val darkWaterThresh = min(38f, (bgTealLum - 12f).coerceAtLeast(26f))
        val edgeGuard = max(4, (th * 0.012f).toInt())

        for (y in 0 until th) {
            rowScore[y] = 0f
            // Hindari tepi atas/bawah track & outline hitam tipis di tepi kotak hijau
            if (y < 4 || y >= th - 4) continue
            if (abs(y - bestStart) <= edgeGuard || abs(y - bestEnd) <= edgeGuard) continue

            val rowOff = y * tw

            // Tolak garis horizontal penuh (bukan siluet ikan)
            var darkOuter = 0
            for (ox in outerProbeXs) {
                if (lum(trackPixels[rowOff + ox]) < 36f) darkOuter++
            }
            if (darkOuter >= 3) continue

            val insideGreen = y in (bestStart + edgeGuard)..(bestEnd - edgeGuard)
            var score = 0f
            var sx = innerStart
            while (sx <= innerEnd) {
                val c = trackPixels[rowOff + sx]
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                val l = lum(c)
                if (insideGreen) {
                    if (r < 44 && g < 48 && b < 48) {
                        score += if (l < 32f) 1.2f else 0.9f
                    } else if ((g - r) < 12 && l < 46f) {
                        score += 0.7f
                    }
                } else {
                    if (max(r, max(g, b)) < 48 && l < darkWaterThresh) {
                        score += if (l < 28f) 1.2f else 0.9f
                    }
                }
                sx += innerStep
            }
            rowScore[y] = score
        }

        // Sliding window untuk menemukan gugusan vertikal paling padat (ikan)
        val winH = max(10, (th * 0.048f).toInt())
        var bestWinSum = 0f
        var bestWinStart = 0
        var rollingSum = 0f
        for (y in 0 until th) {
            rollingSum += rowScore[y]
            if (y >= winH) rollingSum -= rowScore[y - winH]
            if (y >= winH - 1 && rollingSum > bestWinSum) {
                bestWinSum = rollingSum
                bestWinStart = y - winH + 1
            }
        }

        val minRequired = innerSampleCount * winH * 0.13f
        val detected = bestWinSum >= minRequired

        var fishYNorm = 0.5f
        if (detected) {
            var weightedY = 0f
            var totalW = 0f
            for (y in bestWinStart until min(th, bestWinStart + winH)) {
                val sc = rowScore[y]
                if (sc > 0f) {
                    weightedY += y * sc
                    totalW += sc
                }
            }
            val centerY = if (totalW > 0f) weightedY / totalW else (bestWinStart + winH * 0.5f)
            fishYNorm = (centerY / th.toFloat()).coerceIn(0f, 1f)
        }

        return MinigameDetection(
            visible = true,
            greenTopNorm = (bestStart.toFloat() / th).coerceIn(0f, 1f),
            greenBottomNorm = (bestEnd.toFloat() / th).coerceIn(0f, 1f),
            fishDetected = detected,
            fishYNorm = fishYNorm,
            confidence = if (minRequired > 0f) (bestWinSum / minRequired).coerceAtMost(3f) else 0f
        )
    }

    fun analyzeButton(bmp: Bitmap, w: Int, h: Int, cfg: AppConfig): ButtonFeatures {
        val bx = (cfg.btnX * w).toInt()
        val by = (cfg.btnY * h).toInt()
        val radius = (min(w, h) * 0.082f).toInt().coerceAtLeast(24)

        val x0 = (bx - radius).coerceIn(0, w - 1)
        val x1 = (bx + radius).coerceIn(0, w - 1)
        val y0 = (by - radius).coerceIn(0, h - 1)
        val y1 = (by + radius).coerceIn(0, h - 1)
        val step = max(2, radius / 12)

        var total = 0
        var lumSum = 0f
        var whiteCount = 0
        var blueCount = 0

        var y = y0
        while (y <= y1) {
            var x = x0
            while (x <= x1) {
                val c = bmp.getPixel(x, y)
                lumSum += lum(c)
                if (isWhiteGlow(c)) whiteCount++
                val r = Color.red(c)
                val b = Color.blue(c)
                if (b > 120 && b - r > 35) blueCount++
                total++
                x += step
            }
            y += step
        }

        // Strip vertikal tengah atas tombol untuk menangkap ikon "!" putih pada tombol "Tarik!"
        val cx0 = (bx - (radius * 0.18f).toInt()).coerceIn(0, w - 1)
        val cx1 = (bx + (radius * 0.18f).toInt()).coerceIn(0, w - 1)
        val cy0 = (by - (radius * 0.56f).toInt()).coerceIn(0, h - 1)
        val cy1 = (by - (radius * 0.06f).toInt()).coerceIn(0, h - 1)
        var cTotal = 0
        var cWhite = 0
        var cy = cy0
        while (cy <= cy1) {
            var cx = cx0
            while (cx <= cx1) {
                if (isWhiteGlow(bmp.getPixel(cx, cy))) cWhite++
                cTotal++
                cx += max(1, step / 2)
            }
            cy += max(1, step / 2)
        }

        val safeTotal = max(1, total).toFloat()
        return ButtonFeatures(
            avgLum = lumSum / safeTotal,
            whiteRatio = whiteCount / safeTotal,
            centerWhiteRatio = cWhite / max(1, cTotal).toFloat(),
            blueRatio = blueCount / safeTotal
        )
    }

    fun isCatchPopupVisible(bmp: Bitmap, w: Int, h: Int): Boolean {
        // 8 titik di margin putih bersih kartu hasil tangkapan (menghindari gambar ikan & teks tengah)
        val pts = arrayOf(
            0.35f to 0.30f, 0.65f to 0.30f,
            0.35f to 0.45f, 0.65f to 0.45f,
            0.35f to 0.58f, 0.65f to 0.58f,
            0.42f to 0.65f, 0.58f to 0.65f
        )
        var hits = 0
        var lumSum = 0f
        for ((px, py) in pts) {
            val c = bmp.getPixel(
                (px * w).toInt().coerceIn(0, w - 1),
                (py * h).toInt().coerceIn(0, h - 1)
            )
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            val l = lum(c)
            if (r > 192 && g > 202 && b > 208 && (mx - mn) < 48) {
                hits++
                lumSum += l
            }
        }
        return hits >= 6 && (lumSum / hits) > 202f
    }

    fun isIdleButton(btn: ButtonFeatures): Boolean =
        btn.blueRatio > 0.25f && btn.whiteRatio < 0.14f && btn.centerWhiteRatio < 0.30f
}
