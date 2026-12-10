package com.intrudex.ktmops

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import kotlin.math.*
import kotlin.random.Random

// === УТИЛИТЫ ПЛАВНЫХ АНИМАЦИЙ ===
object UiMotion {
    fun enterStagger(view: View, index: Int, config: UiConfig) {
        if (!config.animationsEnabled) {
            view.alpha = 1f
            view.translationY = 0f
            view.scaleX = 1f
            view.scaleY = 1f
            return
        }
        val speedMul = 100f / config.animationSpeed.coerceIn(40, 180)
        val duration = (340f * speedMul).toLong().coerceIn(140L, 650L)
        val delay = (index * 42f * speedMul).toLong().coerceAtMost(360L)

        view.alpha = 0f
        view.translationY = view.resources.displayMetrics.density * 18f
        view.scaleX = 0.97f
        view.scaleY = 0.97f
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setStartDelay(delay)
            .setDuration(duration)
            .setInterpolator(DecelerateInterpolator(1.7f))
            .start()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachPressBounce(view: View, config: UiConfig) {
        if (!config.animationsEnabled) return
        val speedMul = 100f / config.animationSpeed.coerceIn(40, 180)
        val downDur = (90f * speedMul).toLong().coerceIn(45L, 160L)
        val upDur = (180f * speedMul).toLong().coerceIn(90L, 300L)

        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .scaleX(0.965f)
                        .scaleY(0.965f)
                        .setDuration(downDur)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(upDur)
                        .setInterpolator(OvershootInterpolator(1.3f))
                        .start()
                }
            }
            false
        }
    }
}

// === ОТРИСОВКА СНЕЖНЫХ ШАПОК НА БЛОКАХ (ДЛЯ ПРИЛОЖЕНИЯ И ВИДЖЕТА) ===
object SnowDrawer {
    fun drawSnowCap(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        scaleUnit: Float,
        seed: Int = 1
    ) {
        val w = rect.width()
        if (w <= 10f) return

        val maxThickness = (9.5f * scaleUnit).coerceAtMost(rect.height() * 0.28f)
        val clipPath = Path().apply {
            addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)
        }

        canvas.save()
        canvas.clipPath(clipPath)

        val steps = (w / (18f * scaleUnit)).toInt().coerceIn(8, 28)
        val stepW = w / steps
        val phaseShift = (seed * 1.37f)

        val snowPath = Path().apply {
            moveTo(rect.left - 2f, rect.top - 2f)
            lineTo(rect.right + 2f, rect.top - 2f)
            lineTo(rect.right + 2f, rect.top + maxThickness * 0.55f)

            for (i in steps downTo 1) {
                val x2 = rect.left + i * stepW
                val x1 = rect.left + (i - 1) * stepW
                val midX = (x1 + x2) / 2f

                val edgeFactor = minOf(
                    1f,
                    minOf(i.toFloat() / 2.2f, (steps - i + 1).toFloat() / 2.2f)
                ).coerceIn(0.45f, 1f)

                val wave1 = sin(i * 0.85 + phaseShift).toFloat() * 0.34f
                val wave2 = cos(i * 1.9 + phaseShift * 0.7).toFloat() * 0.18f
                val depth = maxThickness * (0.62f + wave1 + wave2).coerceIn(0.28f, 1.15f) * edgeFactor

                val ctrlDepth = maxThickness * (0.78f + sin(i * 1.1 + phaseShift).toFloat() * 0.30f) * edgeFactor
                quadTo(midX, rect.top + ctrlDepth, x1, rect.top + depth)
            }
            close()
        }

        // Мягкая ледяная тень под сугробом
        canvas.save()
        canvas.translate(0f, 1.8f * scaleUnit)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(65, 125, 190, 245)
        }
        canvas.drawPath(snowPath, shadowPaint)
        canvas.restore()

        // Основной объём снега с лёгким голубым оттенком снизу
        val snowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, rect.top, 0f, rect.top + maxThickness * 1.15f,
                intArrayOf(
                    Color.argb(245, 255, 255, 255),
                    Color.argb(232, 236, 246, 255),
                    Color.argb(195, 205, 228, 250)
                ),
                floatArrayOf(0f, 0.65f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(snowPath, snowPaint)

        // Несколько мелких сугробиков-капель на кромке
        val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(165, 255, 255, 255)
        }
        for (i in 1 until steps step 3) {
            val cx = rect.left + i * stepW
            val cy = rect.top + maxThickness * 0.25f
            canvas.drawCircle(cx, cy, 1.4f * scaleUnit, highlightPaint)
        }

        canvas.restore()
    }
}

// === КАРТОЧКА СО СНЕЖНОЙ ШАПКОЙ И НАСТРАИВАЕМОЙ ПРОЗРАЧНОСТЬЮ ===
class SnowCardLayout(context: Context) : FrameLayout(context) {
    private var snowEnabled = false
    private var cornerRadiusPx = 0f
    private var snowSeed = 1
    private val rect = RectF()

    init {
        setWillNotDraw(false)
    }

