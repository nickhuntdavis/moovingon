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
private val BALLOONS = intArrayOf(
    0xFFEF4444.toInt(), 0xFF3B82F6.toInt(), 0xFF22C55E.toInt(), 0xFFFACC15.toInt(), 0xFFEC4899.toInt(), 0xFFF97316.toInt(),
    0xFF8B5CF6.toInt(),
)
private val HEARTS = intArrayOf(0xFFF43F5E.toInt(), 0xFFFB7185.toInt(), 0xFFFDA4AF.toInt(), 0xFFEC4899.toInt(), 0xFFFFFFFF.toInt())
private val RAINBOW = intArrayOf(
    0xFFEF4444.toInt(), 0xFFF97316.toInt(), 0xFFFACC15.toInt(), 0xFF22C55E.toInt(), 0xFF3B82F6.toInt(), 0xFF6366F1.toInt(),
    0xFFA855F7.toInt(),
)
private val FLAME = intArrayOf(0xFFFFF3B0.toInt(), 0xFFFACC15.toInt(), 0xFFFB923C.toInt(), 0xFFEF4444.toInt())
private val WOOD = intArrayOf(
    0xFFC8915A.toInt(), 0xFFA0673A.toInt(), 0xFFE0B67A.toInt(), 0xFF8B5A2B.toInt(), 0xFFF1D3A1.toInt(),
)

/**
 * The "done" celebrations. One of twelve is picked at random each time, some much rarer than others, so
 * finishing a reminder stays a small surprise. [centreY] is where the tick is, as a share of the view's height.
 */
class Celebration(context: Context, private val centreY: Float = 0.3f, val style: Style = pick()) : View(context) {

    enum class Style(val weight: Int, val headline: String) {
        STARS(25, "Well done!"),         // gold stars bursting from the tick, a turning sunburst behind
        CONFETTI(15, "Hooray!"),         // two confetti cannons firing from the bottom corners
        BALLOONS(12, "Up, up and away!"), // coloured balloons on strings floating up past the tick
        FIREWORKS(10, "Brilliant!"),     // rockets rising and bursting in rings of colour
        HEARTS(9, "Lovely!"),            // a big beating heart, small hearts drifting up from it
        BUBBLES(8, "Super!"),            // soap bubbles rising, wobbling and popping
        MAGIC(6, "Magic!"),              // a violet glow and three spiralling arms of sparkles
        RAINBOW(5, "Marvellous!"),       // a rainbow painting itself across the sky, a cloud at each end
        WOODWORK(4, "Nailed it!"),       // curly wood shavings and sawdust spraying sideways
        ROCKET(3, "Blast off!"),         // a rocket launching from the bottom on a trail of fire
        BIRDS(2, "Wonderful!"),          // a flock of golden birds flying up and away
        STRIKE(1, "STRIKE!"),            // a bowling ball knocking ten pins flying
    }

    companion object {
        /** The weights add up to 100, so each is a percentage: stars 25% down to the bowling strike at 1%. */
        fun pick(): Style {
            var roll = Random.nextInt(Style.values().sumOf { it.weight })
            for (style in Style.values()) {
                if (roll < style.weight) return style
                roll -= style.weight
            }
            return Style.STARS
        }
    }

