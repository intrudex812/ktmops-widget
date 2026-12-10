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

        fun fetchRemoteAsync(context: Context) {
            thread {
                try {
                    val conn = (URL("${ScheduleEngine.JSON_URL}?t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection).apply {
                        connectTimeout = 6000
                        readTimeout = 6000
                        setRequestProperty("Cache-Control", "no-cache")
                    }
                    if (conn.responseCode == 200) {
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        if (body.contains("\"days\"")) {
                            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                                .putString(KEY_JSON, body)
                                .putBoolean(KEY_ONLINE, true)
                                .apply()
                            val mgr = AppWidgetManager.getInstance(context)
                            val ids = mgr.getAppWidgetIds(ComponentName(context, ScheduleWidgetProvider::class.java))
                            if (ids.isNotEmpty()) {
                                renderAll(context, mgr, ids)
                            }
                        }
                    }
                    conn.disconnect()
                } catch (_: Exception) {
                    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                        .putBoolean(KEY_ONLINE, false)
                        .apply()
                }
            }
        }

        fun renderAll(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val rawJson = prefs.getString(KEY_JSON, null)
            val isOnline = prefs.getBoolean(KEY_ONLINE, false)
            val scheduleData = ScheduleEngine.parseSchedule(rawJson)
            val uiState = ScheduleEngine.computeState(scheduleData, isOnline)
            val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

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

                val pxScale = 3f
                val wPx = (widthDp * pxScale).toInt().coerceIn(660, 1280)
                val hPx = (heightDp * pxScale).toInt().coerceIn(345, 720)

                val bmp = drawWidgetBitmap(uiState, wPx, hPx)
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

        private fun withAlpha(color: Int, alpha: Int): Int {
            return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
        }

        private fun drawWidgetBitmap(state: WidgetUiState, widthPx: Int, heightPx: Int): Bitmap {
            val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)

            val w = widthPx.toFloat()
            val h = heightPx.toFloat()
            val u = minOf(w / 340f, h / 160f)
            val radius = 24f * u

            val cardRect = RectF(0f, 0f, w, h)
            val clipPath = Path().apply {
                addRoundRect(cardRect, radius, radius, Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(clipPath)

            // 1. Обсидиановая подложка + 3 глубоких аврора-свечения
            canvas.drawColor(Color.parseColor("#06080E"))

            val orb1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    w * 0.12f, h * 0.04f, w * 0.58f,
                    withAlpha(state.palette.primary, 130),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(cardRect, orb1)

            val orb2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    w * 0.90f, h * 0.96f, w * 0.56f,
                    withAlpha(state.palette.secondary, 118),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(cardRect, orb2)

            val orb3 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    w * 0.44f, h * 0.52f, w * 0.42f,
                    withAlpha(state.palette.tertiary, 68),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(cardRect, orb3)

            // 2. Многослойное матовое стекло и диагональный блик
            val glassOverlay = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(
                        Color.argb(28, 255, 255, 255),
                        Color.argb(112, 11, 16, 28),
                        Color.argb(208, 6, 8, 14)
                    ),
                    floatArrayOf(0f, 0.38f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(cardRect, glassOverlay)

            // Градиентная стеклянная рамка по периметру
            val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.25f * u
                shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(
                        Color.argb(95, 255, 255, 255),
                        Color.argb(30, 255, 255, 255),
                        withAlpha(state.palette.primary, 65)
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(
                RectF(0.65f * u, 0.65f * u, w - 0.65f * u, h - 0.65f * u),
                radius, radius, rimPaint
            )

            // Верхний световой блик на кромке
            val topSheen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    w * 0.06f, 0f, w * 0.94f, 0f,
                    intArrayOf(Color.TRANSPARENT, Color.argb(105, 255, 255, 255), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
                strokeWidth = 1.2f * u
            }
            canvas.drawLine(w * 0.06f, 1.0f * u, w * 0.94f, 1.0f * u, topSheen)

            val padX = 14f * u
            val padY = 12f * u
            val splitX = w * 0.53f
            val leftMaxW = (splitX - padX - 10f * u).coerceAtLeast(40f * u)

            // 3. Верхняя стеклянная капсула дня недели
            val dayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#EEF2FF")
                textSize = 8.4f * u
                letterSpacing = 0.07f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val dayText = ellipsizeText(state.dayLabel, dayPaint, leftMaxW - 24f * u)
            val pillH = 18.5f * u
            val pillW = (dayPaint.measureText(dayText) + 25f * u).coerceAtMost(leftMaxW)
            val pillRect = RectF(padX, padY, padX + pillW, padY + pillH)

            val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(26, 255, 255, 255)
            }
            val pillStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 0.85f * u
                color = Color.argb(42, 255, 255, 255)
            }
            canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillBg)
            canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillStroke)

            val dotColor = if (state.isOnline) Color.parseColor("#34D399") else Color.parseColor("#FBBF24")
            val dotCx = pillRect.left + 9.5f * u
            val dotCy = pillRect.centerY()
            val dotGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(dotColor, 165)
                maskFilter = BlurMaskFilter(3.8f * u, BlurMaskFilter.Blur.NORMAL)
            }
            canvas.drawCircle(dotCx, dotCy, 3.8f * u, dotGlow)
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dotColor }
            canvas.drawCircle(dotCx, dotCy, 2.5f * u, dotPaint)

            canvas.drawText(dayText, pillRect.left + 17f * u, baselineY(dotCy, dayPaint), dayPaint)

            // 4. Мета-строка: ПАРА 2 (2/2) · каб. 6 · до 12:00
            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = state.palette.primary
                textSize = 10.2f * u
                letterSpacing = 0.03f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#94A3B8")
                textSize = 9.9f * u
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val metaCenterY = pillRect.bottom + 12f * u
            val badgeStr = ellipsizeText(state.badgeText, badgePaint, leftMaxW * 0.58f)
            canvas.drawText(badgeStr, padX, baselineY(metaCenterY, badgePaint), badgePaint)

            if (state.subText.isNotBlank()) {
                val badgeW = badgePaint.measureText(badgeStr)
                val subX = padX + badgeW + 4.5f * u
                val subAvail = (splitX - subX - 9f * u).coerceAtLeast(0f)
                val subStr = ellipsizeText(state.subText, subPaint, subAvail)
                canvas.drawText(subStr, subX, baselineY(metaCenterY, subPaint), subPaint)
            }

            // 5. Главный крупный заголовок предмета
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = state.palette.titleColor
                textSize = 22f * u
                letterSpacing = -0.02f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setShadowLayer(8f * u, 0f, 2.5f * u, Color.argb(140, 0, 0, 0))
            }
            while (titlePaint.textSize > 14.5f * u && titlePaint.measureText(state.mainTitle) > leftMaxW) {
                titlePaint.textSize -= 0.7f * u
            }
            val titleStr = ellipsizeText(state.mainTitle, titlePaint, leftMaxW)
            val titleCenterY = metaCenterY + 19.5f * u
            canvas.drawText(titleStr, padX, baselineY(titleCenterY, titlePaint), titlePaint)

            // 6. Янтарный бейдж важной пометки (семестровая / зачёт / экзамен)
            if (state.noteText.isNotBlank()) {
                val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#FDE68A")
                    textSize = 7.9f * u
                    letterSpacing = 0.04f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                val rawNote = "⚡ ${state.noteText.uppercase()}"
                val noteStr = ellipsizeText(rawNote, notePaint, leftMaxW - 12f * u)
                val noteH = 14f * u
                val noteW = (notePaint.measureText(noteStr) + 12f * u).coerceAtMost(leftMaxW)
                val noteTop = titleCenterY + 12f * u
                val noteRect = RectF(padX, noteTop, padX + noteW, noteTop + noteH)

                val noteBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(50, 245, 158, 11)
                }
                val noteBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 0.85f * u
                    color = Color.argb(130, 251, 191, 36)
                }
                canvas.drawRoundRect(noteRect, 4.5f * u, 4.5f * u, noteBg)
                canvas.drawRoundRect(noteRect, 4.5f * u, 4.5f * u, noteBorder)
                canvas.drawText(noteStr, noteRect.left + 6f * u, baselineY(noteRect.centerY(), notePaint), notePaint)
            }

            // 7. Встроенная Bento-капсула снизу: неоновое кольцо + «Далее»
            val hudH = 51f * u
            val hudRect = RectF(padX, h - padY - hudH, splitX - 9.5f * u, h - padY)
            val hudRadius = 14f * u

            val hudBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    hudRect.left, hudRect.top, hudRect.right, hudRect.bottom,
                    intArrayOf(
                        Color.argb(26, 255, 255, 255),
                        Color.argb(12, 255, 255, 255)
                    ),
                    null, Shader.TileMode.CLAMP
                )
            }
            val hudBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 0.85f * u
                color = Color.argb(34, 255, 255, 255)
            }
            canvas.drawRoundRect(hudRect, hudRadius, hudRadius, hudBg)
            canvas.drawRoundRect(hudRect, hudRadius, hudRadius, hudBorder)

            val ringRadius = 18f * u
            val ringCx = hudRect.left + 25.5f * u
            val ringCy = hudRect.centerY()
            val ringRect = RectF(
                ringCx - ringRadius, ringCy - ringRadius,
                ringCx + ringRadius, ringCy + ringRadius
            )

            val ringBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3.8f * u
                color = Color.argb(28, 255, 255, 255)
            }
            canvas.drawArc(ringRect, 0f, 360f, false, ringBgPaint)

            val ratio = state.ringRatio ?: 0f
            if (ratio > 0f) {
                val sweepAngle = 360f * ratio.coerceIn(0.03f, 1f)
                val sweepMatrix = Matrix().apply { postRotate(-90f, ringCx, ringCy) }
                val sweepShader = SweepGradient(
                    ringCx, ringCy,
                    intArrayOf(state.palette.primary, state.palette.secondary, state.palette.primary),
                    floatArrayOf(0f, 0.55f, 1f)
                ).apply { setLocalMatrix(sweepMatrix) }

                val ringGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 5.2f * u
                    strokeCap = Paint.Cap.ROUND
                    color = withAlpha(state.palette.primary, 130)
                    maskFilter = BlurMaskFilter(4.5f * u, BlurMaskFilter.Blur.NORMAL)
                }
                canvas.drawArc(ringRect, -90f, sweepAngle, false, ringGlowPaint)

                val ringFgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 3.8f * u
                    strokeCap = Paint.Cap.ROUND
                    shader = sweepShader
                }
                canvas.drawArc(ringRect, -90f, sweepAngle, false, ringFgPaint)

                // Светящаяся точка на кончике прогресса
                if (ratio < 0.99f) {
                    val endRad = Math.toRadians((-90f + sweepAngle).toDouble())
                    val tipX = ringCx + ringRadius * cos(endRad).toFloat()
                    val tipY = ringCy + ringRadius * sin(endRad).toFloat()
                    val tipGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.WHITE
                        maskFilter = BlurMaskFilter(2.5f * u, BlurMaskFilter.Blur.NORMAL)
                    }
                    canvas.drawCircle(tipX, tipY, 2.3f * u, tipGlow)
                    val tipCore = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
                    canvas.drawCircle(tipX, tipY, 1.4f * u, tipCore)
                }
            }

            val isTimeStr = state.ringText.length > 3
            val ringNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = if (isTimeStr) 9.8f * u else 12.8f * u
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            if (state.ringUnit.isNotEmpty()) {
                canvas.drawText(state.ringText, ringCx, baselineY(ringCy - 3.8f * u, ringNumPaint), ringNumPaint)
                val ringUnitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#94A3B8")
                    textSize = 6.3f * u
                    letterSpacing = 0.06f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(state.ringUnit, ringCx, baselineY(ringCy + 7.2f * u, ringUnitPaint), ringUnitPaint)
            } else {
                canvas.drawText(state.ringText, ringCx, baselineY(ringCy, ringNumPaint), ringNumPaint)
            }

            val nextX = ringCx + ringRadius + 9f * u
            val nextMaxW = (hudRect.right - nextX - 7f * u).coerceAtLeast(18f * u)

            val nextLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#94A3B8")
                textSize = 9.0f * u
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val nextSubjPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#F8FAFC")
                textSize = 11.2f * u
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            canvas.drawText(
                ellipsizeText(state.nextLabel, nextLabelPaint, nextMaxW),
                nextX, baselineY(ringCy - 6.2f * u, nextLabelPaint), nextLabelPaint
            )
            canvas.drawText(
                ellipsizeText(state.nextSubj, nextSubjPaint, nextMaxW),
                nextX, baselineY(ringCy + 7.2f * u, nextSubjPaint), nextSubjPaint
            )

            // 8. Плавный градиентный разделитель по центру
            val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeWidth = 1f * u
                shader = LinearGradient(
                    splitX, padY, splitX, h - padY,
                    intArrayOf(Color.TRANSPARENT, Color.argb(46, 255, 255, 255), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawLine(splitX, padY, splitX, h - padY, divPaint)

            // 9. Правая колонка со списком пар (строго ОДНА подсвеченная строка)
            val listLeft = splitX + 9.5f * u
            val listRight = w - padX
            val count = state.items.size.coerceAtLeast(1)
            val gap = (if (count > 5) 3.5f else 5.2f) * u
            val availH = h - padY * 2f - gap * (count - 1)
            val rowH = (availH / count).coerceAtMost(31.5f * u)
            val rowScale = (rowH / (29.5f * u)).coerceIn(0.75f, 1f)
            val totalListH = rowH * count + gap * (count - 1)
            var curY = (h - totalListH) / 2f

            val highlightPair = state.highlightedPair

            for (item in state.items) {
                val rowRect = RectF(listLeft, curY, listRight, curY + rowH)
                val rowRadius = 9.5f * u
                val isEmpty = !item.hasSubject()
                val isHighlight = highlightPair != null && item.num == highlightPair
                val isPast = !isHighlight && item.num in state.pastPairs

                val alphaMul = when {
                    isHighlight -> 1f
                    isEmpty -> 0.30f
                    isPast -> 0.42f
                    else -> 0.92f
                }

                // Фон строки
                val rowBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    if (isHighlight) {
                        shader = LinearGradient(
                            rowRect.left, rowRect.top, rowRect.right, rowRect.bottom,
                            intArrayOf(
                                withAlpha(state.palette.primary, 68),
                                withAlpha(state.palette.secondary, 34)
                            ),
                            null, Shader.TileMode.CLAMP
                        )
                    } else {
                        color = Color.argb((16 * alphaMul).toInt().coerceIn(5, 255), 255, 255, 255)
                    }
                }
                canvas.drawRoundRect(rowRect, rowRadius, rowRadius, rowBg)

                // Контур строки
                val rowBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = if (isHighlight) 1.15f * u else 0.75f * u
                    if (isHighlight) {
                        shader = LinearGradient(
                            rowRect.left, rowRect.top, rowRect.right, rowRect.bottom,
                            intArrayOf(
                                withAlpha(state.palette.primary, 185),
                                withAlpha(state.palette.secondary, 95)
                            ),
                            null, Shader.TileMode.CLAMP
                        )
                    } else {
                        color = Color.argb((22 * alphaMul).toInt().coerceIn(6, 255), 255, 255, 255)
                    }
                }
                canvas.drawRoundRect(rowRect, rowRadius, rowRadius, rowBorder)

                // Неоновая боковая капсула у единственной активной/следующей пары
                if (isHighlight) {
                    val barRect = RectF(
                        rowRect.left + 1.2f * u,
                        rowRect.top + rowH * 0.20f,
                        rowRect.left + 3.8f * u,
                        rowRect.bottom - rowH * 0.20f
                    )
                    val barGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = withAlpha(state.palette.primary, 180)
                        maskFilter = BlurMaskFilter(4f * u, BlurMaskFilter.Blur.NORMAL)
                    }
                    canvas.drawRoundRect(barRect, 2f * u, 2f * u, barGlow)
                    val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = state.palette.primary
                    }
                    canvas.drawRoundRect(barRect, 2f * u, 2f * u, barPaint)
                }

                // Номер пары (или ✓ для прошедшей)
                val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = when {
                        isHighlight -> state.palette.primary
                        isPast -> Color.argb(135, 148, 163, 184)
                        else -> Color.argb((170 * alphaMul).toInt().coerceIn(45, 255), 148, 163, 184)
                    }
                    textSize = 9.4f * u * rowScale
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                val numLabel = if (isPast) "✓" else item.num.toString()
                canvas.drawText(
                    numLabel,
                    rowRect.left + 8f * u,
                    baselineY(rowRect.centerY(), numPaint),
                    numPaint
                )

                // Правые бейджи: кабинет + короткая пометка
                var rightEdge = rowRect.right - 5.5f * u
                if (!isEmpty) {
                    if (item.room.isNotBlank()) {
                        val roomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = if (isHighlight) Color.WHITE else Color.argb((215 * alphaMul).toInt().coerceIn(60, 255), 203, 213, 225)
                            textSize = 8.6f * u * rowScale
                            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                            textAlign = Paint.Align.CENTER
                        }
                        val roomTextW = roomPaint.measureText(item.room)
                        val tagW = (roomTextW + 9f * u).coerceAtLeast(18f * u)
                        val tagH = (15.5f * u * rowScale).coerceAtMost(rowH - 6f * u)
                        val tagRect = RectF(
                            rightEdge - tagW,
                            rowRect.centerY() - tagH / 2f,
                            rightEdge,
                            rowRect.centerY() + tagH / 2f
                        )
                        val tagBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = if (isHighlight) {
                                Color.argb(56, 255, 255, 255)
                            } else {
                                Color.argb((22 * alphaMul).toInt().coerceIn(7, 255), 255, 255, 255)
                            }
                        }
                        canvas.drawRoundRect(tagRect, 5f * u, 5f * u, tagBg)
                        canvas.drawText(item.room, tagRect.centerX(), baselineY(tagRect.centerY(), roomPaint), roomPaint)
                        rightEdge = tagRect.left - 3.5f * u
                    }

                    val sNote = item.shortNote()
                    if (sNote.isNotBlank()) {
                        val noteTagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.argb((255 * alphaMul).toInt().coerceIn(85, 255), 253, 230, 138)
                            textSize = 7.4f * u * rowScale
                            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                            textAlign = Paint.Align.CENTER
                        }
                        val noteLabel = sNote.uppercase()
                        val tagW = noteTagPaint.measureText(noteLabel) + 7.5f * u
                        val tagH = (14.5f * u * rowScale).coerceAtMost(rowH - 6f * u)
                        val tagRect = RectF(
                            rightEdge - tagW,
                            rowRect.centerY() - tagH / 2f,
                            rightEdge,
                            rowRect.centerY() + tagH / 2f
                        )
                        val tagBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.argb((58 * alphaMul).toInt().coerceIn(18, 255), 245, 158, 11)
                        }
                        canvas.drawRoundRect(tagRect, 4.5f * u, 4.5f * u, tagBg)
                        canvas.drawText(noteLabel, tagRect.centerX(), baselineY(tagRect.centerY(), noteTagPaint), noteTagPaint)
                        rightEdge = tagRect.left - 3.5f * u
                    }
                }

                // Название предмета
                val subjPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (isHighlight) {
                        Color.WHITE
                    } else {
                        Color.argb((232 * alphaMul).toInt().coerceIn(60, 255), 220, 229, 242)
                    }
                    textSize = 10.6f * u * rowScale
                    typeface = Typeface.create(Typeface.SANS_SERIF, if (isHighlight) Typeface.BOLD else Typeface.NORMAL)
                }
                val nameX = rowRect.left + 20f * u
                val nameMaxW = (rightEdge - nameX - 3f * u).coerceAtLeast(0f)
                val nameText = ellipsizeText(if (isEmpty) "—" else item.shortSubject(), subjPaint, nameMaxW)
                canvas.drawText(nameText, nameX, baselineY(rowRect.centerY(), subjPaint), subjPaint)

                curY += rowH + gap
            }

            canvas.restore()
            return bmp
        }
    }
}