    fun configureCard(
        fillColor: Int,
        alphaPercent: Int,
        borderColor: Int,
        borderWidthDp: Int,
        cornerRadiusDp: Int,
        snowOnTop: Boolean,
        seed: Int = 1
    ) {
        val density = resources.displayMetrics.density
        cornerRadiusPx = cornerRadiusDp * density
        snowEnabled = snowOnTop
        snowSeed = seed

        val alphaInt = ((alphaPercent / 100f) * 255f).toInt().coerceIn(20, 255)
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = cornerRadiusPx
            setColor(ThemePrefs.withAlpha(fillColor, alphaInt))
            if (borderWidthDp > 0) {
                setStroke((borderWidthDp * density).toInt().coerceAtLeast(1), borderColor)
            }
        }
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (snowEnabled && width > 0 && height > 0) {
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            SnowDrawer.drawSnowCap(canvas, rect, cornerRadiusPx, resources.displayMetrics.density, snowSeed)
        }
    }
}

// === 60 FPS ДИНАМИЧЕСКИЙ ФОН ПРИЛОЖЕНИЯ ===
class DynamicBackgroundView(context: Context) : View(context) {
    private var config: UiConfig = ThemePrefs.load(context)
    private var colors: ThemeColors = ThemePrefs.colorsFor(config)
    private var bgBitmap: Bitmap? = null
    private var loadedPhotoTimestamp: Long = -1L

    private var phase = 0f
    private var lastFrameNanos = 0L
    private var isActive = false

    private val paint1 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paint2 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paint3 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val photoMatrix = Matrix()

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!isActive || !isAttachedToWindow) return
            if (config.appBgMode == BgMode.AURORA && config.animationsEnabled) {
                val now = System.nanoTime()
                val dt = if (lastFrameNanos == 0L) 0.016f else ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.06f)
                lastFrameNanos = now
                phase += dt * 0.45f * (config.auroraSpeed / 100f)
                invalidate()
                postOnAnimation(this)
            }
        }
    }

    fun applyConfig(newConfig: UiConfig) {
        config = newConfig
        colors = ThemePrefs.colorsFor(newConfig)

        if (newConfig.appBgMode == BgMode.PHOTO) {
            val file = java.io.File(context.filesDir, ThemePrefs.FILE_APP_BG)
            val ts = if (file.exists()) file.lastModified() else -1L
            if (ts != loadedPhotoTimestamp) {
                bgBitmap?.recycle()
                bgBitmap = ThemePrefs.loadImageBitmap(context, ThemePrefs.FILE_APP_BG, maxDim = 1440)
                loadedPhotoTimestamp = ts
            }
        }
        invalidate()
        restartLoopIfNeeded()
    }

    fun setActive(active: Boolean) {
        isActive = active
        lastFrameNanos = 0L
        removeCallbacks(frameRunnable)
        restartLoopIfNeeded()
    }

    private fun restartLoopIfNeeded() {
        removeCallbacks(frameRunnable)
        if (isActive && isAttachedToWindow && config.appBgMode == BgMode.AURORA && config.animationsEnabled) {
            lastFrameNanos = System.nanoTime()
            postOnAnimation(frameRunnable)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        restartLoopIfNeeded()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(frameRunnable)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)

        canvas.drawColor(colors.bg)

        when (config.appBgMode) {
            BgMode.SOLID -> Unit

            BgMode.PHOTO -> {
                val bmp = bgBitmap
                if (bmp != null && !bmp.isRecycled) {
                    val scale = maxOf(w / bmp.width.toFloat(), h / bmp.height.toFloat())
                    val dx = (w - bmp.width * scale) / 2f
                    val dy = (h - bmp.height * scale) / 2f
                    photoMatrix.reset()
                    photoMatrix.postScale(scale, scale)
                    photoMatrix.postTranslate(dx, dy)
                    canvas.drawBitmap(bmp, photoMatrix, photoPaint)

                    val dimAlpha = ((config.appPhotoDim / 100f) * 255f).toInt().coerceIn(0, 235)
                    canvas.drawColor(Color.argb(dimAlpha, Color.red(colors.bg), Color.green(colors.bg), Color.blue(colors.bg)))
                }
            }

            BgMode.GRADIENT -> {
                val c1 = ThemePrefs.parseColorSafe(config.auroraColor1)
                val c2 = ThemePrefs.parseColorSafe(config.auroraColor2)
                val c3 = ThemePrefs.parseColorSafe(config.auroraColor3)
                val alphaFactor = (config.auroraIntensity / 100f).coerceIn(0.15f, 1f)
                val rad = Math.toRadians(config.gradientAngle.toDouble())
                val dx = cos(rad).toFloat() * w * 0.6f
                val dy = sin(rad).toFloat() * h * 0.6f
                val cx = w / 2f
                val cy = h / 2f
                gradPaint.shader = LinearGradient(
                    cx - dx, cy - dy, cx + dx, cy + dy,
                    intArrayOf(
                        ThemePrefs.withAlpha(c1, (130 * alphaFactor).toInt()),
                        ThemePrefs.withAlpha(c2, (110 * alphaFactor).toInt()),
                        ThemePrefs.withAlpha(c3, (95 * alphaFactor).toInt())
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, gradPaint)
            }

            BgMode.AURORA -> {
                val c1 = ThemePrefs.parseColorSafe(config.auroraColor1)
                val c2 = ThemePrefs.parseColorSafe(config.auroraColor2)
                val c3 = ThemePrefs.parseColorSafe(config.auroraColor3)
                val intensity = (config.auroraIntensity / 100f).coerceIn(0.15f, 1f)
                val baseAlpha = if (colors.isLight) 115f else 155f

                val cx1 = w * (0.20f + 0.22f * cos(phase))
                val cy1 = h * (0.14f + 0.12f * sin(phase * 0.8f))
                paint1.shader = RadialGradient(
                    cx1, cy1, w * 0.88f,
                    ThemePrefs.withAlpha(c1, (baseAlpha * intensity).toInt()),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, paint1)

                val cx2 = w * (0.82f + 0.18f * sin(phase * 0.72f + 0.8f))
                val cy2 = h * (0.64f + 0.16f * cos(phase * 0.88f))
                paint2.shader = RadialGradient(
                    cx2, cy2, w * 0.84f,
                    ThemePrefs.withAlpha(c2, (baseAlpha * 0.88f * intensity).toInt()),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, paint2)

                val cx3 = w * (0.48f + 0.20f * cos(phase * 0.55f + 2.1f))
                val cy3 = h * (0.40f + 0.18f * sin(phase * 0.62f + 1.2f))
                paint3.shader = RadialGradient(
                    cx3, cy3, w * 0.70f,
                    ThemePrefs.withAlpha(c3, (baseAlpha * 0.65f * intensity).toInt()),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, paint3)
            }
        }
    }
}

