package com.example.bteq.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Apple WWDC 2025 Liquid Glass card surface matching the reference Control Center cards:
 * - Milky translucent glass body letting the vibrant cyan/cobalt backdrop shine through
 * - Crisp directional specular rim light (brightest upper-left, fading sides, secondary lower-right glint)
 * - Soft inner optical edge highlight
 */
class LiquidGlassDrawable(
    private val cornerRadiusPx: Float,
    private var active: Boolean = false
) : Drawable() {

    private var themeFraction: Float = 1f // 0f = Light, 1f = Dark

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val innerRefractionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val rimLightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    private val rect = RectF()
    private val innerRect = RectF()

    fun setThemeFraction(t: Float) {
        themeFraction = t.coerceIn(0f, 1f)
        invalidateSelf()
    }

    fun setActive(isActive: Boolean) {
        if (active != isActive) {
            active = isActive
            invalidateSelf()
        }
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return

        val strokeW = (cornerRadiusPx * 0.075f).coerceAtLeast(2.2f)
        val inset = strokeW / 2f
        rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)

        // 1. Milky translucent glass body
        val fillTop = if (active) {
            ThemePalette.lerp(0x45007AFF, 0x55FFFFFF, themeFraction)
        } else {
            ThemePalette.lerp(0x96FFFFFF.toInt(), 0x2CFFFFFF, themeFraction)
        }
        val fillMid = if (active) {
            ThemePalette.lerp(0x2A007AFF, 0x38FFFFFF, themeFraction)
        } else {
            ThemePalette.lerp(0x68FFFFFF, 0x18FFFFFF, themeFraction)
        }
        val fillBot = if (active) {
            ThemePalette.lerp(0x36007AFF, 0x44FFFFFF, themeFraction)
        } else {
            ThemePalette.lerp(0x82FFFFFF.toInt(), 0x22FFFFFF, themeFraction)
        }
        fillPaint.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.bottom,
            intArrayOf(fillTop, fillMid, fillBot),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, fillPaint)

        // 2. Inner optical edge highlight
        val innerInset = strokeW * 1.4f
        innerRect.set(
            rect.left + innerInset,
            rect.top + innerInset,
            rect.right - innerInset,
            rect.bottom - innerInset
        )
        innerRefractionPaint.color = if (active) {
            ThemePalette.lerp(0x44007AFF, 0x48FFFFFF, themeFraction)
        } else {
            ThemePalette.lerp(0x66FFFFFF, 0x22FFFFFF, themeFraction)
        }
        innerRefractionPaint.strokeWidth = strokeW * 0.7f
        val innerRadius = (cornerRadiusPx - innerInset).coerceAtLeast(0f)
        canvas.drawRoundRect(innerRect, innerRadius, innerRadius, innerRefractionPaint)

        // 3. Uneven directional rim light (brightest upper-left -> fade sides -> secondary lower-right glint)
        val rimTopLeft = if (active) {
            ThemePalette.lerp(0xD8007AFF.toInt(), 0xE6FFFFFF.toInt(), themeFraction)
        } else {
            ThemePalette.lerp(0xFFFFFFFF.toInt(), 0xA8FFFFFF.toInt(), themeFraction)
        }
        val rimSide = if (active) {
            ThemePalette.lerp(0x48007AFF, 0x55FFFFFF, themeFraction)
        } else {
            ThemePalette.lerp(0x55B8D0EC, 0x28FFFFFF, themeFraction)
        }
        val rimBottomRight = if (active) {
            ThemePalette.lerp(0x90007AFF.toInt(), 0xB8FFFFFF.toInt(), themeFraction)
        } else {
            ThemePalette.lerp(0xE8FFFFFF.toInt(), 0x70FFFFFF, themeFraction)
        }
        rimLightPaint.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(rimTopLeft, rimSide, rimSide, rimBottomRight),
            floatArrayOf(0f, 0.35f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )
        rimLightPaint.strokeWidth = strokeW
        canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, rimLightPaint)
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        rimLightPaint.alpha = alpha
        innerRefractionPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        rimLightPaint.colorFilter = colorFilter
        innerRefractionPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
