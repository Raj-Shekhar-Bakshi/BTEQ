package com.example.bteq.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import com.example.bteq.R
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

/**
 * Apple Control Center Liquid Glass vertical capsule fader:
 * - Translucent glass capsule with directional specular rim light
 * - Smooth glowing white (Dark Mode) or Apple-blue (Light Mode) liquid fill rising from bottom
 * - Subtle 0 dB centerline notch
 * - Continuous smooth drag + 260ms glide animation on presets/reset
 */
class VerticalFaderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    fun interface OnGainChangeListener {
        fun onGainChanged(db: Float)
    }

    private var gainDb: Float = 0f
    private var freqLabel: String = "60"
    private var compactMode: Boolean = false
    private var listener: OnGainChangeListener? = null
    private var gainAnimator: ValueAnimator? = null
    private var themeFraction: Float = 1f

    private var accentColor = ContextCompat.getColor(context, R.color.eq_accent)
    private var trackColor = ContextCompat.getColor(context, R.color.eq_track_bg)
    private var primaryTextColor = ContextCompat.getColor(context, R.color.eq_text_primary)
    private var secondaryTextColor = ContextCompat.getColor(context, R.color.eq_text_secondary)

    private val capsuleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val liquidFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val centerTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private val capsuleRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private val valueTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(11f)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val freqTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = secondaryTextColor
        textSize = sp(10.5f)
        textAlign = Paint.Align.CENTER
    }

    private val capsuleRect = RectF()
    private val clipPath = Path()

    fun applyThemeFraction(t: Float) {
        themeFraction = t.coerceIn(0f, 1f)
        accentColor = ThemePalette.lerp(ThemePalette.L_ACCENT, ThemePalette.D_ACCENT, themeFraction)
        trackColor = ThemePalette.lerp(ThemePalette.L_TRACK_BG, ThemePalette.D_TRACK_BG, themeFraction)
        primaryTextColor = ThemePalette.lerp(ThemePalette.L_TEXT_PRIMARY, ThemePalette.D_TEXT_PRIMARY, themeFraction)
        secondaryTextColor = ThemePalette.lerp(ThemePalette.L_TEXT_SECONDARY, ThemePalette.D_TEXT_SECONDARY, themeFraction)
        invalidate()
    }

    fun configure(label: String, initialDb: Float, compact: Boolean, onChange: OnGainChangeListener) {
        freqLabel = label
        gainDb = initialDb.coerceIn(-12f, 12f)
        compactMode = compact
        listener = onChange
        valueTextPaint.textSize = if (compact) sp(9.5f) else sp(11f)
        freqTextPaint.textSize = if (compact) sp(9f) else sp(10.5f)
        val uiMode = context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
        applyThemeFraction(if (uiMode == android.content.res.Configuration.UI_MODE_NIGHT_YES) 1f else 0f)
    }

    fun setGainDb(db: Float) {
        gainAnimator?.cancel()
        val clamped = db.coerceIn(-12f, 12f)
        if (abs(clamped - gainDb) > 0.001f) {
            gainDb = clamped
            invalidate()
        }
    }

    fun animateToGainDb(targetDb: Float, durationMs: Long = 260L) {
        val clamped = targetDb.coerceIn(-12f, 12f)
        gainAnimator?.cancel()
        if (abs(clamped - gainDb) < 0.01f) {
            gainDb = clamped
            invalidate()
            return
        }
        gainAnimator = ValueAnimator.ofFloat(gainDb, clamped).apply {
            duration = durationMs
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener {
                gainDb = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        gainAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val topArea = dp(24f)
        val bottomArea = dp(24f)
        val trackTop = topArea
        val trackBottom = (height - bottomArea).coerceAtLeast(trackTop + dp(24f))
        val trackH = trackBottom - trackTop
        val midY = trackTop + trackH / 2f

        // Top gain readout
        val rounded = round(gainDb * 10f) / 10f
        val valText = when {
            abs(rounded) < 0.05f -> "0"
            abs(rounded - round(rounded)) < 0.05f -> String.format(Locale.US, "%+.0f", rounded)
            else -> String.format(Locale.US, "%+.1f", rounded)
        }
        valueTextPaint.color = if (abs(rounded) >= 0.05f) primaryTextColor else secondaryTextColor
        canvas.drawText(valText, cx, dp(14f), valueTextPaint)

        // Capsule geometry
        val maxHalfW = (width * 0.36f).coerceAtLeast(dp(9f))
        val halfW = (if (compactMode) dp(11.5f) else dp(17f)).coerceAtMost(maxHalfW)
        val cornerR = halfW
        capsuleRect.set(cx - halfW, trackTop, cx + halfW, trackBottom)

        // 1. Translucent glass capsule base
        capsuleFillPaint.color = trackColor
        canvas.drawRoundRect(capsuleRect, cornerR, cornerR, capsuleFillPaint)

        // 2. Clipped liquid fill rising from bottom up to current dB level
        val levelFrac = ((gainDb + 12f) / 24f).coerceIn(0f, 1f) // 0 = -12dB bottom, 1 = +12dB top
        val fillTop = trackBottom - trackH * levelFrac
        clipPath.reset()
        clipPath.addRoundRect(capsuleRect, cornerR, cornerR, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPath)

        liquidFillPaint.color = ThemePalette.lerp(0xFF007AFF.toInt(), 0xF0FFFFFF.toInt(), themeFraction)
        canvas.drawRect(capsuleRect.left, fillTop, capsuleRect.right, capsuleRect.bottom, liquidFillPaint)

        // Subtle 0 dB centerline marker across the capsule
        centerTickPaint.color = ThemePalette.lerp(0x380B1A33, 0x450A2472, themeFraction)
        canvas.drawLine(capsuleRect.left + dp(3f), midY, capsuleRect.right - dp(3f), midY, centerTickPaint)
        canvas.restore()

        // 3. Directional uneven rim light around the glass capsule
        val rimTop = ThemePalette.lerp(0xFFFFFFFF.toInt(), 0xAAFFFFFF.toInt(), themeFraction)
        val rimMid = ThemePalette.lerp(0x66B0C8E8, 0x30FFFFFF, themeFraction)
        val rimBot = ThemePalette.lerp(0xE0FFFFFF.toInt(), 0x72FFFFFF, themeFraction)
        capsuleRimPaint.shader = LinearGradient(
            capsuleRect.left, capsuleRect.top, capsuleRect.right, capsuleRect.bottom,
            intArrayOf(rimTop, rimMid, rimBot),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(capsuleRect, cornerR, cornerR, capsuleRimPaint)

        // Bottom frequency label
        freqTextPaint.color = if (abs(rounded) >= 0.05f) primaryTextColor else secondaryTextColor
        canvas.drawText(freqLabel, cx, height - dp(6f), freqTextPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val trackTop = dp(24f)
        val trackBottom = (height - dp(24f)).coerceAtLeast(trackTop + dp(24f))
        val trackH = trackBottom - trackTop

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                gainAnimator?.cancel()
                parent?.requestDisallowInterceptTouchEvent(true)
                updateFromY(event.y, trackTop, trackH)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                updateFromY(event.y, trackTop, trackH)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateFromY(y: Float, trackTop: Float, trackH: Float) {
        val norm = ((y - trackTop) / trackH).coerceIn(0f, 1f)
        val rawDb = (12f - norm * 24f).coerceIn(-12f, 12f)
        val nextDb = if (abs(rawDb) < 0.18f) 0f else rawDb
        if (abs(nextDb - gainDb) > 0.005f) {
            gainDb = nextDb
            invalidate()
            listener?.onGainChanged(nextDb)
        }
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density
    private fun sp(v: Float): Float = v * resources.displayMetrics.scaledDensity
}