// === 60 FPS ДВИЖОК ЧАСТИЦ (СНЕГ, ЗВЁЗДЫ, КОНФЕТТИ, САКУРА, ДОЖДЬ, ИСКРЫ) ===
class ParticleOverlayView(context: Context) : View(context) {
    private data class Particle(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var size: Float,
        var alpha: Float,
        var phase: Float,
        var rot: Float,
        var vRot: Float,
        var color: Int,
        var variant: Int
    )

    private var config: UiConfig = ThemePrefs.load(context)
    private var colors: ThemeColors = ThemePrefs.colorsFor(config)
    private val particles = mutableListOf<Particle>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val petalPath = Path()

    private var isActive = false
    private var lastFrameNanos = 0L
    private var lastW = 0
    private var lastH = 0

    private val confettiColors = intArrayOf(
        Color.parseColor("#EF4444"),
        Color.parseColor("#F59E0B"),
        Color.parseColor("#10B981"),
        Color.parseColor("#38BDF8"),
        Color.parseColor("#EC4899"),
        Color.parseColor("#A855F7")
    )

    private val sakuraColors = intArrayOf(
        Color.parseColor("#FBCFE8"),
        Color.parseColor("#F9A8D4"),
        Color.parseColor("#F472B6"),
        Color.parseColor("#FCE7F3")
    )

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!isActive || !isAttachedToWindow) return
            if (config.particleMode == ParticleMode.NONE || !config.animationsEnabled) return

            val now = System.nanoTime()
            val dt = if (lastFrameNanos == 0L) 0.016f else ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
            lastFrameNanos = now

            stepPhysics(dt)
            invalidate()
            postOnAnimation(this)
        }
    }

    init {
        isClickable = false
        isFocusable = false
    }

    fun applyConfig(newConfig: UiConfig) {
        val needRebuild = config.particleMode != newConfig.particleMode ||
            config.particleCount != newConfig.particleCount ||
            config.particleSize != newConfig.particleSize
        config = newConfig
        colors = ThemePrefs.colorsFor(newConfig)

        if (config.particleMode == ParticleMode.NONE || !config.animationsEnabled) {
            visibility = GONE
            removeCallbacks(frameRunnable)
            return
        }
        visibility = VISIBLE
        if (needRebuild && width > 0 && height > 0) {
            initParticles(width, height)
        }
        restartLoopIfNeeded()
    }

    fun setActive(active: Boolean) {
        isActive = active
        lastFrameNanos = 0L
        removeCallbacks(frameRunnable)
        restartLoopIfNeeded()
    }

    private fun restartLoopIfNeeded() {
        removeCallbacks(frameRunnable)
        if (isActive && isAttachedToWindow && config.particleMode != ParticleMode.NONE && config.animationsEnabled) {
            lastFrameNanos = System.nanoTime()
            postOnAnimation(frameRunnable)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && (w != lastW || h != lastH)) {
            lastW = w
            lastH = h
            initParticles(w, h)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        restartLoopIfNeeded()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(frameRunnable)
    }

    private fun initParticles(w: Int, h: Int) {
        particles.clear()
        val count = config.particleCount
        for (i in 0 until count) {
            particles.add(spawnParticle(w.toFloat(), h.toFloat(), randomY = true))
        }
    }

    private fun spawnParticle(w: Float, h: Float, randomY: Boolean): Particle {
        val d = resources.displayMetrics.density
        val sizeMul = (config.particleSize / 100f) * d
        val mode = config.particleMode

        val x = Random.nextFloat() * w
        val y = if (randomY) Random.nextFloat() * h else when (mode) {
            ParticleMode.FIREFLIES -> h + Random.nextFloat() * 40f * d
            ParticleMode.STARS -> Random.nextFloat() * h
            else -> -Random.nextFloat() * 45f * d
        }

        return when (mode) {
            ParticleMode.SNOW -> Particle(
                x = x, y = y,
                vx = (Random.nextFloat() - 0.5f) * 18f * d,
                vy = (22f + Random.nextFloat() * 46f) * d,
                size = (1.8f + Random.nextFloat() * 3.8f) * sizeMul,
                alpha = 0.45f + Random.nextFloat() * 0.50f,
                phase = Random.nextFloat() * 6.28f,
                rot = Random.nextFloat() * 360f,
                vRot = (Random.nextFloat() - 0.5f) * 45f,
                color = if (colors.isLight) Color.parseColor("#60A5FA") else Color.WHITE,
                variant = if (Random.nextFloat() > 0.72f) 1 else 0
            )
            ParticleMode.STARS -> Particle(
                x = x, y = y,
                vx = (Random.nextFloat() - 0.5f) * 4f * d,
                vy = (Random.nextFloat() - 0.5f) * 4f * d,
                size = (1.5f + Random.nextFloat() * 3.2f) * sizeMul,
                alpha = 0.25f + Random.nextFloat() * 0.75f,
                phase = Random.nextFloat() * 6.28f,
                rot = 0f, vRot = 0f,
                color = if (Random.nextFloat() > 0.35f) Color.parseColor("#FEF3C7") else colors.accent,
                variant = if (Random.nextFloat() > 0.55f) 1 else 0
            )
            ParticleMode.CONFETTI -> Particle(
                x = x, y = y,
                vx = (Random.nextFloat() - 0.5f) * 32f * d,
                vy = (45f + Random.nextFloat() * 75f) * d,
                size = (3.2f + Random.nextFloat() * 3.6f) * sizeMul,
                alpha = 0.85f,
                phase = Random.nextFloat() * 6.28f,
                rot = Random.nextFloat() * 360f,
                vRot = (Random.nextFloat() - 0.5f) * 260f,
                color = confettiColors[Random.nextInt(confettiColors.size)],
                variant = Random.nextInt(2)
            )
            ParticleMode.SAKURA -> Particle(
                x = x, y = y,
                vx = (14f + Random.nextFloat() * 26f) * d,
                vy = (28f + Random.nextFloat() * 44f) * d,
                size = (4.2f + Random.nextFloat() * 4.2f) * sizeMul,
                alpha = 0.60f + Random.nextFloat() * 0.35f,
                phase = Random.nextFloat() * 6.28f,
                rot = Random.nextFloat() * 360f,
                vRot = (Random.nextFloat() - 0.5f) * 110f,
                color = sakuraColors[Random.nextInt(sakuraColors.size)],
                variant = 0
            )
            ParticleMode.RAIN -> Particle(
                x = x, y = y,
                vx = -35f * d,
                vy = (280f + Random.nextFloat() * 200f) * d,
                size = (8f + Random.nextFloat() * 10f) * sizeMul,
                alpha = 0.25f + Random.nextFloat() * 0.35f,
                phase = 0f, rot = 0f, vRot = 0f,
                color = if (colors.isLight) Color.parseColor("#3B82F6") else Color.parseColor("#BAE6FD"),
                variant = 0
            )
            ParticleMode.FIREFLIES -> Particle(
                x = x, y = y,
                vx = (Random.nextFloat() - 0.5f) * 22f * d,
                vy = -(16f + Random.nextFloat() * 36f) * d,
                size = (2.4f + Random.nextFloat() * 3.8f) * sizeMul,
                alpha = 0.40f + Random.nextFloat() * 0.55f,
                phase = Random.nextFloat() * 6.28f,
                rot = 0f, vRot = 0f,
                color = if (Random.nextFloat() > 0.45f) colors.accent else Color.parseColor("#FDE68A"),
                variant = 0
            )
            ParticleMode.NONE -> Particle(0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, Color.WHITE, 0)
        }
    }

    private fun stepPhysics(dt: Float) {
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val speedMul = config.particleSpeed / 100f
        val d = resources.displayMetrics.density
        val mode = config.particleMode

        for (p in particles) {
            p.phase += dt * 2.1f * speedMul
            p.rot += p.vRot * dt * speedMul

            when (mode) {
                ParticleMode.SNOW, ParticleMode.SAKURA -> {
                    p.x += (p.vx + sin(p.phase) * 16f * d) * dt * speedMul
                    p.y += p.vy * dt * speedMul
                    if (p.y > h + 24f * d) {
                        p.y = -18f * d
                        p.x = Random.nextFloat() * w
                    }
                    if (p.x > w + 24f * d) p.x = -20f * d
                    if (p.x < -24f * d) p.x = w + 20f * d
                }
                ParticleMode.CONFETTI -> {
                    p.x += (p.vx + cos(p.phase * 1.4f) * 22f * d) * dt * speedMul
                    p.y += p.vy * dt * speedMul
                    if (p.y > h + 24f * d) {
                        p.y = -20f * d
                        p.x = Random.nextFloat() * w
                    }
                }
                ParticleMode.RAIN -> {
                    p.x += p.vx * dt * speedMul
                    p.y += p.vy * dt * speedMul
                    if (p.y > h + 30f * d || p.x < -30f * d) {
                        p.y = -Random.nextFloat() * 60f * d
                        p.x = Random.nextFloat() * (w + 90f * d)
                    }
                }
                ParticleMode.FIREFLIES -> {
                    p.x += (p.vx + sin(p.phase * 0.9f) * 18f * d) * dt * speedMul
                    p.y += p.vy * dt * speedMul
                    if (p.y < -25f * d) {
                        p.y = h + 20f * d
                        p.x = Random.nextFloat() * w
                    }
                    if (p.x > w + 20f * d) p.x = -16f * d
                    if (p.x < -20f * d) p.x = w + 16f * d
                }
                ParticleMode.STARS -> {
                    p.x += p.vx * dt * speedMul
                    p.y += p.vy * dt * speedMul
                    if (p.x < 0f) p.x = w
                    if (p.x > w) p.x = 0f
                    if (p.y < 0f) p.y = h
                    if (p.y > h) p.y = 0f
                }
                ParticleMode.NONE -> Unit
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val mode = config.particleMode
        if (mode == ParticleMode.NONE || !config.animationsEnabled) return

        for (p in particles) {
            val a = (p.alpha * 255f).toInt().coerceIn(0, 255)
            when (mode) {
                ParticleMode.SNOW -> {
                    if (p.variant == 1 && p.size > 4f) {
                        strokePaint.color = ThemePrefs.withAlpha(p.color, a)
                        strokePaint.strokeWidth = (p.size * 0.24f).coerceAtLeast(1.2f)
                        canvas.save()
                        canvas.translate(p.x, p.y)
                        canvas.rotate(p.rot)
                        val r = p.size * 1.15f
                        for (arm in 0 until 3) {
                            canvas.rotate(60f)
                            canvas.drawLine(-r, 0f, r, 0f, strokePaint)
                        }
                        canvas.restore()
                    } else {
                        paint.shader = null
                        paint.color = ThemePrefs.withAlpha(p.color, a)
                        canvas.drawCircle(p.x, p.y, p.size, paint)
                    }
                }
                ParticleMode.STARS -> {
                    val twinkle = (0.35f + 0.65f * ((sin(p.phase * 1.4f) + 1f) / 2f))
                    val starAlpha = (a * twinkle).toInt().coerceIn(15, 255)
                    paint.shader = null
                    paint.color = ThemePrefs.withAlpha(p.color, starAlpha)
                    if (p.variant == 1) {
                        val r = p.size * 1.7f
                        canvas.drawLine(p.x - r, p.y, p.x + r, p.y, strokePaint.apply {
                            color = ThemePrefs.withAlpha(p.color, starAlpha)
                            strokeWidth = (p.size * 0.35f).coerceAtLeast(1.2f)
                        })
                        canvas.drawLine(p.x, p.y - r, p.x, p.y + r, strokePaint)
                    }
                    canvas.drawCircle(p.x, p.y, p.size * 0.7f, paint)
                }
                ParticleMode.CONFETTI -> {
                    paint.shader = null
                    paint.color = ThemePrefs.withAlpha(p.color, a)
                    canvas.save()
                    canvas.translate(p.x, p.y)
                    canvas.rotate(p.rot)
                    val wobble = (0.35f + 0.65f * abs(cos(p.phase))).coerceIn(0.35f, 1f)
                    canvas.drawRoundRect(
                        -p.size, -p.size * 0.55f * wobble,
                        p.size, p.size * 0.55f * wobble,
                        p.size * 0.25f, p.size * 0.25f, paint
                    )
                    canvas.restore()
                }
                ParticleMode.SAKURA -> {
                    paint.shader = null
                    paint.color = ThemePrefs.withAlpha(p.color, a)
                    canvas.save()
                    canvas.translate(p.x, p.y)
                    canvas.rotate(p.rot)
                    petalPath.reset()
                    petalPath.moveTo(0f, -p.size)
                    petalPath.cubicTo(p.size, -p.size * 0.5f, p.size * 0.8f, p.size * 0.7f, 0f, p.size)
                    petalPath.cubicTo(-p.size * 0.8f, p.size * 0.7f, -p.size, -p.size * 0.5f, 0f, -p.size)
                    canvas.drawPath(petalPath, paint)
                    canvas.restore()
                }
                ParticleMode.RAIN -> {
                    strokePaint.color = ThemePrefs.withAlpha(p.color, a)
                    strokePaint.strokeWidth = 1.6f
                    canvas.drawLine(p.x, p.y, p.x - p.size * 0.18f, p.y + p.size, strokePaint)
                }
                ParticleMode.FIREFLIES -> {
                    val pulse = 0.45f + 0.55f * ((sin(p.phase * 1.8f) + 1f) / 2f)
                    val glowR = p.size * 3.2f
                    paint.shader = RadialGradient(
                        p.x, p.y, glowR,
                        ThemePrefs.withAlpha(p.color, (a * pulse).toInt()),
                        Color.TRANSPARENT, Shader.TileMode.CLAMP
                    )
                    canvas.drawCircle(p.x, p.y, glowR, paint)
                    paint.shader = null
                    paint.color = ThemePrefs.withAlpha(Color.WHITE, (a * pulse).toInt())
                    canvas.drawCircle(p.x, p.y, p.size * 0.45f, paint)
                }
                ParticleMode.NONE -> Unit
            }
        }
    }
}

// === НОВОГОДНЯЯ ГИРЛЯНДА ПО ВЕРХУ ЭКРАНА ===
class GarlandOverlayView(context: Context) : View(context) {
    private var enabledFlag = false
    private var animationsEnabled = true
    private var topOffsetPx = 0
    private var phase = 0f
    private var isActive = false

    private val bulbColors = intArrayOf(
        Color.parseColor("#FF4D4D"),
        Color.parseColor("#FFD166"),
        Color.parseColor("#2EC4B6"),
        Color.parseColor("#38BDF8"),
        Color.parseColor("#FF85C0")
    )

    private val wirePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(130, 148, 163, 184)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bulbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
    }
    private val wirePath = Path()

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!isActive || !enabledFlag || !animationsEnabled || !isAttachedToWindow) return
            phase += 0.055f
            invalidate()
            postOnAnimation(this)
        }
    }

    init {
        isClickable = false
        isFocusable = false
    }

    fun setTopInset(insetPx: Int) {
        if (topOffsetPx != insetPx) {
            topOffsetPx = insetPx
            invalidate()
        }
    }

    fun applyConfig(config: UiConfig) {
        enabledFlag = config.garlandEnabled
        animationsEnabled = config.animationsEnabled
        visibility = if (enabledFlag) VISIBLE else GONE
        invalidate()
        restartIfNeeded()
    }

    fun setActive(active: Boolean) {
        isActive = active
        removeCallbacks(tickRunnable)
        restartIfNeeded()
    }

    private fun restartIfNeeded() {
        removeCallbacks(tickRunnable)
        if (isActive && enabledFlag && animationsEnabled && isAttachedToWindow) {
            postOnAnimation(tickRunnable)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        restartIfNeeded()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(tickRunnable)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!enabledFlag || width <= 0) return

        val d = resources.displayMetrics.density
        val w = width.toFloat()
        val baseY = topOffsetPx + 3f * d
        val sag = 13f * d
        val bulbsCount = 11

        wirePaint.strokeWidth = 1.6f * d
        wirePath.reset()
        wirePath.moveTo(0f, baseY)
        wirePath.quadTo(w * 0.25f, baseY + sag, w * 0.5f, baseY + 2f * d)
        wirePath.quadTo(w * 0.75f, baseY + sag, w, baseY)
        canvas.drawPath(wirePath, wirePaint)

        for (i in 0 until bulbsCount) {
            val t = (i + 0.5f) / bulbsCount
            val x = t * w
            val localT = if (t <= 0.5f) t * 2f else (t - 0.5f) * 2f
            // Точка на квадратичной кривой Безье
            val y = (1 - localT) * (1 - localT) * baseY +
                2 * (1 - localT) * localT * (baseY + sag) +
                localT * localT * (baseY + 2f * d)

            val c = bulbColors[i % bulbColors.size]
            val twinkle = 0.50f + 0.50f * sin(phase + i * 0.95f)
            val bulbCy = y + 6.5f * d

            // Свечение лампочки
            val glowR = (13f + 4f * twinkle) * d
            glowPaint.shader = RadialGradient(
                x, bulbCy, glowR,
                ThemePrefs.withAlpha(c, (150 * twinkle).toInt().coerceIn(35, 190)),
                Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(x, bulbCy, glowR, glowPaint)

            // Цоколь
            canvas.drawRoundRect(
                x - 2f * d, y - 0.5f * d,
                x + 2f * d, y + 3f * d,
                1f * d, 1f * d, capPaint
            )

            // Лампочка
            bulbPaint.color = ThemePrefs.withAlpha(c, (165 + 90 * twinkle).toInt().coerceIn(0, 255))
            canvas.drawOval(
                x - 3.2f * d, y + 2.5f * d,
                x + 3.2f * d, y + 10.2f * d,
                bulbPaint
            )
            bulbPaint.color = Color.argb((190 * twinkle).toInt().coerceIn(40, 230), 255, 255, 255)
            canvas.drawCircle(x - 0.8f * d, y + 5.2f * d, 1.1f * d, bulbPaint)
        }
    }
}