    private enum class Kind { STAR, DOT, RECT, SHAVING, BIRD, PIN, BALLOON, HEART, BUBBLE }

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
    private val heartPath = Path()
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
        // A heart one unit across, its point at the bottom.
        heartPath.moveTo(0f, 0.45f)
        heartPath.cubicTo(-0.55f, 0.05f, -0.6f, -0.45f, -0.25f, -0.45f)
        heartPath.cubicTo(-0.1f, -0.45f, 0f, -0.35f, 0f, -0.25f)
        heartPath.cubicTo(0f, -0.35f, 0.1f, -0.45f, 0.25f, -0.45f)
        heartPath.cubicTo(0.6f, -0.45f, 0.55f, 0.05f, 0f, 0.45f)
        heartPath.close()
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
                // Two cannons in the bottom corners fire confetti up and inwards, twice; it then flutters down.
                val volley = { count: Int ->
                    repeat(count) {
                        val left = it % 2 == 0
                        val a = if (left) -PI / 2 + rnd(0.15f, 0.65f) else -PI / 2 - rnd(0.15f, 0.65f)
                        add(Kind.RECT, if (left) 0f else w, h, a, d * rnd(900f, 1500f), d * rnd(6f, 11f),
                            CONFETTI[Random.nextInt(CONFETTI.size)], now, life = 3000L, gravity = 0.55f, drag = 1.6f)
                    }
                }
                once(0, true) { volley(70) }
                once(1, age > 500) { volley(50) }
            }
            Style.BALLOONS -> {
                // Balloons on strings drift up from below the panel, swaying, in two waves.
                val wave = { count: Int ->
                    repeat(count) {
                        bits += Bit(Kind.BALLOON, rnd(0.06f, 0.94f) * w, h + rnd(0.05f, 0.3f) * h, 0f, -d * rnd(230f, 330f),
                            rnd(-12f, 12f), 0f, d * rnd(22f, 32f), BALLOONS[Random.nextInt(BALLOONS.size)], now, 3500L,
                            rnd(0f, 10f), gravity = 0f, drag = 0f)
                    }
                }
                once(0, true) { wave(9) }
                once(1, age > 600) { wave(7) }
            }
            Style.HEARTS -> if (age < 1700 && Random.nextFloat() < 0.6f) {
                // Hearts float up out of the big heart, slowly, swaying.
                add(Kind.HEART, cx + rnd(-30f, 30f) * d, cy, -PI / 2 + rnd(-0.7f, 0.7f), d * rnd(120f, 260f), d * rnd(12f, 26f),
                    HEARTS[Random.nextInt(HEARTS.size)], now, life = 2000L, gravity = -0.08f, drag = 0.5f, spin = rnd(-40f, 40f))
            }
            Style.BUBBLES -> if (age < 1900 && Random.nextFloat() < 0.5f) {
                // Bubbles rise from the bottom of the panel and pop at different heights.
                bits += Bit(Kind.BUBBLE, rnd(0.05f, 0.95f) * w, h + d * 30f, 0f, -d * rnd(200f, 380f), 0f, 0f,
                    d * rnd(14f, 40f), MAGIC[Random.nextInt(MAGIC.size)], now, 900L + Random.nextLong(1700L),
                    rnd(0f, 10f), gravity = 0f, drag = 0f)
            }
            Style.RAINBOW -> {
                // Sparkles shower off the end of the rainbow as it is painted, then a puff at each cloud.
                if (age in 100..1000) {
                    val sweep = (age - 100) / 900.0 * PI
                    val r = w * 0.4f
                    add(Kind.STAR, cx - (cos(sweep) * r).toFloat(), cy + w * 0.12f - (sin(sweep) * r).toFloat(),
                        -PI / 2 + rnd(-1.2f, 1.2f), d * rnd(80f, 220f), d * rnd(4f, 8f), GOLDS[Random.nextInt(GOLDS.size)], now,
                        life = 1200L, gravity = 0.4f)
                }
                once(0, age > 1000) { goldBurst(now, cx, cy - w * 0.15f, 30, 420f) }
            }
            Style.ROCKET -> {
                val (rx, ry) = rocketAt(age, cx)
                // Smoke on the launch pad, then fire pouring out of the tail all the way up.
                once(0, true) {
                    repeat(30) { add(Kind.DOT, cx, h - d * 10f, PI + rnd(0f, PI.toFloat()), d * rnd(80f, 300f), d * rnd(10f, 22f),
                        0x99CBD5E1.toInt(), now, life = 1600L, gravity = -0.05f, drag = 1.5f) }
                }
                if (age < 1700) repeat(3) {
                    add(Kind.DOT, rx + rnd(-4f, 4f) * d, ry + d * 34f, PI / 2 + rnd(-0.35f, 0.35f), d * rnd(150f, 420f),
                        d * rnd(4f, 10f), FLAME[Random.nextInt(FLAME.size)], now, life = 550L, gravity = 0.2f, drag = 1.2f)
                }
                once(1, age > 1500) { goldBurst(now, cx, h * 0.18f, 60, 700f) }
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

        if (style == Style.STARS) drawRays(canvas, age, cx, cy)
        if (style == Style.MAGIC) drawGlow(canvas, age, cx, cy, 0xFFA78BFA.toInt())
        if (style == Style.HEARTS) drawBigHeart(canvas, age, cx, cy)
        if (style == Style.RAINBOW) drawRainbow(canvas, age, cx, cy)
        if (style == Style.ROCKET && age < 1800) drawRocket(canvas, age, cx)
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
            val sway = if (b.kind == Kind.BALLOON || b.kind == Kind.BUBBLE || b.kind == Kind.HEART)
                sin(t / 350f + b.twinkle) * d * 18f else 0f
            b.x += b.vx * dt
            b.y += b.vy * dt
            b.angle += b.spin * dt
            val fade = if (t > b.life - 500) (b.life - t) / 500f else 1f
            val sparkle = if (b.kind == Kind.STAR || b.kind == Kind.DOT) 0.65f + 0.35f * sin(t / 70f + b.twinkle) else 1f
            paint.color = b.colour
            paint.alpha = (255 * fade * sparkle).toInt().coerceIn(0, 255)
            canvas.save()
            canvas.translate(b.x + sway, b.y)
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
                Kind.BALLOON -> drawBalloon(canvas, b.size, b.colour, paint.alpha, b.angle + sin(t / 350f + b.twinkle) * 8f)
                Kind.HEART -> { canvas.rotate(b.angle); canvas.scale(b.size, b.size); canvas.drawPath(heartPath, paint) }
                Kind.BUBBLE -> drawBubble(canvas, b.size, b.colour, (b.life - t).toFloat())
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

    /** A soft pulsing glow of [colour] behind the tick. */
    private fun drawGlow(canvas: Canvas, age: Long, cx: Float, cy: Float, colour: Int) {
        val alpha = if (age > 2600) (1f - (age - 2600) / 600f).coerceAtLeast(0f) else (age / 300f).coerceAtMost(1f)
        if (alpha <= 0f) return
        val radius = width * (0.45f + 0.08f * sin(age / 160f))
        val glow = (colour and 0x00FFFFFF) or 0x88000000.toInt()
        rayPaint.shader = android.graphics.RadialGradient(cx, cy, radius, glow, colour and 0x00FFFFFF, Shader.TileMode.CLAMP)
        rayPaint.alpha = (alpha * 255).toInt()
        canvas.drawCircle(cx, cy, radius, rayPaint)
    }

    /** A big heart behind the tick, beating twice a second. */
    private fun drawBigHeart(canvas: Canvas, age: Long, cx: Float, cy: Float) {
        val alpha = if (age > 2600) (1f - (age - 2600) / 600f).coerceAtLeast(0f) else (age / 250f).coerceAtMost(1f)
        if (alpha <= 0f) return
        val phase = (age % 500) / 500f
        val beat = if (phase < 0.15f) phase / 0.15f else if (phase < 0.4f) 1f - (phase - 0.15f) / 0.25f else 0f
        val size = d * 150f * (1f + 0.12f * beat)
        paint.color = 0xFFF43F5E.toInt(); paint.alpha = (150 * alpha).toInt()
        canvas.save(); canvas.translate(cx, cy); canvas.scale(size, size); canvas.drawPath(heartPath, paint); canvas.restore()
    }

    /** A rainbow painting itself from left to right, with a white cloud at each end. */
    private fun drawRainbow(canvas: Canvas, age: Long, cx: Float, cy: Float) {
        val alpha = if (age > 2700) (1f - (age - 2700) / 500f).coerceAtLeast(0f) else 1f
        if (alpha <= 0f) return
        val sweep = 180f * ((age - 100) / 900f).coerceIn(0f, 1f)
        val baseY = cy + width * 0.12f
        val band = d * 9f
        stroke.strokeCap = Paint.Cap.BUTT
        RAINBOW.forEachIndexed { i, colour ->
            val r = width * 0.4f - i * band
            stroke.color = colour; stroke.alpha = (230 * alpha).toInt(); stroke.strokeWidth = band + 1f
            canvas.drawArc(RectF(cx - r, baseY - r, cx + r, baseY + r), 180f, sweep, false, stroke)
        }
        stroke.strokeCap = Paint.Cap.ROUND
        val inner = width * 0.4f - RAINBOW.size * band / 2f
        val clouds = if (sweep >= 180f) listOf(-1f, 1f) else listOf(-1f)
        paint.color = 0xFFFFFFFF.toInt(); paint.alpha = (255 * alpha).toInt()
        for (side in clouds) {
            val x = cx + side * inner
            canvas.drawCircle(x - d * 16f, baseY, d * 13f, paint)
            canvas.drawCircle(x, baseY - d * 8f, d * 18f, paint)
            canvas.drawCircle(x + d * 17f, baseY, d * 12f, paint)
            canvas.drawRect(x - d * 16f, baseY, x + d * 17f, baseY + d * 12f, paint)
        }
    }

    /** Where the rocket's nose is: waiting a moment on the pad, then speeding up and out of the top. */
    private fun rocketAt(age: Long, cx: Float): Pair<Float, Float> {
        val t = ((age - 250) / 1400f).coerceIn(0f, 1f)
        val start = height - d * 70f
        return Pair(cx + sin(age / 90f) * d * 1.5f, start - (start + d * 120f) * t * t)
    }

    /** A white rocket with a red nose, fins and a round window. */
    private fun drawRocket(canvas: Canvas, age: Long, cx: Float) {
        val (x, y) = rocketAt(age, cx)
        val u = d * 2f
        canvas.save()
        canvas.translate(x, y)
        paint.alpha = 255
        paint.color = 0xFFEF4444.toInt()
        shape.reset(); shape.moveTo(-9 * u, 12 * u); shape.lineTo(-14 * u, 20 * u); shape.lineTo(-9 * u, 18 * u); shape.close()
        shape.moveTo(9 * u, 12 * u); shape.lineTo(14 * u, 20 * u); shape.lineTo(9 * u, 18 * u); shape.close()
        canvas.drawPath(shape, paint)                                                // fins
        paint.color = 0xFFF3F4F6.toInt()
        canvas.drawRoundRect(RectF(-7 * u, -6 * u, 7 * u, 17 * u), 5 * u, 5 * u, paint) // body
        paint.color = 0xFFEF4444.toInt()
        shape.reset(); shape.moveTo(-7 * u, -4 * u); shape.quadTo(0f, -18 * u, 7 * u, -4 * u); shape.close()
        canvas.drawPath(shape, paint)                                                // nose
        paint.color = 0xFF60A5FA.toInt(); canvas.drawCircle(0f, 3 * u, 3.2f * u, paint)
        stroke.color = 0xFF94A3B8.toInt(); stroke.alpha = 255; stroke.strokeWidth = u
        canvas.drawCircle(0f, 3 * u, 3.2f * u, stroke)                               // window
        canvas.restore()
    }

    /** A balloon with a shine, a knot and a wavy string. */
    private fun drawBalloon(canvas: Canvas, size: Float, colour: Int, alpha: Int, tilt: Float) {
        canvas.rotate(tilt)
        stroke.color = 0xFFE5E7EB.toInt(); stroke.alpha = alpha / 2; stroke.strokeWidth = d * 1.2f
        shape.reset(); shape.moveTo(0f, size * 0.62f)
        shape.cubicTo(size * 0.2f, size * 0.95f, -size * 0.2f, size * 1.25f, size * 0.05f, size * 1.6f)
        canvas.drawPath(shape, stroke)
        paint.color = colour; paint.alpha = alpha
        canvas.drawOval(RectF(-size * 0.45f, -size * 0.6f, size * 0.45f, size * 0.55f), paint)
        shape.reset(); shape.moveTo(0f, size * 0.5f); shape.lineTo(-size * 0.09f, size * 0.64f); shape.lineTo(size * 0.09f, size * 0.64f)
        shape.close(); canvas.drawPath(shape, paint)
        paint.color = 0xFFFFFFFF.toInt(); paint.alpha = alpha * 2 / 5
        canvas.drawOval(RectF(-size * 0.3f, -size * 0.45f, -size * 0.1f, -size * 0.15f), paint)
    }

    /** A see-through bubble with a coloured rim and a shine; in its last moment it pops into a ring and droplets. */
    private fun drawBubble(canvas: Canvas, size: Float, colour: Int, left: Float) {
        val r = size / 2f
        if (left < 160f) {
            val pop = 1f - left / 160f
            stroke.color = 0xFFFFFFFF.toInt(); stroke.alpha = (200 * (1f - pop)).toInt(); stroke.strokeWidth = d * 1.5f
            canvas.drawCircle(0f, 0f, r * (1f + pop * 0.8f), stroke)
            paint.color = 0xFFFFFFFF.toInt(); paint.alpha = stroke.alpha
            for (k in 0 until 6) {
                val a = k * PI / 3
                canvas.drawCircle((cos(a) * r * (1.2f + pop)).toFloat(), (sin(a) * r * (1.2f + pop)).toFloat(), d * 1.5f, paint)
            }
            return
        }
        paint.color = colour; paint.alpha = 40
        canvas.drawCircle(0f, 0f, r, paint)
        stroke.color = colour; stroke.alpha = 190; stroke.strokeWidth = d * 1.6f
        canvas.drawCircle(0f, 0f, r, stroke)
        stroke.color = 0xFFFFFFFF.toInt(); stroke.alpha = 210; stroke.strokeWidth = d * 2f
        canvas.drawArc(RectF(-r * 0.65f, -r * 0.65f, r * 0.65f, r * 0.65f), 200f, 60f, false, stroke)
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

/**
 * How worn a reminder card looks after [days] on Dad's screen: one more crack each day, grubby from day 4, chipped
 * corners from day 6, fully worn at [MAX_DAYS]. [seed] keeps a reminder's cracks the same from day to day, so each
 * day adds one and the old ones stay put. [onColour]: the card is brightly coloured (reminders 1 and 2, mission
 * critical), so its cracks are dark with a light edge; on the dark cards they are black with a lighter edge.
 * Drawn over the card, as its foreground.
 */
class Wear(
    days: Int, private val seed: Int, private val radius: Float, private val density: Float, private val onColour: Boolean,
) : Drawable() {
    companion object { const val MAX_DAYS = 10 }

    private val days = days.coerceIn(0, MAX_DAYS)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        color = if (onColour) 0x990D0E11.toInt() else 0xF2000000.toInt(); strokeWidth = 2.2f * density
    }
    private val glint = Paint(shade).apply {
        color = if (onColour) 0x80FFFFFF.toInt() else 0x61FFFFFF; strokeWidth = 1f * density
    }
    private val chip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.bg }  // the screen shows through
    private val grime = Paint().apply { color = Color.BLACK }
    private val clip = Path()
    private val cracks = Path()
    private val chips = Path()
    private var built = android.graphics.Rect()

    val isWorn: Boolean get() = days > 0

    /** Works out the cracks for this card's size: each starts at an edge and zigzags inwards, some with a branch. */
    private fun build(w: Float, h: Float) {
        cracks.reset(); chips.reset()
        for (k in 0 until days) {
            val random = Random(seed * 977 + k * 131)
            val edge = random.nextInt(4)
            val along = 0.1f + random.nextFloat() * 0.8f
            var x = when (edge) { 1 -> w; 3 -> 0f; else -> along * w }
            var y = when (edge) { 0 -> 0f; 2 -> h; else -> along * h }
            var a = when (edge) { 0 -> PI / 2; 1 -> PI; 2 -> -PI / 2; else -> 0.0 } + (random.nextDouble() - 0.5) * 1.6
            cracks.moveTo(x, y)
            val steps = 4 + random.nextInt(3)
            for (i in 0 until steps) {
                a += (random.nextDouble() - 0.5) * 1.0
                val step = (10f + random.nextFloat() * 14f) * density
                x += (cos(a) * step).toFloat(); y += (sin(a) * step).toFloat()
                cracks.lineTo(x, y)
                if (i == 1 && random.nextFloat() < 0.35f + days * 0.05f) {
                    val b = a + if (random.nextBoolean()) 0.9 else -0.9
                    cracks.rLineTo((cos(b) * 12 * density).toFloat(), (sin(b) * 12 * density).toFloat())
                    cracks.moveTo(x, y)
                }
            }
        }
        // Chipped corners: little pieces missing, showing the screen behind.
        val corners = listOf(floatArrayOf(0f, 0f, 1f, 1f), floatArrayOf(w, 0f, -1f, 1f), floatArrayOf(w, h, -1f, -1f), floatArrayOf(0f, h, 1f, -1f))
        for (c in 0 until (days - 5).coerceIn(0, 4)) {
            val (cx, cy, sx, sy) = corners[Math.floorMod(seed + c * 3, 4)].toList()
            val size = (radius * 0.9f + c * 3 * density)
            chips.moveTo(cx, cy + sy * (size + 10 * density))
            chips.lineTo(cx + sx * (size + 4 * density), cy)
            chips.lineTo(cx + sx * (size * 0.55f), cy + sy * (size * 0.45f))
            chips.lineTo(cx + sx * (size * 0.3f), cy + sy * (size * 0.8f))
            chips.close()
        }
    }

    override fun draw(canvas: Canvas) {
        if (days == 0) return
        val b = bounds
        if (b != built) { build(b.width().toFloat(), b.height().toFloat()); built = android.graphics.Rect(b) }
        clip.reset()
        clip.addRoundRect(RectF(b), radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        if (days >= 4) {
            grime.alpha = ((days - 3) * 9).coerceAtMost(70)
            canvas.drawRect(0f, 0f, b.width().toFloat(), b.height().toFloat(), grime)
        }
        canvas.drawPath(chips, chip)
        canvas.drawPath(chips, glint)
        canvas.drawPath(cracks, shade)
        canvas.save()
        canvas.translate(0.6f * density, 0.9f * density)
        canvas.drawPath(cracks, glint)
        canvas.restore()
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
