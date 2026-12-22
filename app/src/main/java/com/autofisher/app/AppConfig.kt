package com.autofisher.app

import android.content.Context
import android.content.SharedPreferences

data class AppConfig(
    val btnX: Float = DEFAULT_BTN_X,
    val btnY: Float = DEFAULT_BTN_Y,
    val trackLeft: Float = DEFAULT_TRACK_LEFT,
    val trackTop: Float = DEFAULT_TRACK_TOP,
    val trackRight: Float = DEFAULT_TRACK_RIGHT,
    val trackBottom: Float = DEFAULT_TRACK_BOTTOM,
    val castHoldMs: Long = DEFAULT_CAST_HOLD_MS,
    val fishLeadSec: Float = DEFAULT_FISH_LEAD,
    val greenBrakeSec: Float = DEFAULT_GREEN_BRAKE,
    val hysteresis: Float = DEFAULT_HYSTERESIS,
    val biteDeltaLum: Float = DEFAULT_BITE_DELTA,
    val popupTapX: Float = 0.50f,
    val popupTapY: Float = 0.86f
) {
    companion object {
        private const val PREF_NAME = "autofisher_prefs"

        // Rasio default dari analisis frame landscape video_1.mp4
        const val DEFAULT_BTN_X = 0.922f
        const val DEFAULT_BTN_Y = 0.720f
        const val DEFAULT_TRACK_LEFT = 0.667f
        const val DEFAULT_TRACK_TOP = 0.270f
        const val DEFAULT_TRACK_RIGHT = 0.720f
        const val DEFAULT_TRACK_BOTTOM = 0.835f

        const val DEFAULT_CAST_HOLD_MS = 450L
        const val DEFAULT_FISH_LEAD = 0.09f
        const val DEFAULT_GREEN_BRAKE = 0.19f
        const val DEFAULT_HYSTERESIS = 0.008f
        const val DEFAULT_BITE_DELTA = 24f

        private fun prefs(ctx: Context): SharedPreferences =
            ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

        fun load(ctx: Context): AppConfig {
            val p = prefs(ctx)
            return AppConfig(
                btnX = p.getFloat("btnX", DEFAULT_BTN_X).coerceIn(0.05f, 0.98f),
                btnY = p.getFloat("btnY", DEFAULT_BTN_Y).coerceIn(0.05f, 0.98f),
                trackLeft = p.getFloat("trackLeft", DEFAULT_TRACK_LEFT).coerceIn(0.02f, 0.95f),
                trackTop = p.getFloat("trackTop", DEFAULT_TRACK_TOP).coerceIn(0.02f, 0.90f),
                trackRight = p.getFloat("trackRight", DEFAULT_TRACK_RIGHT).coerceIn(0.05f, 0.98f),
                trackBottom = p.getFloat("trackBottom", DEFAULT_TRACK_BOTTOM).coerceIn(0.10f, 0.98f),
                castHoldMs = p.getLong("castHoldMs", DEFAULT_CAST_HOLD_MS).coerceIn(100L, 1200L),
                fishLeadSec = p.getFloat("fishLeadSec", DEFAULT_FISH_LEAD).coerceIn(0f, 0.30f),
                greenBrakeSec = p.getFloat("greenBrakeSec", DEFAULT_GREEN_BRAKE).coerceIn(0.02f, 0.40f),
                hysteresis = p.getFloat("hysteresis", DEFAULT_HYSTERESIS).coerceIn(0.002f, 0.04f),
                biteDeltaLum = p.getFloat("biteDeltaLum", DEFAULT_BITE_DELTA).coerceIn(8f, 60f)
            )
        }

        fun save(ctx: Context, cfg: AppConfig) {
            prefs(ctx).edit()
                .putFloat("btnX", cfg.btnX)
                .putFloat("btnY", cfg.btnY)
                .putFloat("trackLeft", cfg.trackLeft)
                .putFloat("trackTop", cfg.trackTop)
                .putFloat("trackRight", cfg.trackRight)
                .putFloat("trackBottom", cfg.trackBottom)
                .putLong("castHoldMs", cfg.castHoldMs)
                .putFloat("fishLeadSec", cfg.fishLeadSec)
                .putFloat("greenBrakeSec", cfg.greenBrakeSec)
                .putFloat("hysteresis", cfg.hysteresis)
                .putFloat("biteDeltaLum", cfg.biteDeltaLum)
                .apply()
        }

        fun resetCoordinates(ctx: Context): AppConfig {
            val cur = load(ctx).copy(
                btnX = DEFAULT_BTN_X,
                btnY = DEFAULT_BTN_Y,
                trackLeft = DEFAULT_TRACK_LEFT,
                trackTop = DEFAULT_TRACK_TOP,
                trackRight = DEFAULT_TRACK_RIGHT,
                trackBottom = DEFAULT_TRACK_BOTTOM
            )
            save(ctx, cur)
            return cur
        }
    }
}