// === ПЛАВНЫЙ ПЕРЕКЛЮЧАТЕЛЬ ДНЕЙ (ТЕКСТ СТРОГО ПО ЦЕНТРУ + СКОЛЬЗЯЩАЯ КАПСУЛА) ===
class AnimatedDayTabsView(context: Context) : View(context) {
    private var days: List<Pair<String, String>> = ScheduleEngine.weekDays
    private var selectedIndex = 0
    private var todayIndex = -1
    private var pillPos = 0f

    private var pillAnimator: ValueAnimator? = null
    private var colors: ThemeColors = ThemePrefs.colorsFor(ThemePrefs.load(context))
    private var config: UiConfig = ThemePrefs.load(context)
    private var tfBold: Typeface = Typeface.DEFAULT_BOLD

    var onDaySelected: ((String) -> Unit)? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outerRect = RectF()
    private val pillRect = RectF()

    fun configure(
        newConfig: UiConfig,
        newColors: ThemeColors,
        selectedKey: String,
        todayKey: String,
        animate: Boolean
    ) {
        config = newConfig
        colors = newColors
        tfBold = ThemePrefs.resolveTypeface(context, newConfig.font, bold = true)
        todayIndex = days.indexOfFirst { it.first == todayKey }

        val targetIdx = days.indexOfFirst { it.first == selectedKey }.coerceAtLeast(0)
        if (targetIdx != selectedIndex && animate && newConfig.animationsEnabled) {
            selectedIndex = targetIdx
            animatePillTo(targetIdx.toFloat())
        } else {
            selectedIndex = targetIdx
            pillAnimator?.cancel()
            pillPos = targetIdx.toFloat()
            invalidate()
        }
    }

