package app.remindershome

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private val GOLDS = intArrayOf(
    0xFFF6C445.toInt(), 0xFFFFD966.toInt(), 0xFFFFF3B0.toInt(), 0xFFE8A317.toInt(), 0xFFFFFFFF.toInt(),
)

/**
 * The "done" celebration: a slowly turning gold sunburst behind the tick, then two bursts of gold stars and
 * sparkles that fly out, tumble, twinkle and fall away. Runs once, about 3 seconds. [centreY] is where the
 * burst comes from, as a share of the view's height.
 */
class Celebration(context: Context, private val centreY: Float = 0.3f) : View(context) {
    private class Bit(
        var x: Float, var y: Float, var vx: Float, var vy: Float,
        var angle: Float, val spin: Float, val size: Float, val colour: Int,
        val star: Boolean, val born: Long, val life: Long, val twinkle: Float,
    )

    private val bits = ArrayList<Bit>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val starPath = Path()
    private val density = resources.displayMetrics.density
    private var start = 0L
    private var last = 0L
    private var secondBurst = false

    init {
        // A five-pointed star of radius 1, scaled when drawn.
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) 1f else 0.45f
            val a = (-PI / 2 + i * PI / 5).toFloat()
            if (i == 0) starPath.moveTo(r * cos(a), r * sin(a)) else starPath.lineTo(r * cos(a), r * sin(a))
        }
        starPath.close()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        start = SystemClock.uptimeMillis()
        last = start
        postInvalidateOnAnimation()
    }

    private fun burst(now: Long, count: Int, speed: Float) {
        val cx = width / 2f
        val cy = height * centreY
        repeat(count) {
            // Mostly upwards and outwards, like a firework.
            val a = (-PI / 2 + (Random.nextFloat() - 0.5f) * PI * 1.7).toFloat()
            val v = speed * density * (0.45f + Random.nextFloat() * 0.75f)
            bits += Bit(
                cx, cy, cos(a) * v, sin(a) * v,
                Random.nextFloat() * 360f, (Random.nextFloat() - 0.5f) * 720f,
                density * (if (Random.nextFloat() < 0.6f) 5f + Random.nextFloat() * 7f else 2f + Random.nextFloat() * 3f),
                GOLDS[Random.nextInt(GOLDS.size)], Random.nextFloat() < 0.6f,
                now, 1700L + Random.nextLong(1100L), Random.nextFloat() * 10f,
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val age = now - start
        val dt = ((now - last).coerceIn(0L, 50L)) / 1000f
        last = now
        if (bits.isEmpty() && age < 100) burst(now, 70, 900f)
        if (!secondBurst && age > 450) { secondBurst = true; burst(now, 45, 650f) }

        val cx = width / 2f
        val cy = height * centreY

        // Sunburst: 14 soft gold rays turning slowly, fading in then out.
        val rayAlpha = when {
            age < 300 -> age / 300f
            age > 2400 -> (1f - (age - 2400) / 600f).coerceAtLeast(0f)
            else -> 1f
        }
        if (rayAlpha > 0f) {
            val radius = maxOf(width, height).toFloat()
            rayPaint.shader = android.graphics.RadialGradient(
                cx, cy, radius * 0.55f, 0x66F6C445, 0x00F6C445, Shader.TileMode.CLAMP,
            )
            rayPaint.alpha = (rayAlpha * 255).toInt()
            canvas.save()
            canvas.rotate(age / 40f, cx, cy)
            val oval = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
            for (i in 0 until 14) canvas.drawArc(oval, i * (360f / 14), 360f / 28, true, rayPaint)
            canvas.restore()
        }

        val gravity = 1100f * density
        val iterator = bits.iterator()
        while (iterator.hasNext()) {
            val b = iterator.next()
            val t = now - b.born
            if (t > b.life) { iterator.remove(); continue }
            b.vy += gravity * dt * 0.55f
            b.vx *= 1f - 0.9f * dt
            b.x += b.vx * dt
            b.y += b.vy * dt
            b.angle += b.spin * dt
            val fade = if (t > b.life - 500) (b.life - t) / 500f else 1f
            val twinkle = 0.65f + 0.35f * sin(t / 70f + b.twinkle)
            paint.color = b.colour
            paint.alpha = (255 * fade * twinkle).toInt().coerceIn(0, 255)
            canvas.save()
            canvas.translate(b.x, b.y)
            canvas.rotate(b.angle)
            if (b.star) {
                canvas.scale(b.size, b.size)
                canvas.drawPath(starPath, paint)
            } else {
                canvas.drawCircle(0f, 0f, b.size / 2f, paint)
            }
            canvas.restore()
        }
        if (age < 3200) postInvalidateOnAnimation()
    }
}

/**
 * A bright band of light that sweeps across a card, drawn over it (as its foreground). [progress] runs 0 to 1
 * across one sweep; [glow] adds a coloured ring of that strength (0 to 1).
 */
class Shine(private val radius: Float, private val ringColour: Int, private val ringWidth: Float) : Drawable() {
    var progress = -1f
        set(value) { field = value; invalidateSelf() }
    var glow = 0f
        set(value) { field = value; invalidateSelf() }

    private val band = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val clip = Path()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val rect = RectF(b)
        if (glow > 0f) {
            ring.color = ringColour
            ring.alpha = (255 * glow.coerceIn(0f, 1f)).toInt()
            ring.strokeWidth = ringWidth
            val inset = ringWidth / 2
            canvas.drawRoundRect(RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset),
                radius, radius, ring)
        }
        if (progress in 0f..1f) {
            val w = b.width().toFloat()
            val x = -w * 0.5f + progress * w * 2f
            band.shader = LinearGradient(
                x - w * 0.25f, 0f, x + w * 0.25f, b.height().toFloat(),
                intArrayOf(Color.TRANSPARENT, 0x88FFFFFF.toInt(), Color.TRANSPARENT), null, Shader.TileMode.CLAMP,
            )
            clip.reset()
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clip)
            canvas.drawRect(rect, band)
            canvas.restore()
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
