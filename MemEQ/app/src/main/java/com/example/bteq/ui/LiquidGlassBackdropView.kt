package com.example.bteq.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.sin

/**
 * Rich diagonal Apple Liquid Glass backdrop:
 * - Dark/Glass Mode: vibrant top-left ocean cyan (#00B4F0) -> cobalt (#1648CA) -> deep sapphire (#091E72)
 * - Light Mode: airy ice sky (#EDF7FF) -> soft azure (#CBE5FF) -> pearl blue (#DCEEFF)
 */
class LiquidGlassBackdropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var themeFraction: Float = 1f
    private var phase: Float = 0f
    private var driftAnimator: ValueAnimator? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun applyThemeFraction(t: Float) {
        themeFraction = t.coerceIn(0f, 1f)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startDrift()
    }

    override fun onDetachedFromWindow() {
        driftAnimator?.cancel()
        driftAnimator = null
        super.onDetachedFromWindow()
    }

    private fun startDrift() {
        driftAnimator?.cancel()
        driftAnimator = ValueAnimator.ofFloat(0f, (Math.PI * 2.0).toFloat()).apply {
            duration = 20000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cTopLeft = ThemePalette.lerp(0xFFEDF7FF.toInt(), 0xFF04132E.toInt(), themeFraction)
        val cMid = ThemePalette.lerp(0xFFCBE5FF.toInt(), 0xFF020817.toInt(), themeFraction)
        val cBotRight = ThemePalette.lerp(0xFFDCEEFF.toInt(), 0xFF000000.toInt(), themeFraction)

        bgPaint.shader = LinearGradient(
            0f, 0f, w * 0.9f, h,
            intArrayOf(cTopLeft, cMid, cBotRight),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Subtle refractive cyan/sapphire bloom so Dark Mode stays deeply dark while glass rims glow
        val orb1X = w * (0.14f + 0.06f * cos(phase.toDouble()).toFloat())
        val orb1Y = h * (0.12f + 0.04f * sin(phase.toDouble()).toFloat())
        drawOrb(
            canvas, orb1X, orb1Y, w * 0.78f,
            ThemePalette.lerp(0x66FFFFFF, 0x3800A6FF, themeFraction)
        )

        // Deep midnight cobalt glow
        val orb2X = w * (0.86f + 0.05f * sin((phase * 0.9f).toDouble()).toFloat())
        val orb2Y = h * (0.55f + 0.05f * cos((phase * 0.8f).toDouble()).toFloat())
        drawOrb(
            canvas, orb2X, orb2Y, w * 0.70f,
            ThemePalette.lerp(0x4566B3FF, 0x2C1D4ED8, themeFraction)
        )
    }

    private fun drawOrb(canvas: Canvas, cx: Float, cy: Float, radius: Float, centerColor: Int) {
        val edgeColor = centerColor and 0x00FFFFFF
        orbPaint.shader = RadialGradient(
            cx, cy, radius,
            centerColor, edgeColor,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, orbPaint)
    }
}