    private fun animatePillTo(target: Float) {
        pillAnimator?.cancel()
        val speedMul = 100f / config.animationSpeed.coerceIn(40, 180)
        pillAnimator = ValueAnimator.ofFloat(pillPos, target).apply {
            duration = (280f * speedMul).toLong().coerceIn(120L, 480L)
            interpolator = OvershootInterpolator(0.85f)
            addUpdateListener {
                pillPos = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredH = (52f * resources.displayMetrics.density).toInt()
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, resolveSize(desiredH, heightMeasureSpec))
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP && width > 0 && days.isNotEmpty()) {
            val pad = 4f * resources.displayMetrics.density
            val usableW = (width - pad * 2f).coerceAtLeast(1f)
            val idx = (((event.x - pad) / usableW) * days.size).toInt().coerceIn(0, days.lastIndex)
            if (idx != selectedIndex) {
                selectedIndex = idx
                if (config.animationsEnabled) {
                    animatePillTo(idx.toFloat())
                } else {
                    pillPos = idx.toFloat()
                    invalidate()
                }
                onDaySelected?.invoke(days[idx].first)
            }
            performClick()
            return true
        }
        return event.actionMasked == MotionEvent.ACTION_DOWN || super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0 || days.isEmpty()) return

        val d = resources.displayMetrics.density
        val pad = 4f * d
        val w = width.toFloat()
        val h = height.toFloat()
        val outerR = (config.cardRadiusDp * 0.78f).coerceIn(8f, 18f) * d
        val innerR = (outerR - 3f * d).coerceAtLeast(6f * d)

