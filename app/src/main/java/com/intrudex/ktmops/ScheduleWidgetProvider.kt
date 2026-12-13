package com.intrudex.ktmops

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.*
import android.os.Build
import android.os.Bundle
import android.widget.RemoteViews
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import kotlin.concurrent.thread
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class ScheduleWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        renderAll(context, appWidgetManager, appWidgetIds)
        scheduleNextMinuteTick(context)
        fetchRemoteAsync(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        renderAll(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val mgr = AppWidgetManager.getInstance(context)
        val ids = mgr.getAppWidgetIds(ComponentName(context, ScheduleWidgetProvider::class.java))
        if (ids.isEmpty()) return

        if (intent.action == ACTION_TICK || intent.action == Intent.ACTION_TIME_TICK) {
            renderAll(context, mgr, ids)
            scheduleNextMinuteTick(context)
        } else if (intent.action == ACTION_REFRESH) {
            fetchRemoteAsync(context)
        }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        scheduleNextMinuteTick(context)
        fetchRemoteAsync(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(tickPendingIntent(context))
    }

    companion object {
        const val ACTION_TICK = "com.intrudex.ktmops.ACTION_TICK"
        const val ACTION_REFRESH = "com.intrudex.ktmops.ACTION_REFRESH"
        const val PREFS_NAME = "ktmops_widget_prefs"
        const val KEY_JSON = "cached_schedule_json"
        const val KEY_ONLINE = "last_online"

        private fun tickPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, ScheduleWidgetProvider::class.java).apply {
                action = ACTION_TICK
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            return PendingIntent.getBroadcast(context, 1001, intent, flags)
        }

        fun scheduleNextMinuteTick(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val cal = Calendar.getInstance().apply {
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 150)
                add(Calendar.MINUTE, 1)
            }
            val pi = tickPendingIntent(context)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
                } else {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
                }
            } catch (_: Exception) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            }
        }

        fun fetchRemoteAsync(context: Context, onComplete: (() -> Unit)? = null) {
            thread {
                val cfg = ThemePrefs.load(context)
                val urls = listOf(cfg.jsonUrl, ScheduleEngine.DEFAULT_JSON_URL, ScheduleEngine.FALLBACK_JSON_URL).distinct()
                var fetchedBody: String? = null

                for (u in urls) {
                    if (!u.startsWith("http")) continue
                    try {
                        val sep = if (u.contains("?")) "&" else "?"
                        val conn = (URL("$u${sep}t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection).apply {
                            connectTimeout = 6000
                            readTimeout = 6000
                            setRequestProperty("Cache-Control", "no-cache")
                        }
                        if (conn.responseCode == 200) {
                            val body = conn.inputStream.bufferedReader().use { it.readText() }
                            if (body.contains("\"days\"")) {
                                fetchedBody = body
                                conn.disconnect()
                                break
                            }
                        }
                        conn.disconnect()
                    } catch (_: Exception) {
                    }
                }

                if (fetchedBody != null) {
                    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                        .putString(KEY_JSON, fetchedBody)
                        .putBoolean(KEY_ONLINE, true)
                        .apply()
                    val parsed = ScheduleEngine.parseSchedule(fetchedBody)
                    AlertsManager.checkAndNotifyChanges(context, parsed)
                    renderAllForContext(context)
                } else {
                    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                        .putBoolean(KEY_ONLINE, false)
                        .apply()
                }
                onComplete?.invoke()
            }
        }

        fun renderAllForContext(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, ScheduleWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                renderAll(context, mgr, ids)
            }
        }

        fun currentMergedSchedule(context: Context): ScheduleData {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val rawJson = prefs.getString(KEY_JSON, null)
            val base = ScheduleEngine.parseSchedule(rawJson)
            return ScheduleEngine.mergeWithOverrides(context, base)
        }

        fun currentUiState(context: Context): WidgetUiState {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val isOnline = prefs.getBoolean(KEY_ONLINE, false)
            val merged = currentMergedSchedule(context)
            val hasOverrides = ScheduleOverrides.hasAnyOverrides(context)
            return ScheduleEngine.computeState(merged, isOnline, hasOverrides)
        }

        fun renderAll(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            val uiState = currentUiState(context)
            val config = ThemePrefs.load(context)
            val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

            AlertsManager.checkBellReminder(context, uiState)
            BackendClient.sendAnalyticsPing(context, "android_widget")

            for (id in ids) {
                val opts = mgr.getAppWidgetOptions(id)
                val rawW = if (isLandscape) {
                    opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
                } else {
                    opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
                }
                val rawH = if (isLandscape) {
                    opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
                } else {
                    opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
                }

                val widthDp = (if (rawW > 0) rawW.toFloat() else 340f).coerceIn(220f, 520f)
                val heightDp = (if (rawH > 0) rawH.toFloat() else 160f).coerceIn(115f, 300f)

                val pxScale = 2.6f
                val wPx = (widthDp * pxScale).toInt().coerceIn(600, 1020)
                val hPx = (heightDp * pxScale).toInt().coerceIn(300, 520)

                val bmp = drawWidgetBitmap(context, uiState, config, wPx, hPx)
                val rv = RemoteViews(context.packageName, R.layout.widget_layout)
                rv.setImageViewBitmap(R.id.widget_canvas_view, bmp)

                val openAppIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val pi = PendingIntent.getActivity(
                    context, id, openAppIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                rv.setOnClickPendingIntent(R.id.widget_root, pi)
                mgr.updateAppWidget(id, rv)
            }
        }

        private fun baselineY(centerY: Float, paint: Paint): Float {
            val fm = paint.fontMetrics
            return centerY - (fm.ascent + fm.descent) / 2f
        }

        private fun ellipsizeText(text: String, paint: Paint, maxWidth: Float): String {
            if (maxWidth <= 0f || text.isEmpty()) return ""
            if (paint.measureText(text) <= maxWidth) return text
            val ellipsis = "…"
            val eWidth = paint.measureText(ellipsis)
            val count = paint.breakText(text, true, (maxWidth - eWidth).coerceAtLeast(0f), null)
            return if (count > 0) text.substring(0, count).trimEnd() + ellipsis else ellipsis
        }

        private fun drawWidgetParticles(
            canvas: Canvas,
            w: Float,
            h: Float,
            u: Float,
            config: UiConfig,
            colors: ThemeColors,
            isLightUi: Boolean
        ) {
            val mode = config.particleMode
            if (mode == ParticleMode.NONE) return

            val rng = Random(202612)
            val count = (config.particleCount / 2).coerceIn(10, 42)
            val sizeMul = (config.particleSize / 100f) * u
            val pPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val sPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
            }
            val confetti = intArrayOf(
                Color.parseColor("#EF4444"),
                Color.parseColor("#F59E0B"),
                Color.parseColor("#10B981"),
                Color.parseColor("#38BDF8"),
                Color.parseColor("#EC4899")
            )

            for (i in 0 until count) {
                val px = rng.nextFloat() * w
                val py = rng.nextFloat() * h
                when (mode) {
                    ParticleMode.SNOW -> {
                        val r = (1.1f + rng.nextFloat() * 2.2f) * sizeMul
                        val c = if (isLightUi) Color.parseColor("#60A5FA") else Color.WHITE
                        val alpha = (60 + rng.nextInt(125)).coerceIn(40, 195)
                        pPaint.color = ThemePrefs.withAlpha(c, alpha)
                        canvas.drawCircle(px, py, r, pPaint)
                    }
                    ParticleMode.STARS -> {
                        val r = (1.0f + rng.nextFloat() * 2.0f) * sizeMul
                        val c = if (i % 3 == 0) colors.accent else Color.parseColor("#FEF3C7")
                        val alpha = (55 + rng.nextInt(140)).coerceIn(45, 200)
                        pPaint.color = ThemePrefs.withAlpha(c, alpha)
                        if (i % 2 == 0) {
                            sPaint.color = ThemePrefs.withAlpha(c, alpha)
                            sPaint.strokeWidth = 0.8f * u
                            canvas.drawLine(px - r * 1.6f, py, px + r * 1.6f, py, sPaint)
                            canvas.drawLine(px, py - r * 1.6f, px, py + r * 1.6f, sPaint)
                        }
                        canvas.drawCircle(px, py, r * 0.65f, pPaint)
                    }
                    ParticleMode.CONFETTI -> {
                        val r = (1.8f + rng.nextFloat() * 2.2f) * sizeMul
                        pPaint.color = ThemePrefs.withAlpha(confetti[i % confetti.size], 125)
                        canvas.save()
                        canvas.translate(px, py)
                        canvas.rotate(rng.nextFloat() * 180f)
                        canvas.drawRoundRect(-r, -r * 0.5f, r, r * 0.5f, r * 0.25f, r * 0.25f, pPaint)
                        canvas.restore()
                    }
                    ParticleMode.SAKURA -> {
                        val r = (2.0f + rng.nextFloat() * 2.2f) * sizeMul
                        pPaint.color = ThemePrefs.withAlpha(Color.parseColor("#F9A8D4"), 115)
                        canvas.save()
                        canvas.translate(px, py)
                        canvas.rotate(rng.nextFloat() * 180f)
                        canvas.drawOval(-r * 0.65f, -r, r * 0.65f, r, pPaint)
                        canvas.restore()
                    }
                    ParticleMode.RAIN -> {
                        val len = (5f + rng.nextFloat() * 6f) * sizeMul
                        val c = if (isLightUi) Color.parseColor("#3B82F6") else Color.parseColor("#BAE6FD")
                        sPaint.color = ThemePrefs.withAlpha(c, 75)
                        sPaint.strokeWidth = 0.9f * u
                        canvas.drawLine(px, py, px - len * 0.2f, py + len, sPaint)
                    }
                    ParticleMode.FIREFLIES -> {
                        val r = (2.8f + rng.nextFloat() * 4.5f) * sizeMul
                        val c = if (i % 2 == 0) colors.accent else Color.parseColor("#FDE68A")
                        pPaint.shader = RadialGradient(
                            px, py, r,
                            ThemePrefs.withAlpha(c, 130),
                            Color.TRANSPARENT, Shader.TileMode.CLAMP
                        )
                        canvas.drawCircle(px, py, r, pPaint)
                        pPaint.shader = null
                    }
                    ParticleMode.NONE -> Unit
                }
            }
        }

        private fun drawWidgetMiniGarland(canvas: Canvas, w: Float, u: Float) {
            val bulbs = intArrayOf(
                Color.parseColor("#FF4D4D"),
                Color.parseColor("#FFD166"),
                Color.parseColor("#2EC4B6"),
                Color.parseColor("#38BDF8"),
                Color.parseColor("#FF85C0")
            )
            val wirePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 0.85f * u
                color = Color.argb(115, 203, 213, 225)
            }
            val path = Path().apply {
                moveTo(0f, 1.5f * u)
                quadTo(w * 0.25f, 7.5f * u, w * 0.5f, 2f * u)
                quadTo(w * 0.75f, 7.5f * u, w, 1.5f * u)
            }
            canvas.drawPath(path, wirePaint)

            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val bulbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val count = 11
            for (i in 0 until count) {
                val t = (i + 0.5f) / count
                val x = t * w
                val lt = if (t <= 0.5f) t * 2f else (t - 0.5f) * 2f
                val y = (1 - lt) * (1 - lt) * 1.5f * u +
                    2 * (1 - lt) * lt * 7.5f * u +
                    lt * lt * 2f * u
                val c = bulbs[i % bulbs.size]
                val cy = y + 3.2f * u

                glowPaint.shader = RadialGradient(
                    x, cy, 6.5f * u,
                    ThemePrefs.withAlpha(c, 135),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
                canvas.drawCircle(x, cy, 6.5f * u, glowPaint)
                bulbPaint.color = c
                canvas.drawCircle(x, cy, 1.9f * u, bulbPaint)
            }
        }

        fun drawWidgetBitmap(
            context: Context,
            state: WidgetUiState,
            config: UiConfig,
            widthPx: Int,
            heightPx: Int
        ): Bitmap {
            val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)

            val w = widthPx.toFloat()
            val h = heightPx.toFloat()
            val u = minOf(w / 340f, h / 160f)
            val fs = config.fontScale
            val radius = config.cornerRadiusDp * u

            val baseColors = ThemePrefs.colorsFor(config)
            val wantPhoto = config.widgetBgMode == BgMode.PHOTO
            val bgPhoto = if (wantPhoto) {
                ThemePrefs.loadImageBitmap(context, ThemePrefs.FILE_WIDGET_BG, maxDim = 1080)
            } else {
                null
            }
            val hasPhoto = bgPhoto != null

            val isLightUi = baseColors.isLight && !hasPhoto
            val textPrimary = if (hasPhoto) Color.WHITE else baseColors.textPrimary
            val textSecondary = if (hasPhoto) Color.parseColor("#D4D4DC") else baseColors.textSecondary
            val textMuted = if (hasPhoto) Color.parseColor("#9A9AA8") else baseColors.textMuted
            val accent = if (hasPhoto && ThemePrefs.isDarkColor(baseColors.accent)) {
                Color.WHITE
            } else {
                baseColors.accent
            }
            val activeAccent = if (state.mode == "break" || state.mode == "before") {
                baseColors.success
            } else {
                accent
            }
            val auroraC1 = ThemePrefs.parseColorSafe(config.auroraColor1, activeAccent)
            val auroraC2 = ThemePrefs.parseColorSafe(config.auroraColor2, baseColors.accent)
            val auroraC3 = ThemePrefs.parseColorSafe(config.auroraColor3, baseColors.warning)

            val tfReg = ThemePrefs.resolveTypeface(context, config.font, bold = false)
            val tfBold = ThemePrefs.resolveTypeface(context, config.font, bold = true)

            val cardRect = RectF(0f, 0f, w, h)
            val clipPath = Path().apply {
                addRoundRect(cardRect, radius, radius, Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(clipPath)

            val bgAlphaInt = ((config.widgetBgAlpha / 100f) * 255f).toInt().coerceIn(0, 255)
            val intensity = (config.auroraIntensity / 100f).coerceIn(0.15f, 1f)

            when {
                bgPhoto != null -> {
                    val scale = maxOf(w / bgPhoto.width.toFloat(), h / bgPhoto.height.toFloat())
                    val dx = (w - bgPhoto.width * scale) / 2f
                    val dy = (h - bgPhoto.height * scale) / 2f
                    val matrix = Matrix().apply {
                        postScale(scale, scale)
                        postTranslate(dx, dy)
                    }
                    val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        alpha = bgAlphaInt.coerceAtLeast(35)
                    }
                    canvas.drawBitmap(bgPhoto, matrix, photoPaint)
                    bgPhoto.recycle()

                    val dimAlpha = ((config.widgetPhotoDim / 100f) * 255f).toInt().coerceIn(0, 235)
                    canvas.drawColor(Color.argb(dimAlpha, 7, 8, 12))
                }

                config.widgetBgMode == BgMode.AURORA || (wantPhoto && bgPhoto == null) -> {
                    canvas.drawRect(cardRect, Paint().apply {
                        color = ThemePrefs.withAlpha(baseColors.bg, bgAlphaInt)
                    })
                    val orbAlpha = (if (isLightUi) 95f else 138f) * intensity * (bgAlphaInt / 255f)
                    val orb1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = RadialGradient(
                            w * 0.14f, h * 0.08f, w * 0.58f,
                            ThemePrefs.withAlpha(auroraC1, orbAlpha.toInt()),
                            Color.TRANSPARENT, Shader.TileMode.CLAMP
                        )
                    }
                    canvas.drawRect(cardRect, orb1)

                    val orb2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = RadialGradient(
                            w * 0.88f, h * 0.92f, w * 0.56f,
                            ThemePrefs.withAlpha(auroraC2, (orbAlpha * 0.92f).toInt()),
                            Color.TRANSPARENT, Shader.TileMode.CLAMP
                        )
                    }
                    canvas.drawRect(cardRect, orb2)

                    val orb3 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = RadialGradient(
                            w * 0.48f, h * 0.48f, w * 0.44f,
                            ThemePrefs.withAlpha(auroraC3, (orbAlpha * 0.60f).toInt()),
                            Color.TRANSPARENT, Shader.TileMode.CLAMP
                        )
                    }
                    canvas.drawRect(cardRect, orb3)

                    if (!isLightUi && bgAlphaInt > 40) {
                        val sheen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            shader = LinearGradient(
                                0f, 0f, w, h,
                                intArrayOf(
                                    Color.argb((24 * (bgAlphaInt / 255f)).toInt(), 255, 255, 255),
                                    Color.TRANSPARENT,
                                    Color.argb((85 * (bgAlphaInt / 255f)).toInt(), 4, 6, 12)
                                ),
                                floatArrayOf(0f, 0.42f, 1f),
                                Shader.TileMode.CLAMP
                            )
                        }
                        canvas.drawRect(cardRect, sheen)
                    }
                }

                config.widgetBgMode == BgMode.GRADIENT -> {
                    canvas.drawRect(cardRect, Paint().apply {
                        color = ThemePrefs.withAlpha(baseColors.bg, bgAlphaInt)
                    })
                    val rad = Math.toRadians(config.gradientAngle.toDouble())
                    val dx = cos(rad).toFloat() * w * 0.6f
                    val dy = sin(rad).toFloat() * h * 0.6f
                    val cx = w / 2f
                    val cy = h / 2f
                    val gAlpha = (145f * intensity * (bgAlphaInt / 255f)).toInt()
                    val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(
                            cx - dx, cy - dy, cx + dx, cy + dy,
                            intArrayOf(
                                ThemePrefs.withAlpha(auroraC1, gAlpha),
                                ThemePrefs.withAlpha(auroraC2, (gAlpha * 0.85f).toInt()),
                                ThemePrefs.withAlpha(auroraC3, (gAlpha * 0.75f).toInt())
                            ),
                            floatArrayOf(0f, 0.5f, 1f),
                            Shader.TileMode.CLAMP
                        )
                    }
                    canvas.drawRect(cardRect, gradPaint)
                }

                else -> {
                    canvas.drawRect(cardRect, Paint().apply {
                        color = ThemePrefs.withAlpha(baseColors.card, bgAlphaInt)
                    })
                }
            }

            drawWidgetParticles(canvas, w, h, u, config, baseColors, isLightUi)

            if (config.showBorder && config.borderWidthDp > 0) {
                val strokeW = (config.borderWidthDp * 0.95f * u).coerceAtLeast(0.8f * u)
                val strokeColor = when {
                    hasPhoto -> Color.argb(56, 255, 255, 255)
                    config.widgetBgMode == BgMode.AURORA && !isLightUi -> Color.argb(46, 255, 255, 255)
                    else -> ThemePrefs.withAlpha(baseColors.border, (bgAlphaInt * 0.95f).toInt().coerceAtLeast(70))
                }
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = strokeW
                    color = strokeColor
                }
                val inset = strokeW / 2f
                canvas.drawRoundRect(RectF(inset, inset, w - inset, h - inset), radius, radius, borderPaint)
            }

            val densityMul = when (config.widgetDensity) {
                WidgetDensity.COMPACT -> 0.84f
                WidgetDensity.NORMAL -> 1.0f
                WidgetDensity.SPACIOUS -> 1.15f
            }
            val topExtra = if (config.snowCapsWidget || config.garlandEnabled) 3.5f * u else 0f
            val padX = 14f * u * densityMul
            val padY = (12f * u * densityMul) + topExtra
            val bottomPad = 12f * u * densityMul
            val splitX = w * 0.52f
            val leftMaxW = (splitX - padX - 10f * u).coerceAtLeast(40f * u)

            val dotColor = if (state.isOnline) baseColors.success else baseColors.warning
            val topCenterY = padY + 6.5f * u
            canvas.drawCircle(padX + 3f * u, topCenterY, 2.7f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = dotColor
            })

            val dayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textSecondary
                textSize = 8.3f * u * fs
                letterSpacing = 0.07f
                typeface = tfBold
            }
            val daySuffix = if (state.hasLocalOverrides) " · ФОТО" else ""
            val dayStr = ellipsizeText(state.dayLabel + daySuffix, dayPaint, leftMaxW - 11f * u)
            canvas.drawText(dayStr, padX + 9.5f * u, baselineY(topCenterY, dayPaint), dayPaint)

            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = activeAccent
                textSize = 9.7f * u * fs
                letterSpacing = 0.03f
                typeface = tfBold
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textSecondary
                textSize = 9.4f * u * fs
                typeface = tfReg
                fontFeatureSettings = "tnum"
            }
            val metaCenterY = topCenterY + 14.5f * u
            val badgeStr = ellipsizeText(state.badgeText, badgePaint, leftMaxW * 0.58f)
            canvas.drawText(badgeStr, padX, baselineY(metaCenterY, badgePaint), badgePaint)

            val metaSub = if (config.showRooms) state.subText else {
                state.subText.replace(Regex("·\\s*каб\\.\\s*[^·]+"), "").trim()
            }
            if (metaSub.isNotBlank()) {
                val badgeW = badgePaint.measureText(badgeStr)
                val subX = padX + badgeW + 4.5f * u
                val subAvail = (splitX - subX - 9f * u).coerceAtLeast(0f)
                canvas.drawText(ellipsizeText(metaSub, subPaint, subAvail), subX, baselineY(metaCenterY, subPaint), subPaint)
            }

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textPrimary
                textSize = 21f * u * fs
                letterSpacing = -0.025f
                typeface = tfBold
                if (!isLightUi) {
                    setShadowLayer(6f * u, 0f, 1.5f * u, Color.argb(115, 0, 0, 0))
                }
            }
            while (titlePaint.textSize > 13.5f * u && titlePaint.measureText(state.mainTitle) > leftMaxW) {
                titlePaint.textSize -= 0.7f * u
            }
            val titleStr = ellipsizeText(state.mainTitle, titlePaint, leftMaxW)
            val titleCenterY = metaCenterY + 19.5f * u
            canvas.drawText(titleStr, padX, baselineY(titleCenterY, titlePaint), titlePaint)

            if (config.showNotes && state.noteText.isNotBlank()) {
                val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = baseColors.warning
                    textSize = 7.4f * u * fs
                    letterSpacing = 0.05f
                    typeface = tfBold
                }
                val noteStr = ellipsizeText(state.noteText.uppercase(), notePaint, leftMaxW - 10f * u)
                val noteH = 13f * u
                val noteW = (notePaint.measureText(noteStr) + 10f * u).coerceAtMost(leftMaxW)
                val noteTop = titleCenterY + 11.5f * u
                val noteRect = RectF(padX, noteTop, padX + noteW, noteTop + noteH)

                val noteBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = ThemePrefs.withAlpha(baseColors.warning, if (isLightUi) 32 else 46)
                }
                canvas.drawRoundRect(noteRect, 4f * u, 4f * u, noteBg)
                canvas.drawText(noteStr, noteRect.left + 5f * u, baselineY(noteRect.centerY(), notePaint), notePaint)
            }

            val bottomLimitY = h - bottomPad
            val trackBgColor = when {
                hasPhoto -> Color.argb(52, 255, 255, 255)
                isLightUi -> baseColors.cardAlt
                else -> Color.argb(32, 255, 255, 255)
            }
            val ratio = (state.ringRatio ?: 0f).coerceIn(0f, 1f)

            when (config.timerStyle) {
                WidgetTimerStyle.BAR -> {
                    val barH = 4.2f * u
                    val barY = bottomLimitY - barH
                    val barRect = RectF(padX, barY, splitX - 10f * u, bottomLimitY)

                    canvas.drawRoundRect(barRect, barH / 2f, barH / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = trackBgColor
                    })

                    if (ratio > 0f) {
                        val fillW = (barRect.width() * ratio.coerceAtLeast(0.04f)).coerceAtLeast(barH)
                        val fillRect = RectF(barRect.left, barRect.top, barRect.left + fillW, barRect.bottom)
                        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            shader = LinearGradient(
                                fillRect.left, 0f, fillRect.right, 0f,
                                activeAccent, auroraC2, Shader.TileMode.CLAMP
                            )
                        }
                        canvas.drawRoundRect(fillRect, barH / 2f, barH / 2f, fillPaint)
                    }

                    val timerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = textPrimary
                        textSize = 15f * u * fs
                        typeface = tfBold
                        fontFeatureSettings = "tnum"
                    }
                    val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = textMuted
                        textSize = 8.2f * u * fs
                        letterSpacing = 0.04f
                        typeface = tfBold
                    }
                    val timerUnit = if (state.ringUnit.isNotBlank()) " ${state.ringUnit.lowercase()}" else ""
                    val rowCy = barY - 12f * u
                    canvas.drawText(state.ringText, padX, baselineY(rowCy, timerPaint), timerPaint)
                    val tw = timerPaint.measureText(state.ringText)
                    if (timerUnit.isNotBlank()) {
                        canvas.drawText(timerUnit, padX + tw, baselineY(rowCy + 1.5f * u, unitPaint), unitPaint)
                    }

                    val nextRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = textSecondary
                        textSize = 9.0f * u * fs
                        typeface = tfReg
                        textAlign = Paint.Align.RIGHT
                    }
                    val nextAvail = (barRect.right - (padX + tw + unitPaint.measureText(timerUnit) + 6f * u)).coerceAtLeast(0f)
                    if (nextAvail > 24f * u) {
                        canvas.drawText(
                            ellipsizeText("→ ${state.nextSubj}", nextRightPaint, nextAvail),
                            barRect.right, baselineY(rowCy + 1f * u, nextRightPaint), nextRightPaint
                        )
                    }
                }

                WidgetTimerStyle.RING, WidgetTimerStyle.PILL -> {
                    val isPill = config.timerStyle == WidgetTimerStyle.PILL
                    val hudH = 48f * u
                    val hudRect = RectF(padX, bottomLimitY - hudH, splitX - 9.5f * u, bottomLimitY)

                    if (isPill) {
                        val hudBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = if (isLightUi) {
                                ThemePrefs.withAlpha(baseColors.cardAlt, 210)
                            } else {
                                Color.argb(26, 255, 255, 255)
                            }
                        }
                        val hudStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            style = Paint.Style.STROKE
                            strokeWidth = 0.85f * u
                            color = if (isLightUi) baseColors.border else Color.argb(36, 255, 255, 255)
                        }
                        canvas.drawRoundRect(hudRect, 13f * u, 13f * u, hudBg)
                        canvas.drawRoundRect(hudRect, 13f * u, 13f * u, hudStroke)
                    }

                    val ringR = (if (isPill) 16.5f else 18f) * u
                    val ringCx = if (isPill) hudRect.left + 23.5f * u else padX + ringR + 1f * u
                    val ringCy = if (isPill) hudRect.centerY() else bottomLimitY - ringR - 1f * u
                    val ringRect = RectF(ringCx - ringR, ringCy - ringR, ringCx + ringR, ringCy + ringR)

                    canvas.drawArc(ringRect, 0f, 360f, false, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 3.5f * u
                        color = trackBgColor
                    })

                    if (ratio > 0f) {
                        val sweep = 360f * ratio.coerceAtLeast(0.03f)
                        val sweepMat = Matrix().apply { postRotate(-90f, ringCx, ringCy) }
                        val sweepShader = SweepGradient(
                            ringCx, ringCy,
                            intArrayOf(activeAccent, auroraC2, activeAccent),
                            floatArrayOf(0f, 0.55f, 1f)
                        ).apply { setLocalMatrix(sweepMat) }

                        if (!isLightUi) {
                            canvas.drawArc(ringRect, -90f, sweep, false, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                style = Paint.Style.STROKE
                                strokeWidth = 4.6f * u
                                strokeCap = Paint.Cap.ROUND
                                color = ThemePrefs.withAlpha(activeAccent, 110)
                                maskFilter = BlurMaskFilter(4f * u, BlurMaskFilter.Blur.NORMAL)
                            })
                        }

                        canvas.drawArc(ringRect, -90f, sweep, false, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            style = Paint.Style.STROKE
                            strokeWidth = 3.5f * u
                            strokeCap = Paint.Cap.ROUND
                            shader = sweepShader
                        })

                        if (ratio < 0.99f) {
                            val endRad = Math.toRadians((-90f + sweep).toDouble())
                            val tx = ringCx + ringR * cos(endRad).toFloat()
                            val ty = ringCy + ringR * sin(endRad).toFloat()
                            canvas.drawCircle(tx, ty, 1.5f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = if (isLightUi) activeAccent else Color.WHITE
                            })
                        }
                    }

                    val isTimeStr = state.ringText.length > 3
                    val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = textPrimary
                        textSize = (if (isTimeStr) 9.0f else 12.0f) * u * fs
                        typeface = tfBold
                        textAlign = Paint.Align.CENTER
                        fontFeatureSettings = "tnum"
                    }
                    if (state.ringUnit.isNotBlank()) {
                        canvas.drawText(state.ringText, ringCx, baselineY(ringCy - 3.5f * u, numPaint), numPaint)
                        val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = textMuted
                            textSize = 5.8f * u * fs
                            letterSpacing = 0.05f
                            typeface = tfBold
                            textAlign = Paint.Align.CENTER
                        }
                        canvas.drawText(state.ringUnit, ringCx, baselineY(ringCy + 6.5f * u, unitPaint), unitPaint)
                    } else {
                        canvas.drawText(state.ringText, ringCx, baselineY(ringCy, numPaint), numPaint)
                    }

                    val nextX = ringCx + ringR + 8.5f * u
                    val nextRightBound = if (isPill) hudRect.right - 6.5f * u else splitX - 9f * u
                    val nextMaxW = (nextRightBound - nextX).coerceAtLeast(18f * u)

                    val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = textMuted
                        textSize = 8.6f * u * fs
                        typeface = tfReg
                    }
                    val subjPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = textPrimary
                        textSize = 10.6f * u * fs
                        typeface = tfBold
                    }
                    canvas.drawText(ellipsizeText(state.nextLabel, lblPaint, nextMaxW), nextX, baselineY(ringCy - 6f * u, lblPaint), lblPaint)
                    canvas.drawText(ellipsizeText(state.nextSubj, subjPaint, nextMaxW), nextX, baselineY(ringCy + 6.8f * u, subjPaint), subjPaint)
                }

                WidgetTimerStyle.MINIMAL -> {
                    val line1Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = textPrimary
                        textSize = 14f * u * fs
                        typeface = tfBold
                        fontFeatureSettings = "tnum"
                    }
                    val line2Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = textSecondary
                        textSize = 9.4f * u * fs
                        typeface = tfReg
                    }
                    val timeLabel = if (state.ringUnit.isNotBlank()) {
                        "${state.ringText} ${state.ringUnit.lowercase()}"
                    } else {
                        state.ringText
                    }
                    canvas.drawText(ellipsizeText(timeLabel, line1Paint, leftMaxW), padX, baselineY(bottomLimitY - 19f * u, line1Paint), line1Paint)
                    canvas.drawText(ellipsizeText("${state.nextLabel} ${state.nextSubj}", line2Paint, leftMaxW), padX, baselineY(bottomLimitY - 5.5f * u, line2Paint), line2Paint)
                }
            }

            val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeWidth = 0.9f * u
                val midColor = if (hasPhoto || config.widgetBgMode == BgMode.AURORA) {
                    Color.argb(if (isLightUi) 55 else 44, if (isLightUi) 0 else 255, if (isLightUi) 0 else 255, if (isLightUi) 0 else 255)
                } else {
                    baseColors.border
                }
                shader = LinearGradient(
                    splitX, padY, splitX, h - bottomPad,
                    intArrayOf(Color.TRANSPARENT, midColor, Color.TRANSPARENT),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawLine(splitX, padY, splitX, h - bottomPad, divPaint)

            // Правая колонка с адаптацией под 4 / 5 / 6-7 пар
            val listLeft = splitX + 9f * u
            val listRight = w - padX
            val count = state.items.size.coerceAtLeast(1)
            val gap = (when {
                count >= 6 -> 2.2f
                count == 5 -> 3.2f
                else -> 4.6f
            }) * u * densityMul
            val availH = h - padY - bottomPad - gap * (count - 1)
            val rowH = (availH / count).coerceAtMost(31f * u)
            val rowScale = (rowH / (29.5f * u)).coerceIn(0.64f, 1f)
            val totalListH = rowH * count + gap * (count - 1)
            var curY = padY + (h - padY - bottomPad - totalListH) / 2f

            val highlightPair = state.highlightedPair

            for (item in state.items) {
                val rowRect = RectF(listLeft, curY, listRight, curY + rowH)
                val rowRadius = (config.cornerRadiusDp * 0.42f).coerceIn(3f, 10f) * u
                val isEmpty = !item.hasSubject()
                val isHighlight = highlightPair != null && item.num == highlightPair
                val isPast = !isHighlight && item.num in state.pastPairs

                val alphaMul = when {
                    isHighlight -> 1f
                    isEmpty -> 0.32f
                    isPast -> 0.44f
                    else -> 0.94f
                }

                val rowBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    if (isHighlight) {
                        shader = LinearGradient(
                            rowRect.left, rowRect.top, rowRect.right, rowRect.bottom,
                            intArrayOf(
                                ThemePrefs.withAlpha(activeAccent, if (isLightUi) 34 else 58),
                                ThemePrefs.withAlpha(auroraC2, if (isLightUi) 18 else 28)
                            ),
                            null, Shader.TileMode.CLAMP
                        )
                    } else {
                        color = when {
                            hasPhoto || config.widgetBgMode == BgMode.AURORA ->
                                Color.argb(((if (isLightUi) 24 else 18) * alphaMul).toInt().coerceIn(5, 255), if (isLightUi) 0 else 255, if (isLightUi) 0 else 255, if (isLightUi) 0 else 255)
                            else ->
                                ThemePrefs.withAlpha(baseColors.cardAlt, (205 * alphaMul).toInt().coerceIn(45, 255))
                        }
                    }
                }
                canvas.drawRoundRect(rowRect, rowRadius, rowRadius, rowBgPaint)

                if (isHighlight) {
                    canvas.drawRoundRect(rowRect, rowRadius, rowRadius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 1.05f * u
                        color = ThemePrefs.withAlpha(activeAccent, if (isLightUi) 155 else 175)
                    })

                    val barRect = RectF(
                        rowRect.left + 1.4f * u,
                        rowRect.top + rowH * 0.21f,
                        rowRect.left + 3.8f * u,
                        rowRect.bottom - rowH * 0.21f
                    )
                    canvas.drawRoundRect(barRect, 2f * u, 2f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = activeAccent
                    })
                }

                val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = when {
                        isHighlight -> activeAccent
                        isPast -> textMuted
                        else -> ThemePrefs.withAlpha(textMuted, (255 * alphaMul).toInt().coerceIn(70, 255))
                    }
                    textSize = 9.0f * u * rowScale * fs
                    typeface = tfBold
                    fontFeatureSettings = "tnum"
                }
                val numLabel = if (isPast) "✓" else item.num.toString()
                canvas.drawText(numLabel, rowRect.left + 8f * u, baselineY(rowRect.centerY(), numPaint), numPaint)

                var rightEdge = rowRect.right - 5.5f * u
                if (!isEmpty) {
                    if (config.showRooms && item.room.isNotBlank()) {
                        val roomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = if (isHighlight) textPrimary else ThemePrefs.withAlpha(textSecondary, (255 * alphaMul).toInt().coerceIn(80, 255))
                            textSize = 8.3f * u * rowScale * fs
                            typeface = tfBold
                            textAlign = Paint.Align.CENTER
                            fontFeatureSettings = "tnum"
                        }
                        val tagW = (roomPaint.measureText(item.room) + 8.5f * u).coerceAtLeast(17f * u)
                        val tagH = (15f * u * rowScale).coerceAtMost(rowH - 4f * u)
                        val tagRect = RectF(rightEdge - tagW, rowRect.centerY() - tagH / 2f, rightEdge, rowRect.centerY() + tagH / 2f)
                        val tagBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = when {
                                isHighlight -> ThemePrefs.withAlpha(activeAccent, if (isLightUi) 42 else 58)
                                isLightUi -> Color.argb((22 * alphaMul).toInt().coerceIn(6, 255), 0, 0, 0)
                                else -> Color.argb((28 * alphaMul).toInt().coerceIn(8, 255), 255, 255, 255)
                            }
                        }
                        canvas.drawRoundRect(tagRect, 4.5f * u, 4.5f * u, tagBg)
                        canvas.drawText(item.room, tagRect.centerX(), baselineY(tagRect.centerY(), roomPaint), roomPaint)
                        rightEdge = tagRect.left - 3.5f * u
                    }

                    val sNote = if (config.showNotes) item.shortNote() else ""
                    if (sNote.isNotBlank()) {
                        val noteTagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = ThemePrefs.withAlpha(baseColors.warning, (255 * alphaMul).toInt().coerceIn(100, 255))
                            textSize = 7.1f * u * rowScale * fs
                            typeface = tfBold
                            textAlign = Paint.Align.CENTER
                        }
                        val noteLabel = sNote.uppercase()
                        val tagW = noteTagPaint.measureText(noteLabel) + 7f * u
                        val tagH = (14f * u * rowScale).coerceAtMost(rowH - 4f * u)
                        val tagRect = RectF(rightEdge - tagW, rowRect.centerY() - tagH / 2f, rightEdge, rowRect.centerY() + tagH / 2f)
                        val tagBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = ThemePrefs.withAlpha(baseColors.warning, (48 * alphaMul).toInt().coerceIn(14, 255))
                        }
                        canvas.drawRoundRect(tagRect, 4f * u, 4f * u, tagBg)
                        canvas.drawText(noteLabel, tagRect.centerX(), baselineY(tagRect.centerY(), noteTagPaint), noteTagPaint)
                        rightEdge = tagRect.left - 3.5f * u
                    }
                }

                val subjPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (isHighlight) {
                        textPrimary
                    } else {
                        ThemePrefs.withAlpha(textPrimary, (235 * alphaMul).toInt().coerceIn(70, 255))
                    }
                    textSize = 10.1f * u * rowScale * fs
                    typeface = if (isHighlight) tfBold else tfReg
                }
                val nameX = rowRect.left + 19.5f * u
                val nameMaxW = (rightEdge - nameX - 3f * u).coerceAtLeast(0f)
                val nameText = ellipsizeText(if (isEmpty) "—" else item.shortSubject(), subjPaint, nameMaxW)
                canvas.drawText(nameText, nameX, baselineY(rowRect.centerY(), subjPaint), subjPaint)

                curY += rowH + gap
            }

            if (config.snowCapsWidget) {
                SnowDrawer.drawSnowCap(canvas, cardRect, radius, u * 0.95f, seed = 7)
            }
            if (config.garlandEnabled) {
                drawWidgetMiniGarland(canvas, w, u)
            }

            canvas.restore()
            return bmp
        }
    }
}
