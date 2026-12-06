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
    var idleLabel = "Yes, it is done"
    var idleHint = "Press and hold here"

    private var progress = 0f
    private var fired = false
    private var animator: ValueAnimator? = null
    private val density = resources.displayMetrics.density
    private val scaled = resources.displayMetrics.scaledDensity
    private val radius = 18 * density
    private val rect = RectF()
    private val clip = Path()

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE3EFE8.toInt() }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1F6F4A.toInt() }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1F6F4A.toInt(); style = Paint.Style.STROKE; strokeWidth = 3 * density
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; textSize = 24 * scaled; typeface = Typeface.DEFAULT_BOLD
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; textSize = 18 * scaled
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = (110 * density).toInt()
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize(height, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val inset = borderPaint.strokeWidth / 2
        rect.set(inset, inset, width - inset, height - inset)
        canvas.drawRoundRect(rect, radius, radius, basePaint)

        clip.reset()
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawRect(0f, 0f, width * progress, height.toFloat(), fillPaint)
        canvas.restore()
        canvas.drawRoundRect(rect, radius, radius, borderPaint)

        val holding = progress > 0f
        val textColor = if (progress > 0.5f) 0xFFFFFFFF.toInt() else 0xFF14402B.toInt()
        labelPaint.color = textColor
        hintPaint.color = textColor
        val label = if (holding) "Keep holding…" else idleLabel
        val hint = if (holding) "Let go if it is not done" else idleHint
        val centre = width / 2f
        canvas.drawText(label, centre, height / 2f - 4 * density, labelPaint)
        canvas.drawText(hint, centre, height / 2f + 26 * density, hintPaint)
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
