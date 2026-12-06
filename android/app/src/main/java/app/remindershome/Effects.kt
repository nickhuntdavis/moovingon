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
private val CONFETTI = intArrayOf(
    0xFF60A5FA.toInt(), 0xFF4ADE80.toInt(), 0xFFFACC15.toInt(), 0xFFF472B6.toInt(),
    0xFFFB923C.toInt(), 0xFFF87171.toInt(), 0xFFA78BFA.toInt(), 0xFFF6C445.toInt(),
)
private val MAGIC = intArrayOf(
    0xFFA78BFA.toInt(), 0xFFC4B5FD.toInt(), 0xFFF0ABFC.toInt(), 0xFFFFF3B0.toInt(), 0xFFFFFFFF.toInt(), 0xFF7DD3FC.toInt(),
)
private val WOOD = intArrayOf(
    0xFFC8915A.toInt(), 0xFFA0673A.toInt(), 0xFFE0B67A.toInt(), 0xFF8B5A2B.toInt(), 0xFFF1D3A1.toInt(),
)

/**
 * The "done" celebrations. One of seven is picked at random each time, some much rarer than others, so
 * finishing a reminder stays a small surprise. [centreY] is where the tick is, as a share of the view's height.
 */
class Celebration(context: Context, private val centreY: Float = 0.3f, val style: Style = pick()) : View(context) {

    enum class Style(val weight: Int, val headline: String) {
        STARS(35, "Well done!"),
        CONFETTI(25, "Well done!"),
        FIREWORKS(15, "Brilliant!"),
        MAGIC(10, "Magic!"),
        WOODWORK(7, "Nailed it!"),
        BIRDS(5, "Wonderful!"),
        STRIKE(3, "STRIKE!"),
    }

    companion object {
        /** Stars 35%, confetti 25%, fireworks 15%, magic 10%, woodwork 7%, birds 5%, bowling strike 3%. */
        fun pick(): Style {
            var roll = Random.nextInt(Style.values().sumOf { it.weight })
            for (style in Style.values()) {
                if (roll < style.weight) return style
                roll -= style.weight
            }
            return Style.STARS
        }
    }

    private enum class Kind { STAR, DOT, RECT, SHAVING, BIRD, PIN }

    private class Bit(
        val kind: Kind, var x: Float, var y: Float, var vx: Float, var vy: Float,
        var angle: Float, val spin: Float, val size: Float, val colour: Int,
        val born: Long, val life: Long, val twinkle: Float, val gravity: Float = 1f, val drag: Float = 0.9f,
    )

    private val bits = ArrayList<Bit>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val starPath = Path()
    private val shape = Path()
    private val d = resources.displayMetrics.density
    private var start = 0L
    private var last = 0L
    private val done = HashSet<Int>()
    /** Fireworks: when and where each one bursts (ms, x share, y share, colour). */
    private val shells = List(5) { i ->
        floatArrayOf(350f + i * 420f, 0.2f + Random.nextFloat() * 0.6f, 0.12f + Random.nextFloat() * 0.3f,
            CONFETTI[Random.nextInt(CONFETTI.size)].toFloat())
    }