        val alphaInt = ((config.cardAlpha / 100f) * 255f).toInt().coerceIn(45, 255)
        outerRect.set(0.6f * d, 0.6f * d, w - 0.6f * d, h - 0.6f * d)
        bgPaint.color = ThemePrefs.withAlpha(colors.card, alphaInt)
        canvas.drawRoundRect(outerRect, outerR, outerR, bgPaint)

        if (config.borderWidthDp > 0) {
            borderPaint.strokeWidth = config.borderWidthDp * d
            borderPaint.color = colors.border
            canvas.drawRoundRect(outerRect, outerR, outerR, borderPaint)
        }

        val cellW = (w - pad * 2f) / days.size
        val pillLeft = pad + pillPos * cellW
        pillRect.set(pillLeft, pad, pillLeft + cellW, h - pad)
        pillPaint.color = colors.accent
        canvas.drawRoundRect(pillRect, innerR, innerR, pillPaint)

        val selectedTextColor = if (ThemePrefs.isDarkColor(colors.accent)) Color.WHITE else Color.parseColor("#111113")
        textPaint.typeface = tfBold
        textPaint.textSize = 12.5f * d * config.appFontScale
        val fm = textPaint.fontMetrics

        for (i in days.indices) {
            val cx = pad + (i + 0.5f) * cellW
            val dist = abs(pillPos - i)
            val isOnPill = dist < 0.48f

            val hasDot = i == todayIndex
            val textCy = if (hasDot) h * 0.45f else h * 0.50f
            val baseY = textCy - (fm.ascent + fm.descent) / 2f

            textPaint.color = if (isOnPill) selectedTextColor else colors.textSecondary
            canvas.drawText(days[i].second, cx, baseY, textPaint)

            if (hasDot) {
                dotPaint.color = if (isOnPill) selectedTextColor else colors.accent
                canvas.drawCircle(cx, h - pad - 6.5f * d, 2.3f * d, dotPaint)
            }
        }
    }
}

