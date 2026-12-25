package com.example.bteq.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.interpolator.view.animation.FastOutSlowInInterpolator

/**
 * Apple Liquid Glass EQ ON/OFF toggle switch matching ThemeToggleSwitchView:
 * - OFF (left):  thumb on left with power symbol, "OFF" on right
 * - ON  (right): thumb on right with glowing power symbol, "ON" on left
 * - Smooth 280ms slide animation and full Light/Dark theme cross-fade support
 */
class EqPowerSwitchView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    fun interface OnCheckedChangeListener {
        fun onCheckedChanged(isChecked: Boolean)
    }

    private var checked: Boolean = true
    private var progress: Float = 1f // 0f = OFF (left), 1f = ON (right)
    private var themeFraction: Float = 1f // 0f = Light, 1f = Dark
    private var animator: ValueAnimator? = null
    private var listener: OnCheckedChangeListener? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val trackBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private val thumbShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val thumbRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.0f)
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.08f
    }

    private val trackRect = RectF()
    private val arcRect = RectF()

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Toggle Equalizer On or Off"
        val uiMode = context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
        themeFraction = if (uiMode == android.content.res.Configuration.UI_MODE_NIGHT_YES) 1f else 0f
    }

    fun setOnCheckedChangeListener(l: OnCheckedChangeListener?) {
        listener = l
    }

    fun applyThemeFraction(t: Float) {
        themeFraction = t.coerceIn(0f, 1f)
        invalidate()
    }

    fun setChecked(isOn: Boolean, animate: Boolean = false) {
        checked = isOn
        val target = if (isOn) 1f else 0f
        animator?.cancel()
        if (animate) {
            startSlideAnimation(target)
        } else {
            progress = target
            invalidate()
        }
    }

    fun isChecked(): Boolean = checked

    private fun startSlideAnimation(target: Float) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = 280L
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredW = dp(80f).toInt()
        val desiredH = dp(34f).toInt()
        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()

        val trackTop = h * 0.11f
        val trackBottom = h * 0.89f
        val trackLeft = dp(2f)
        val trackRight = w - dp(2f)
        val trackRadius = (trackBottom - trackTop) / 2f
        trackRect.set(trackLeft, trackTop, trackRight, trackBottom)

        // Track fill & rim: blends cleanly between OFF (muted glass) and ON (luminous Apple Glass)
        val offTrack = ThemePalette.lerp(0x38FFFFFF, 0x1EFFFFFF, themeFraction)
        val onTrack = ThemePalette.lerp(0xCC007AFF.toInt(), 0x48FFFFFF, themeFraction)
        trackPaint.color = lerpColor(offTrack, onTrack, progress)
        canvas.drawRoundRect(trackRect, trackRadius, trackRadius, trackPaint)

        val offBorder = ThemePalette.lerp(0xD8FFFFFF.toInt(), 0x48FFFFFF, themeFraction)
        val onBorder = ThemePalette.lerp(0xFF007AFF.toInt(), 0x99FFFFFF.toInt(), themeFraction)
        trackBorderPaint.color = lerpColor(offBorder, onBorder, progress)
        canvas.drawRoundRect(trackRect, trackRadius, trackRadius, trackBorderPaint)

        // "ON" on left (when ON) / "OFF" on right (when OFF)
        labelPaint.textSize = h * 0.27f
        val textCenterY = (trackTop + trackBottom) / 2f
        val textOffset = (labelPaint.descent() + labelPaint.ascent()) / 2f

        if (progress < 0.96f) {
            labelPaint.color = ThemePalette.lerp(0xFF3E5578.toInt(), 0xB8FFFFFF.toInt(), themeFraction)
            labelPaint.alpha = ((1f - progress) * 235f).toInt().coerceIn(0, 255)
            val rx = trackLeft + (trackRight - trackLeft) * 0.67f
            canvas.drawText("OFF", rx, textCenterY - textOffset, labelPaint)
        }
        if (progress > 0.04f) {
            labelPaint.color = 0xFFFFFFFF.toInt()
            labelPaint.alpha = (progress * 245f).toInt().coerceIn(0, 255)
            val lx = trackLeft + (trackRight - trackLeft) * 0.33f
            canvas.drawText("ON", lx, textCenterY - textOffset, labelPaint)
        }

        // Oversized circular thumb sliding between left (OFF) and right (ON)
        val thumbRadius = h * 0.45f
        val minCx = trackLeft + thumbRadius - dp(1f)
        val maxCx = trackRight - thumbRadius + dp(1f)
        val cx = minCx + (maxCx - minCx) * progress
        val cy = h / 2f

        thumbShadowPaint.color = ThemePalette.lerp(0x28003B73, 0x55000000, themeFraction)
        canvas.drawCircle(cx, cy + dp(1.2f), thumbRadius, thumbShadowPaint)

        thumbPaint.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(cx, cy, thumbRadius, thumbPaint)

        thumbRimPaint.color = 0xFFFFFFFF.toInt()
        thumbRimPaint.alpha = 240
        canvas.drawCircle(cx, cy, thumbRadius - dp(0.5f), thumbRimPaint)

        // Power symbol (⏻) inside the thumb
        val offIconCol = ThemePalette.lerp(0xFF6B7B94.toInt(), 0xFF475569.toInt(), themeFraction)
        val onIconCol = ThemePalette.lerp(0xFF007AFF.toInt(), 0xFF04122E.toInt(), themeFraction)
        iconPaint.color = lerpColor(offIconCol, onIconCol, progress)
        iconPaint.strokeWidth = dp(1.75f)
        drawPowerIcon(canvas, cx, cy, thumbRadius * 0.50f)
    }

    private fun drawPowerIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        arcRect.set(cx - r, cy - r, cx + r, cy + r)
        // Open ring at top (-50° to +230° = 280° sweep leaving an 80° gap at top)
        canvas.drawArc(arcRect, -50f, 280f, false, iconPaint)
        // Center vertical power stem
        canvas.drawLine(cx, cy - r * 1.15f, cx, cy - r * 0.10f, iconPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            performClick()
            val next = !checked
            setChecked(next, animate = true)
            listener?.onCheckedChanged(next)
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    private fun lerpColor(start: Int, end: Int, t: Float): Int {
        val ct = t.coerceIn(0f, 1f)
        val a = (Color.alpha(start) + (Color.alpha(end) - Color.alpha(start)) * ct).toInt()
        val r = (Color.red(start) + (Color.red(end) - Color.red(start)) * ct).toInt()
        val g = (Color.green(start) + (Color.green(end) - Color.green(start)) * ct).toInt()
        val b = (Color.blue(start) + (Color.blue(end) - Color.blue(start)) * ct).toInt()
        return Color.argb(a, r, g, b)
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density
}