    init {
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

    private fun rnd(from: Float, to: Float) = from + Random.nextFloat() * (to - from)
    private fun once(step: Int, due: Boolean, action: () -> Unit) { if (due && done.add(step)) action() }

    private fun add(
        kind: Kind, x: Float, y: Float, angle: Double, speed: Float, size: Float, colour: Int, now: Long,
        life: Long = 1700L + Random.nextLong(1100L), gravity: Float = 1f, drag: Float = 0.9f, spin: Float = rnd(-360f, 360f),
    ) {
        bits += Bit(kind, x, y, (cos(angle) * speed).toFloat(), (sin(angle) * speed).toFloat(),
            rnd(0f, 360f), spin, size, colour, now, life, rnd(0f, 10f), gravity, drag)
    }

    /** Gold stars and sparkles flying out of the tick, mostly upwards, like a firework. */
    private fun goldBurst(now: Long, x: Float, y: Float, count: Int, speed: Float) = repeat(count) {
        val a = -PI / 2 + (Random.nextDouble() - 0.5) * PI * 1.7
        val star = Random.nextFloat() < 0.6f
        add(if (star) Kind.STAR else Kind.DOT, x, y, a, speed * d * rnd(0.45f, 1.2f),
            d * (if (star) rnd(5f, 12f) else rnd(2f, 5f)), GOLDS[Random.nextInt(GOLDS.size)], now)
    }

    private fun spawn(now: Long, age: Long, cx: Float, cy: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        when (style) {
            Style.STARS -> {
                once(0, true) { goldBurst(now, cx, cy, 70, 900f) }
                once(1, age > 450) { goldBurst(now, cx, cy, 45, 650f) }
            }
            Style.CONFETTI -> {
                // A short pop from the tick, then confetti raining down over the whole panel.
                once(0, true) {
                    repeat(40) { add(Kind.RECT, cx, cy, -PI / 2 + rnd(-1.2f, 1.2f), d * rnd(300f, 800f), d * rnd(6f, 10f),
                        CONFETTI[Random.nextInt(CONFETTI.size)], now, gravity = 0.5f) }
                }
                if (age < 1600 && Random.nextFloat() < 0.9f) repeat(2) {
                    add(Kind.RECT, rnd(0f, w), -d * 10f, PI / 2 + rnd(-0.3f, 0.3f), d * rnd(80f, 200f), d * rnd(6f, 10f),
                        CONFETTI[Random.nextInt(CONFETTI.size)], now, life = 2600L, gravity = 0.12f, drag = 0.2f)
                }
            }
            Style.FIREWORKS -> shells.forEachIndexed { i, shell ->
                once(i, age >= shell[0]) {
                    val colour = shell[3].toInt()
                    repeat(56) { k ->
                        val a = k * 2 * PI / 56
                        add(Kind.DOT, shell[1] * w, shell[2] * h, a, d * rnd(260f, 320f), d * rnd(2.5f, 4.5f),
                            if (k % 5 == 0) 0xFFFFFFFF.toInt() else colour, now, life = 1300L, gravity = 0.25f, drag = 1.4f)
                    }
                }
            }
            Style.MAGIC -> if (age < 1800) {
                // Three arms of sparkles spiralling out of the tick, drifting upwards.
                for (arm in 0 until 3) {
                    val a = age / 260.0 + arm * 2 * PI / 3
                    add(if (Random.nextFloat() < 0.5f) Kind.STAR else Kind.DOT, cx, cy, a, d * rnd(160f, 260f),
                        d * rnd(3f, 8f), MAGIC[Random.nextInt(MAGIC.size)], now, life = 1500L, gravity = -0.12f, drag = 0.6f)
                }
            }
            Style.WOODWORK -> {
                // Curly shavings and sawdust spraying sideways, like a plane along a board.
                val burst = { count: Int ->
                    repeat(count) {
                        val right = Random.nextBoolean()
                        val a = (if (right) 0.0 else PI) + (if (right) -1 else 1) * rnd(0.1f, 1.1f)
                        val curl = Random.nextFloat() < 0.55f
                        add(if (curl) Kind.SHAVING else Kind.DOT, cx, cy, a, d * rnd(250f, 750f),
                            d * (if (curl) rnd(8f, 16f) else rnd(1.5f, 3.5f)), WOOD[Random.nextInt(WOOD.size)], now,
                            life = 2600L, gravity = 1.3f)
                    }
                }
                once(0, true) { burst(60) }
                once(1, age > 350) { burst(40) }
                once(2, age > 700) { burst(30) }
            }
            Style.BIRDS -> once(0, true) {
                // A flock of golden birds rising from the bottom left and flying off up and to the right.
                repeat(14) {
                    bits += Bit(Kind.BIRD, rnd(-0.3f, 0.3f) * w, h + rnd(0f, 0.4f) * h, d * rnd(150f, 230f),
                        -d * rnd(170f, 250f), 0f, 0f, d * rnd(12f, 22f), GOLDS[Random.nextInt(4)], now, 3400L,
                        rnd(0f, 10f), gravity = 0f, drag = 0f)
                }
                goldBurst(now, cx, cy, 30, 500f)
            }
            Style.STRIKE -> {
                // A ball rolls in from the left and sends ten pins flying when it reaches them.
                once(0, age > 650) {
                    for (row in 0 until 4) for (k in 0..row) {
                        val px = w * 0.62f + row * d * 16f
                        val py = cy + (k - row / 2f) * d * 20f
                        add(Kind.PIN, px, py, -PI / 2 + rnd(-1.0f, 1.3f), d * rnd(400f, 900f), d * 22f,
                            0xFFFFFFFF.toInt(), now, life = 2600L, gravity = 1.2f, spin = rnd(-900f, 900f))
                    }
                    goldBurst(now, w * 0.62f, cy, 60, 800f)
                }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val age = now - start
        val dt = ((now - last).coerceIn(0L, 50L)) / 1000f
        last = now
        val cx = width / 2f
        val cy = height * centreY
        spawn(now, age, cx, cy)

        if (style == Style.STARS || style == Style.STRIKE || style == Style.MAGIC) drawRays(canvas, age, cx, cy)
        if (style == Style.FIREWORKS) shells.forEach { shell ->
            // The rocket's trail rising to where it bursts.
            val t = (age - (shell[0] - 350f)) / 350f
            if (t in 0f..1f) {
                stroke.color = 0xFFFFF3B0.toInt(); stroke.strokeWidth = d * 2.5f; stroke.alpha = 220
                val x = shell[1] * width
                val y0 = height.toFloat()
                val y = y0 + (shell[2] * height - y0) * t
                canvas.drawLine(x, y + d * 30f, x, y, stroke)
            }
        }
        if (style == Style.STRIKE && age <= 650) {
            // Ten pins standing in a triangle, waiting for the ball.
            for (row in 0 until 4) for (k in 0..row) {
                canvas.save()
                canvas.translate(width * 0.62f + row * d * 16f, cy + (k - row / 2f) * d * 20f)
                drawPin(canvas, d * 22f, 255)
                canvas.restore()
            }
        }
        if (style == Style.STRIKE && age < 750) drawBall(canvas, age, cy)

        val gravity = 1100f * d * 0.55f
        val iterator = bits.iterator()
        while (iterator.hasNext()) {
            val b = iterator.next()
            val t = now - b.born
            if (t > b.life) { iterator.remove(); continue }
            b.vy += gravity * b.gravity * dt
            b.vx *= 1f - b.drag * dt
            if (b.kind == Kind.RECT) b.vx += sin(t / 180f + b.twinkle) * d * 40f * dt  // confetti flutters
            b.x += b.vx * dt
            b.y += b.vy * dt
            b.angle += b.spin * dt
            val fade = if (t > b.life - 500) (b.life - t) / 500f else 1f
            val sparkle = if (b.kind == Kind.STAR || b.kind == Kind.DOT) 0.65f + 0.35f * sin(t / 70f + b.twinkle) else 1f
            paint.color = b.colour
            paint.alpha = (255 * fade * sparkle).toInt().coerceIn(0, 255)
            canvas.save()
            canvas.translate(b.x, b.y)
            when (b.kind) {
                Kind.STAR -> { canvas.rotate(b.angle); canvas.scale(b.size, b.size); canvas.drawPath(starPath, paint) }
                Kind.DOT -> canvas.drawCircle(0f, 0f, b.size / 2f, paint)
                Kind.RECT -> {
                    canvas.rotate(b.angle)
                    canvas.scale(1f, cos(t / 120f + b.twinkle))  // turning over as it falls
                    canvas.drawRect(-b.size / 2, -b.size / 4, b.size / 2, b.size / 4, paint)
                }
                Kind.SHAVING -> {
                    canvas.rotate(b.angle)
                    stroke.color = b.colour; stroke.alpha = paint.alpha; stroke.strokeWidth = b.size / 3.5f
                    canvas.drawArc(RectF(-b.size / 2, -b.size / 2, b.size / 2, b.size / 2), 0f, 260f, false, stroke)
                }
                Kind.BIRD -> {
                    val flap = sin(t / 90f + b.twinkle) * 0.6f
                    canvas.translate(0f, sin(t / 300f + b.twinkle) * d * 6f)
                    stroke.color = b.colour; stroke.alpha = paint.alpha; stroke.strokeWidth = b.size / 5f
                    shape.reset()
                    shape.moveTo(-b.size, -b.size * flap)
                    shape.quadTo(-b.size / 2, -b.size * 0.15f, 0f, b.size * 0.15f)
                    shape.quadTo(b.size / 2, -b.size * 0.15f, b.size, -b.size * flap)
                    canvas.drawPath(shape, stroke)
                }
                Kind.PIN -> { canvas.rotate(b.angle); drawPin(canvas, b.size, paint.alpha) }
            }
            canvas.restore()
        }
        if (age < 3500) postInvalidateOnAnimation()
    }

    /** A slowly turning gold sunburst behind the tick. */
    private fun drawRays(canvas: Canvas, age: Long, cx: Float, cy: Float) {
        val alpha = when {
            age < 300 -> age / 300f
            age > 2400 -> (1f - (age - 2400) / 600f).coerceAtLeast(0f)
            else -> 1f
        }
        if (alpha <= 0f) return
        val radius = maxOf(width, height).toFloat()
        val glow = if (style == Style.MAGIC) 0x66A78BFA else 0x66F6C445
        rayPaint.shader = android.graphics.RadialGradient(cx, cy, radius * 0.55f, glow, glow and 0x00FFFFFF,
            Shader.TileMode.CLAMP)
        rayPaint.alpha = (alpha * 255).toInt()
        canvas.save()
        canvas.rotate(age / 40f, cx, cy)
        val oval = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        for (i in 0 until 14) canvas.drawArc(oval, i * (360f / 14), 360f / 28, true, rayPaint)
        canvas.restore()
    }

    /** A white bowling pin with a red stripe, centred on the canvas origin. */
    private fun drawPin(canvas: Canvas, size: Float, alpha: Int) {
        val u = size / 22f
        paint.color = 0xFFFFFFFF.toInt(); paint.alpha = alpha
        canvas.drawOval(RectF(-5 * u, -2 * u, 5 * u, 11 * u), paint)    // body
        canvas.drawRect(-2.2f * u, -7 * u, 2.2f * u, 0f, paint)          // neck
        canvas.drawCircle(0f, -9 * u, 3.4f * u, paint)                   // head
        paint.color = 0xFFEF4444.toInt(); paint.alpha = alpha
        canvas.drawRect(-2.4f * u, -4.5f * u, 2.4f * u, -2.5f * u, paint) // red stripe
    }

    /** The bowling ball: dark, with a gold rim and three finger holes, rolling in from the left. */
    private fun drawBall(canvas: Canvas, age: Long, cy: Float) {
        val r = d * 22f
        val x = -r + (width * 0.62f + r) * (age / 650f).coerceAtMost(1f)
        canvas.save()
        canvas.translate(x, cy)
        canvas.rotate(age * 0.9f)
        paint.color = 0xFF1E293B.toInt(); paint.alpha = 255
        canvas.drawCircle(0f, 0f, r, paint)
        stroke.color = 0xFFF6C445.toInt(); stroke.alpha = 255; stroke.strokeWidth = d * 2f
        canvas.drawCircle(0f, 0f, r, stroke)
        paint.color = 0xFF0B1220.toInt()
        canvas.drawCircle(-r * 0.25f, -r * 0.35f, r * 0.12f, paint)
        canvas.drawCircle(r * 0.1f, -r * 0.45f, r * 0.12f, paint)
        canvas.drawCircle(r * 0.15f, -r * 0.1f, r * 0.14f, paint)
        canvas.restore()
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