// === ПЛАВНАЯ ЛИНЕЙНАЯ ПОЛОСА ПРОГРЕССА ===
class SmoothProgressBar(context: Context) : View(context) {
    private var currentRatio = 0f
    private var anim: ValueAnimator? = null
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setProgress(target: Float, fgColor: Int, bgColor: Int, animate: Boolean) {
        val clamped = target.coerceIn(0f, 1f)
        fgPaint.color = fgColor
        bgPaint.color = bgColor
        anim?.cancel()
        if (animate) {
            anim = ValueAnimator.ofFloat(currentRatio, clamped).apply {
                duration = 550L
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener {
                    currentRatio = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            currentRatio = clamped
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val r = h / 2f
        canvas.drawRoundRect(RectF(0f, 0f, w, h), r, r, bgPaint)
        if (currentRatio > 0f) {
            val fw = (w * currentRatio).coerceAtLeast(h)
            canvas.drawRoundRect(RectF(0f, 0f, fw, h), r, r, fgPaint)
        }
    }
}

// === ЧИСТЫЕ ВЕКТОРНЫЕ ИКОНКИ ===
enum class AppIconKind { GEAR, REFRESH, PHOTO, EDIT, BACK }

class VectorIconView(
    context: Context,
    private val kind: AppIconKind,
    color: Int
) : View(context) {
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val s = minOf(w, h)
        val cx = w / 2f
        val cy = h / 2f
        strokePaint.strokeWidth = s * 0.092f

        when (kind) {
            AppIconKind.GEAR -> {
                canvas.drawCircle(cx, cy, s * 0.16f, strokePaint)
                canvas.drawCircle(cx, cy, s * 0.30f, strokePaint)
                for (i in 0 until 8) {
                    val rad = Math.toRadians(i * 45.0)
                    canvas.drawLine(
                        cx + s * 0.30f * cos(rad).toFloat(),
                        cy + s * 0.30f * sin(rad).toFloat(),
                        cx + s * 0.43f * cos(rad).toFloat(),
                        cy + s * 0.43f * sin(rad).toFloat(),
                        strokePaint
                    )
                }
            }
            AppIconKind.REFRESH -> {
                val r = s * 0.33f
                val rect = RectF(cx - r, cy - r, cx + r, cy + r)
                canvas.drawArc(rect, -45f, 290f, false, strokePaint)
                val ax = cx + r * cos(Math.toRadians(-45.0)).toFloat()
                val ay = cy + r * sin(Math.toRadians(-45.0)).toFloat()
                canvas.drawLine(ax, ay, ax - s * 0.16f, ay + s * 0.02f, strokePaint)
                canvas.drawLine(ax, ay, ax - s * 0.02f, ay - s * 0.16f, strokePaint)
            }
            AppIconKind.PHOTO -> {
                val pad = s * 0.13f
                val rect = RectF(pad, pad, w - pad, h - pad)
                canvas.drawRoundRect(rect, s * 0.12f, s * 0.12f, strokePaint)
                canvas.drawCircle(rect.left + rect.width() * 0.30f, rect.top + rect.height() * 0.32f, s * 0.06f, fillPaint)
                val path = Path().apply {
                    moveTo(rect.left + rect.width() * 0.12f, rect.bottom - rect.height() * 0.16f)
                    lineTo(rect.left + rect.width() * 0.40f, rect.top + rect.height() * 0.56f)
                    lineTo(rect.left + rect.width() * 0.56f, rect.top + rect.height() * 0.70f)
                    lineTo(rect.left + rect.width() * 0.72f, rect.top + rect.height() * 0.46f)
                    lineTo(rect.right - rect.width() * 0.10f, rect.bottom - rect.height() * 0.16f)
                }
                canvas.drawPath(path, strokePaint)
            }
            AppIconKind.EDIT -> {
                canvas.drawLine(s * 0.20f, s * 0.80f, s * 0.76f, s * 0.24f, strokePaint)
                canvas.drawLine(s * 0.64f, s * 0.20f, s * 0.80f, s * 0.36f, strokePaint)
                canvas.drawLine(s * 0.18f, s * 0.82f, s * 0.34f, s * 0.78f, strokePaint)
            }
            AppIconKind.BACK -> {
                canvas.drawLine(s * 0.72f, cy, s * 0.28f, cy, strokePaint)
                canvas.drawLine(s * 0.48f, s * 0.28f, s * 0.28f, cy, strokePaint)
                canvas.drawLine(s * 0.48f, s * 0.72f, s * 0.28f, cy, strokePaint)
            }
        }
    }
}
