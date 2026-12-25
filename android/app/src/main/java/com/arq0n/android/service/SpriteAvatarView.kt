package com.arq0n.android.service

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.animation.OvershootInterpolator
import com.arq0n.android.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Hardware-accelerated sprite-sheet view rendering the animated chibi `ar0x` ARQ0N companion:
 * - Zero per-frame bitmap/Rect allocation (`srcRect` & `dstRect` reused)
 * - Per-state FPS scheduling (`Handler.postDelayed`) so idle uses minimal battery
 * - Spring squash-and-stretch bounce on tap & corner peek-in
 * - Floating purple 4-point star + blossom sparkle particle burst on tap/completion
 * - Automatic horizontal mirroring when docked on the left edge so it faces inward
 * - Graceful geometric star fallback if sprite sheet decoding ever fails
 */
class SpriteAvatarView(
    context: Context,
    private val config: SpriteAvatarConfig = loadBundledConfig(context),
) : View(context) {

    private data class Particle(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var size: Float,
        var alpha: Float,
        var ageMs: Float,
        var lifeMs: Float,
        var color: Int,
        var isStar: Boolean,
    )

    companion object {
        fun loadBundledConfig(context: Context): SpriteAvatarConfig {
            val raw = runCatching {
                context.resources.openRawResource(R.raw.arq0n_avatar_config)
                    .bufferedReader()
                    .use { it.readText() }
            }.getOrNull()
            return if (raw.isNullOrBlank()) SpriteAvatarConfig.default() else SpriteAvatarConfig.parse(raw)
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var sheet: Bitmap? = null
    private var currentStateName: String = SpriteAvatarConfig.STATE_IDLE
    private var currentSpec: SpriteAnimationSpec = config.specFor(currentStateName)
    private var frameIndex: Int = 0
    private var running: Boolean = false
    private var mirrorX: Boolean = false
    private var useCuteAlt: Boolean = false

    private var bounceScaleX: Float = 1f
    private var bounceScaleY: Float = 1f
    private var bounceAnimator: ValueAnimator? = null
    private var glowColor: Int = Color.parseColor(config.accentColor)
    private var glowAlpha: Int = 62

    private val particles = ArrayList<Particle>(24)
    private var lastParticleTickMs: Long = 0L

    private val srcRect = Rect()
    private val dstRect = RectF()
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val fallbackPath = Path()
    private val starPath = Path()

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            advanceFrame()
            invalidate()
            val nextDelay = config.frameDelayMs(currentSpec).coerceAtLeast(33L)
            handler.postDelayed(this, nextDelay)
        }
    }

    private val particleRunnable = object : Runnable {
        override fun run() {
            if (!running || particles.isEmpty()) return
            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastParticleTickMs).coerceIn(1L, 64L)) / 1000f
            lastParticleTickMs = now
            val it = particles.iterator()
            while (it.hasNext()) {
                val p = it.next()
                p.ageMs += dt * 1000f
                if (p.ageMs >= p.lifeMs) {
                    it.remove()
                } else {
                    p.x += p.vx * dt
                    p.y += p.vy * dt
                    p.vy += 42f * dt // gentle floaty gravity
                    p.alpha = (1f - (p.ageMs / p.lifeMs)).coerceIn(0f, 1f)
                }
            }
            invalidate()
            if (particles.isNotEmpty()) {
                handler.postDelayed(this, 24L)
            }
        }
    }

    init {
        isClickable = false
        isFocusable = false
        loadSpriteSheet()
        applyGlowForState(currentStateName)
    }

    private fun loadSpriteSheet() {
        sheet = runCatching {
            val resId = resources.getIdentifier(config.spriteResource, "drawable", context.packageName)
                .takeIf { it != 0 } ?: R.drawable.arq0n_avatar_sheet
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeResource(resources, resId, opts)
        }.getOrNull()
    }

    fun setMirrorHorizontal(mirror: Boolean) {
        if (mirrorX != mirror) {
            mirrorX = mirror
            invalidate()
        }
    }

    fun setState(stateName: String, forceRestart: Boolean = false) {
        if (!forceRestart && currentStateName == stateName) return
        currentStateName = stateName
        currentSpec = config.specFor(stateName)
        frameIndex = 0
        applyGlowForState(stateName)
        if (stateName == SpriteAvatarConfig.STATE_COMPLETED) {
            spawnBurst(count = 12, celebration = true)
            triggerSpringPop(scalePeakX = 0.90f, scalePeakY = 1.14f)
        } else if (stateName == SpriteAvatarConfig.STATE_PEEK_IN) {
            spawnBurst(count = 6, celebration = false)
            triggerSpringPop(scalePeakX = 0.86f, scalePeakY = 1.16f)
        }
        if (running) {
            handler.removeCallbacks(frameRunnable)
            handler.post(frameRunnable)
        } else {
            invalidate()
        }
    }

    /** Plays alternating cute tap reaction + spring squash/stretch + sparkle/petal burst. */
    fun playCuteTapReaction() {
        useCuteAlt = !useCuteAlt
        val state = if (useCuteAlt) {
            SpriteAvatarConfig.STATE_TAP_CUTE_1
        } else {
            SpriteAvatarConfig.STATE_TAP_CUTE_2
        }
        setState(state, forceRestart = true)
        triggerSpringPop(scalePeakX = 1.18f, scalePeakY = 0.84f)
        spawnBurst(count = 10, celebration = false)
    }

    private fun triggerSpringPop(scalePeakX: Float, scalePeakY: Float) {
        bounceAnimator?.cancel()
        bounceAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 360L
            interpolator = OvershootInterpolator(2.4f)
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                // Start squashed/stretched at t=0, spring cleanly back to 1.0
                bounceScaleX = scalePeakX + (1f - scalePeakX) * t
                bounceScaleY = scalePeakY + (1f - scalePeakY) * t
                invalidate()
            }
            start()
        }
    }

    private fun spawnBurst(count: Int, celebration: Boolean) {
        val cx = width.takeIf { it > 0 }?.div(2f) ?: (96f * resources.displayMetrics.density * 0.45f)
        val cy = height.takeIf { it > 0 }?.times(0.42f) ?: (70f * resources.displayMetrics.density * 0.45f)
        val palette = if (celebration) {
            intArrayOf(
                Color.parseColor("#E9D5FF"),
                Color.parseColor("#E5A024"),
                Color.parseColor("#A7F3D0"),
                Color.parseColor("#A78BFA"),
            )
        } else {
            intArrayOf(
                Color.parseColor("#F5D0FE"),
                Color.parseColor("#D8B4FE"),
                Color.parseColor("#A78BFA"),
                Color.parseColor("#FBCFE8"),
            )
        }
        val density = resources.displayMetrics.density
        repeat(count) { i ->
            val angle = ((i.toFloat() / count) * 2.0 * PI) + (Random.nextFloat() - 0.5f) * 0.5
            val speed = (38f + Random.nextFloat() * 58f) * density
            particles.add(
                Particle(
                    x = cx + (Random.nextFloat() - 0.5f) * 16f * density,
                    y = cy + (Random.nextFloat() - 0.5f) * 12f * density,
                    vx = (cos(angle) * speed).toFloat(),
                    vy = (sin(angle) * speed - 36f * density).toFloat(),
                    size = (3.5f + Random.nextFloat() * 4.5f) * density,
                    alpha = 1f,
                    ageMs = 0f,
                    lifeMs = 560f + Random.nextFloat() * 280f,
                    color = palette[i % palette.size],
                    isStar = i % 3 != 0,
                ),
            )
        }
        lastParticleTickMs = SystemClock.uptimeMillis()
        handler.removeCallbacks(particleRunnable)
        handler.post(particleRunnable)
    }

    private fun applyGlowForState(stateName: String) {
        when (stateName) {
            SpriteAvatarConfig.STATE_AWAITING_CONFIRM -> {
                glowColor = Color.parseColor(config.confirmColor)
                glowAlpha = 98
            }
            SpriteAvatarConfig.STATE_COMPLETED -> {
                glowColor = Color.parseColor("#34D399")
                glowAlpha = 90
            }
            SpriteAvatarConfig.STATE_FAILED, SpriteAvatarConfig.STATE_TUCK_OUT -> {
                glowColor = Color.parseColor("#EF4444")
                glowAlpha = 70
            }
            SpriteAvatarConfig.STATE_LISTENING -> {
                glowColor = Color.parseColor("#C084FC")
                glowAlpha = 104
            }
            SpriteAvatarConfig.STATE_EXECUTING -> {
                glowColor = Color.parseColor("#A78BFA")
                glowAlpha = 92
            }
            else -> {
                glowColor = Color.parseColor(config.accentColor)
                glowAlpha = 54
            }
        }
    }

    private fun advanceFrame() {
        val next = frameIndex + 1
        if (next < currentSpec.frames) {
            frameIndex = next
        } else if (currentSpec.loop) {
            frameIndex = 0
        } else {
            val nextState = currentSpec.next
            if (nextState != null) {
                currentStateName = nextState
                currentSpec = config.specFor(nextState)
                frameIndex = 0
                applyGlowForState(nextState)
            } else {
                frameIndex = (currentSpec.frames - 1).coerceAtLeast(0)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        handler.removeCallbacks(frameRunnable)
        handler.post(frameRunnable)
    }

    override fun onDetachedFromWindow() {
        running = false
        handler.removeCallbacks(frameRunnable)
        handler.removeCallbacks(particleRunnable)
        bounceAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    fun release() {
        running = false
        handler.removeCallbacksAndMessages(null)
        bounceAnimator?.cancel()
        sheet?.let {
            if (!it.isRecycled) it.recycle()
        }
        sheet = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w * 0.5f
        val cy = h * 0.54f
        val auraRadius = minOf(w, h) * 0.36f

        // Soft ambient state aura behind the chibi
        glowPaint.color = Color.argb(glowAlpha, Color.red(glowColor), Color.green(glowColor), Color.blue(glowColor))
        canvas.drawCircle(cx, cy, auraRadius, glowPaint)

        // Draw sprite frame with spring squash/stretch anchored near bottom center
        val bmp = sheet
        canvas.save()
        canvas.scale(
            if (mirrorX) -bounceScaleX else bounceScaleX,
            bounceScaleY,
            cx,
            h * 0.90f,
        )
        if (bmp != null && !bmp.isRecycled) {
            val cell = config.cellFor(currentSpec, frameIndex)
            srcRect.set(cell.left, cell.top, cell.right, cell.bottom)
            val pad = minOf(w, h) * 0.04f
            val side = minOf(w, h) - pad * 2f
            val left = (w - side) * 0.5f
            val top = (h - side) * 0.5f
            dstRect.set(left, top, left + side, top + side)
            canvas.drawBitmap(bmp, srcRect, dstRect, bitmapPaint)
        } else {
            drawFallbackStarAvatar(canvas, cx, cy, minOf(w, h) * 0.30f)
        }
        canvas.restore()

        // Draw floating sparkle & blossom particles on top
        for (p in particles) {
            val a = (p.alpha * 255f).toInt().coerceIn(0, 255)
            particlePaint.color = Color.argb(a, Color.red(p.color), Color.green(p.color), Color.blue(p.color))
            if (p.isStar) {
                buildFourPointStar(starPath, p.x, p.y, p.size)
                canvas.drawPath(starPath, particlePaint)
            } else {
                canvas.drawCircle(p.x, p.y, p.size * 0.55f, particlePaint)
            }
        }
    }

    private fun drawFallbackStarAvatar(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        particlePaint.color = Color.parseColor("#111315")
        canvas.drawCircle(cx, cy, r, particlePaint)
        particlePaint.color = Color.parseColor("#C084FC")
        buildFourPointStar(fallbackPath, cx, cy, r * 0.56f)
        canvas.drawPath(fallbackPath, particlePaint)
    }

    private fun buildFourPointStar(path: Path, cx: Float, cy: Float, r: Float) {
        val inner = r * 0.24f
        path.reset()
        path.moveTo(cx, cy - r)
        path.lineTo(cx + inner, cy - inner)
        path.lineTo(cx + r, cy)
        path.lineTo(cx + inner, cy + inner)
        path.lineTo(cx, cy + r)
        path.lineTo(cx - inner, cy + inner)
        path.lineTo(cx - r, cy)
        path.lineTo(cx - inner, cy - inner)
        path.close()
    }
}
