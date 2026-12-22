package com.autofisher.app

import kotlin.math.abs

class MinigameController {
    private var hasHistory = false
    private var lastUpdateMs = 0L

    private var lastGreenCenter = 0.5f
    private var greenVel = 0f

    private var lastFishY = 0.5f
    private var fishVel = 0f
    private var missedFishFrames = 0

    var isHolding = false
        private set

    fun reset() {
        hasHistory = false
        lastUpdateMs = 0L
        lastGreenCenter = 0.5f
        greenVel = 0f
        lastFishY = 0.5f
        fishVel = 0f
        missedFishFrames = 0
        isHolding = false
    }

    fun update(det: MinigameDetection, nowMs: Long, cfg: AppConfig): Boolean {
        val greenCenter = (det.greenTopNorm + det.greenBottomNorm) * 0.5f
        val greenHeight = (det.greenBottomNorm - det.greenTopNorm).coerceIn(0.08f, 0.70f)

        if (!hasHistory) {
            hasHistory = true
            lastUpdateMs = nowMs
            lastGreenCenter = greenCenter
            lastFishY = if (det.fishDetected) det.fishYNorm else greenCenter
            greenVel = 0f
            fishVel = 0f
            missedFishFrames = 0
            isHolding = lastFishY < greenCenter
            return isHolding
        }

        val dt = ((nowMs - lastUpdateMs) / 1000f).coerceIn(0.012f, 0.20f)
        lastUpdateMs = nowMs

        // Estimasi kecepatan kotak hijau (sumbu Y ke bawah: negatif = naik, positif = turun)
        val rawGreenVel = ((greenCenter - lastGreenCenter) / dt).coerceIn(-2.2f, 2.2f)
        greenVel = greenVel * 0.60f + rawGreenVel * 0.40f
        lastGreenCenter = greenCenter

        // Estimasi posisi & kecepatan ikan (pertahankan prediksi saat frame flash hijau singkat)
        if (det.fishDetected) {
            val rawFishVel = ((det.fishYNorm - lastFishY) / dt).coerceIn(-1.4f, 1.4f)
            fishVel = fishVel * 0.65f + rawFishVel * 0.35f
            lastFishY = det.fishYNorm
            missedFishFrames = 0
        } else {
            missedFishFrames++
            if (missedFishFrames <= 10) {
                lastFishY = (lastFishY + fishVel * dt * 0.5f).coerceIn(0f, 1f)
                fishVel *= 0.85f
            } else {
                fishVel = 0f
            }
        }

        val predictedFishY = (lastFishY + fishVel * cfg.fishLeadSec).coerceIn(0f, 1f)
        val predictedGreenY = (greenCenter + greenVel * cfg.greenBrakeSec).coerceIn(0f, 1f)

        // Pengaman batas atas & bawah kolom agar tidak memantul
        val topClamp = greenHeight * 0.42f
        val bottomClamp = 1f - greenHeight * 0.42f
        if (predictedFishY <= topClamp) {
            isHolding = true
            return true
        }
        if (predictedFishY >= bottomClamp) {
            isHolding = false
            return false
        }

        // Kontroler PD + hysteresis: positif berarti kotak hijau di bawah ikan -> TAHAN (naik)
        val error = predictedGreenY - predictedFishY
        if (error > cfg.hysteresis) {
            isHolding = true
        } else if (error < -cfg.hysteresis) {
            isHolding = false
        } else if (abs(greenVel) < 0.05f && abs(greenCenter - lastFishY) > cfg.hysteresis * 0.5f) {
            isHolding = lastFishY < greenCenter
        }

        return isHolding
    }

    fun getLastFishY(): Float = lastFishY
}
