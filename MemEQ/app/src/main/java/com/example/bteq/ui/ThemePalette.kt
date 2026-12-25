package com.example.bteq.ui

import android.graphics.Color

/**
 * Apple WWDC 2025 Liquid Glass palette (cyan -> cobalt -> sapphire in Dark/Glass Mode,
 * airy ice-sky -> pearl in Light Mode) for 120fps live theme cross-fading.
 */
object ThemePalette {
    // Light mode (fraction = 0f) — airy Apple sky glass
    const val L_BG = 0xFFD9ECFF.toInt()
    const val L_CARD = 0x7AFFFFFF
    const val L_CARD_STROKE = 0xE6FFFFFF.toInt()
    const val L_CARD_ACTIVE = 0x38007AFF
    const val L_PILL_BG = 0x45FFFFFF
    const val L_ACCENT = 0xFF007AFF.toInt()
    const val L_ACCENT_FILL = 0x36007AFF
    const val L_ACCENT_ON = 0xFFFFFFFF.toInt()
    const val L_TEXT_PRIMARY = 0xFF0B1A33.toInt()
    const val L_TEXT_SECONDARY = 0xFF3E5578.toInt()
    const val L_GRID_LINE = 0x260B1A33
    const val L_GRID_CENTER = 0x550B1A33
    const val L_TRACK_BG = 0x38FFFFFF
    const val L_THUMB_NOTCH = 0xFFFFFFFF.toInt()

    // Dark Liquid Glass mode (fraction = 1f) — deep midnight pitch-black AMOLED with subtle glass glow
    const val D_BG = 0xFF000000.toInt()
    const val D_CARD = 0x1AFFFFFF
    const val D_CARD_STROKE = 0x58FFFFFF
    const val D_CARD_ACTIVE = 0x36FFFFFF
    const val D_PILL_BG = 0x20FFFFFF
    const val D_ACCENT = 0xFFFFFFFF.toInt()
    const val D_ACCENT_FILL = 0x34FFFFFF
    const val D_ACCENT_ON = 0xFF040B1A.toInt()
    const val D_TEXT_PRIMARY = 0xFFFFFFFF.toInt()
    const val D_TEXT_SECONDARY = 0xB8FFFFFF.toInt()
    const val D_GRID_LINE = 0x1AFFFFFF
    const val D_GRID_CENTER = 0x48FFFFFF
    const val D_TRACK_BG = 0x22FFFFFF
    const val D_THUMB_NOTCH = 0xFF050D21.toInt()

    @JvmStatic
    fun lerp(light: Int, dark: Int, t: Float): Int {
        val ct = t.coerceIn(0f, 1f)
        val a = (Color.alpha(light) + (Color.alpha(dark) - Color.alpha(light)) * ct).toInt()
        val r = (Color.red(light) + (Color.red(dark) - Color.red(light)) * ct).toInt()
        val g = (Color.green(light) + (Color.green(dark) - Color.green(light)) * ct).toInt()
        val b = (Color.blue(light) + (Color.blue(dark) - Color.blue(light)) * ct).toInt()
        return Color.argb(a, r, g, b)
    }
}
