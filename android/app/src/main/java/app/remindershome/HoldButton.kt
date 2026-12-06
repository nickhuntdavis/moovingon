package app.remindershome

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * A button that only fires after being held down for [holdMillis].
 * It fills from left to right while held. Lifting the finger, or sliding off it, cancels.
 */
class HoldButton(context: Context) : View(context) {
    var holdMillis = 3000L
    var onHeld: (() -> Unit)? = null
    var idleLabel = "Hold to mark as done"
    var holdingLabel = "Keep holding…"

    private var progress = 0f
    private var fired = false
    private var animator: ValueAnimator? = null
    private val density = resources.displayMetrics.density
    private val radius = 18 * density
    private val rect = RectF()
    private val clip = Path()

    private val green = 0xFF34D399.toInt()
    private val dark = 0xFF0D0E11.toInt()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = green }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = green; style = Paint.Style.STROKE; strokeWidth = 1.5f * density
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 16 * resources.displayMetrics.scaledDensity
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = (56 * density).toInt()
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize(height, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val inset = borderPaint.strokeWidth / 2
        rect.set(inset, inset, width - inset, height - inset)

        clip.reset()
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawRect(0f, 0f, width * progress, height.toFloat(), fillPaint)
        canvas.restore()
        canvas.drawRoundRect(rect, radius, radius, borderPaint)

        labelPaint.color = if (progress > 0.45f) dark else green
        val label = if (progress > 0f) holdingLabel else idleLabel
        val baseline = height / 2f - (labelPaint.descent() + labelPaint.ascent()) / 2
        canvas.drawText(label, width / 2f, baseline, labelPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!fired) start()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val outside = event.x < 0 || event.y < 0 || event.x > width || event.y > height
                if (outside) cancel()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> cancel()
        }
        return true
    }

    private fun start() {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = holdMillis
            interpolator = LinearInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    if (cancelled || fired) return
                    fired = true
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onHeld?.invoke()
                }
            })
            start()
        }
    }

    private fun cancel() {
        if (fired) return
        animator?.cancel()
        animator = null
        progress = 0f
        invalidate()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
