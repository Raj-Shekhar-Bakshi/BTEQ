package com.example.bteq.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import com.example.bteq.R
import kotlin.math.max
import kotlin.math.min

/**
 * Draws a smooth frequency response curve with gridlines, dashed 0 dB center line,
 * translucent gradient fill, node dots, and bottom frequency labels.
 */
class FrequencyResponseView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var gainsDb: FloatArray = FloatArray(6) { 0f }
    private var labels: Array<String> = arrayOf("60 Hz", "170", "500", "1.5k", "4k", "10k")
    private var eqEnabled: Boolean = true

    private var accentColor = ContextCompat.getColor(context, R.color.eq_accent)
    private var accentFillColor = ContextCompat.getColor(context, R.color.eq_accent_fill)
    private var gridColor = ContextCompat.getColor(context, R.color.eq_grid_line)
    private var centerGridColor = ContextCompat.getColor(context, R.color.eq_grid_center)
    private var labelColor = ContextCompat.getColor(context, R.color.eq_text_secondary)

    fun applyThemeFraction(t: Float) {
        accentColor = ThemePalette.lerp(ThemePalette.L_ACCENT, ThemePalette.D_ACCENT, t)
        accentFillColor = ThemePalette.lerp(ThemePalette.L_ACCENT_FILL, ThemePalette.D_ACCENT_FILL, t)
        gridColor = ThemePalette.lerp(ThemePalette.L_GRID_LINE, ThemePalette.D_GRID_LINE, t)
        centerGridColor = ThemePalette.lerp(ThemePalette.L_GRID_CENTER, ThemePalette.D_GRID_CENTER, t)
        labelColor = ThemePalette.lerp(ThemePalette.L_TEXT_SECONDARY, ThemePalette.D_TEXT_SECONDARY, t)

        gridPaint.color = gridColor
        centerPaint.color = centerGridColor
        curvePaint.color = accentColor
        dotPaint.color = accentColor
        textPaint.color = labelColor
        yTextPaint.color = labelColor
        invalidate()
    }

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = gridColor
        strokeWidth = dp(1f)
        style = Paint.Style.STROKE
    }

    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = centerGridColor
        strokeWidth = dp(1f)
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(dp(4f), dp(4f)), 0f)
    }

    private val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        strokeWidth = dp(2.4f)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.FILL
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = labelColor
        textSize = sp(10.5f)
        textAlign = Paint.Align.CENTER
    }

    private val yTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = labelColor
        textSize = sp(10.5f)
        textAlign = Paint.Align.RIGHT
    }

    private val curvePath = Path()
    private val fillPath = Path()
    private var curveAnimator: ValueAnimator? = null

    fun setCurveData(newGainsDb: FloatArray, newLabels: Array<String>, enabled: Boolean) {
        curveAnimator?.cancel()
        gainsDb = newGainsDb.copyOf()
        labels = newLabels.copyOf()
        eqEnabled = enabled
        invalidate()
    }

    fun animateToCurveData(newGainsDb: FloatArray, newLabels: Array<String>, enabled: Boolean, durationMs: Long = 260L) {
        if (gainsDb.size != newGainsDb.size || labels.size != newLabels.size) {
            setCurveData(newGainsDb, newLabels, enabled)
            return
        }
        curveAnimator?.cancel()
        val start = gainsDb.copyOf()
        val end = newGainsDb.copyOf()
        labels = newLabels.copyOf()
        eqEnabled = enabled
        curveAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener {
                val frac = it.animatedValue as Float
                val interp = FloatArray(end.size) { i -> start[i] + (end[i] - start[i]) * frac }
                gainsDb = interp
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        curveAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val count = min(gainsDb.size, labels.size)
        if (count < 2) return

        val leftPad = dp(30f)
        val rightPad = dp(10f)
        val topPad = dp(12f)
        val bottomPad = dp(26f)

        val chartLeft = leftPad
        val chartRight = width - rightPad
        val chartTop = topPad
        val chartBottom = height - bottomPad
        val chartW = max(1f, chartRight - chartLeft)
        val chartH = max(1f, chartBottom - chartTop)
        val midY = chartTop + chartH / 2f

        // Outer border + horizontal grid lines (+12, +6, 0, -6, -12)
        canvas.drawRect(chartLeft, chartTop, chartRight, chartBottom, gridPaint)
        canvas.drawLine(chartLeft, chartTop + chartH * 0.25f, chartRight, chartTop + chartH * 0.25f, gridPaint)
        canvas.drawLine(chartLeft, chartTop + chartH * 0.75f, chartRight, chartTop + chartH * 0.75f, gridPaint)
        canvas.drawLine(chartLeft, midY, chartRight, midY, centerPaint)

        // Y-axis labels
        val yOffset = (yTextPaint.descent() + yTextPaint.ascent()) / 2f
        canvas.drawText("+12", leftPad - dp(6f), chartTop - yOffset + dp(2f), yTextPaint)
        canvas.drawText("0", leftPad - dp(6f), midY - yOffset, yTextPaint)
        canvas.drawText("-12", leftPad - dp(6f), chartBottom - yOffset - dp(2f), yTextPaint)

        // Compute node positions
        val xs = FloatArray(count)
        val ys = FloatArray(count)
        val innerPad = dp(4f)
        val usableW = max(1f, chartW - innerPad * 2f)
        for (i in 0 until count) {
            val frac = i.toFloat() / (count - 1).toFloat()
            xs[i] = chartLeft + innerPad + usableW * frac
            val db = if (eqEnabled) gainsDb[i].coerceIn(-12f, 12f) else 0f
            val norm = (12f - db) / 24f // 0 = +12dB top, 1 = -12dB bottom
            ys[i] = chartTop + norm * chartH
        }

        // Vertical grid lines (skip ends since outer box already draws them)
        for (i in 1 until count - 1) {
            canvas.drawLine(xs[i], chartTop, xs[i], chartBottom, gridPaint)
        }

        // Bottom frequency labels (thin out for 10 bands so they stay legible)
        for (i in 0 until count) {
            val showLabel = count <= 6 || i == 0 || i == count - 1 || i % 2 == 0
            if (showLabel) {
                canvas.drawText(labels[i], xs[i], chartBottom + dp(17f), textPaint)
            }
        }

        // Build smooth cubic curve using monotone-style mid-control points
        curvePath.reset()
        fillPath.reset()
        curvePath.moveTo(xs[0], ys[0])
        fillPath.moveTo(xs[0], chartBottom)
        fillPath.lineTo(xs[0], ys[0])

        for (i in 0 until count - 1) {
            val ctrlX = (xs[i] + xs[i + 1]) / 2f
            curvePath.cubicTo(ctrlX, ys[i], ctrlX, ys[i + 1], xs[i + 1], ys[i + 1])
            fillPath.cubicTo(ctrlX, ys[i], ctrlX, ys[i + 1], xs[i + 1], ys[i + 1])
        }

        fillPath.lineTo(xs[count - 1], chartBottom)
        fillPath.close()

        val topFill = if (eqEnabled) accentFillColor else (accentFillColor and 0x00FFFFFF) or 0x16000000
        fillPaint.shader = LinearGradient(
            0f, chartTop, 0f, chartBottom,
            topFill,
            0x00000000,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(fillPath, fillPaint)

        curvePaint.alpha = if (eqEnabled) 255 else 110
        dotPaint.alpha = if (eqEnabled) 255 else 110
        canvas.drawPath(curvePath, curvePaint)

        val dotRadius = if (count <= 6) dp(3.8f) else dp(2.8f)
        for (i in 0 until count) {
            canvas.drawCircle(xs[i], ys[i], dotRadius, dotPaint)
        }
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density
    private fun sp(v: Float): Float = v * resources.displayMetrics.scaledDensity
}
