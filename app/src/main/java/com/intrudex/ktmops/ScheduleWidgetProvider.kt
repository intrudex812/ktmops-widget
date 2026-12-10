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
                val cfg = ThemePrefs.load(context)
                try {
                    val conn = (URL("${cfg.jsonUrl}?t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection).apply {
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
                            renderAllForContext(context)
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

        fun renderAllForContext(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, ScheduleWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                renderAll(context, mgr, ids)
            }
        }

        fun currentUiState(context: Context): WidgetUiState {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val rawJson = prefs.getString(KEY_JSON, null)
            val isOnline = prefs.getBoolean(KEY_ONLINE, false)
            val data = ScheduleEngine.parseSchedule(rawJson)
            return ScheduleEngine.computeState(data, isOnline)
        }

        fun renderAll(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            val uiState = currentUiState(context)
            val config = ThemePrefs.load(context)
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
            val bgPhoto = ThemePrefs.loadImageBitmap(context, ThemePrefs.FILE_WIDGET_BG, maxDim = 1080)
            val hasPhoto = bgPhoto != null

            // Над фото всегда используем контрастную светлую типографику поверх затемнения
            val isLightUi = baseColors.isLight && !hasPhoto
            val textPrimary = if (hasPhoto) Color.WHITE else baseColors.textPrimary
            val textSecondary = if (hasPhoto) Color.parseColor("#D4D4DC") else baseColors.textSecondary
            val textMuted = if (hasPhoto) Color.parseColor("#9A9AA6") else baseColors.textMuted
            val accent = if (hasPhoto && ThemePrefs.isDarkColor(baseColors.accent)) {
                Color.parseColor("#FFFFFF")
            } else {
                baseColors.accent
            }
            val activeAccent = if (state.mode == "break" || state.mode == "before") {
                baseColors.success
            } else {
                accent
            }

            val tfReg = ThemePrefs.resolveTypeface(config.font, bold = false)
            val tfBold = ThemePrefs.resolveTypeface(config.font, bold = true)

            val cardRect = RectF(0f, 0f, w, h)
            val clipPath = Path().apply {
                addRoundRect(cardRect, radius, radius, Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(clipPath)

            // 1. Фон виджета: фото ИЛИ чистая матовая подложка с заданной прозрачностью
            val bgAlphaInt = ((config.widgetBgAlpha / 100f) * 255f).toInt().coerceIn(0, 255)
            if (bgPhoto != null) {
                val scale = maxOf(w / bgPhoto.width.toFloat(), h / bgPhoto.height.toFloat())
                val dx = (w - bgPhoto.width * scale) / 2f
                val dy = (h - bgPhoto.height * scale) / 2f
                val matrix = Matrix().apply {
                    postScale(scale, scale)
                    postTranslate(dx, dy)
                }
                val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    alpha = bgAlphaInt.coerceAtLeast(30)
                }
                canvas.drawBitmap(bgPhoto, matrix, photoPaint)
                bgPhoto.recycle()

                val dimAlpha = ((config.widgetPhotoDim / 100f) * 255f).toInt().coerceIn(0, 235)
                canvas.drawColor(Color.argb(dimAlpha, 7, 7, 10))
            } else {
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = ThemePrefs.withAlpha(baseColors.card, bgAlphaInt)
                }
                canvas.drawRect(cardRect, bgPaint)
            }

            // Тонкая честная рамка по периметру
            if (config.showBorder) {
                val strokeColor = when {
                    hasPhoto -> Color.argb(46, 255, 255, 255)
                    isLightUi -> baseColors.border
                    else -> ThemePrefs.withAlpha(baseColors.border, (bgAlphaInt * 0.9f).toInt().coerceAtLeast(60))
                }
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.1f * u
                    color = strokeColor
                }
                canvas.drawRoundRect(
                    RectF(0.6f * u, 0.6f * u, w - 0.6f * u, h - 0.6f * u),
                    radius, radius, borderPaint
                )
            }

            val padX = 14.5f * u
            val padY = 12.5f * u
            val splitX = w * 0.515f
            val leftMaxW = (splitX - padX - 11f * u).coerceAtLeast(40f * u)

            // 2. Левая колонка — статус и день недели
            val dotColor = if (state.isOnline) baseColors.success else baseColors.warning
            val topCenterY = padY + 6.5f * u
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dotColor }
            canvas.drawCircle(padX + 3f * u, topCenterY, 2.8f * u, dotPaint)

            val dayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textSecondary
                textSize = 8.4f * u * fs
                letterSpacing = 0.08f
                typeface = tfBold
            }
            val dayStr = ellipsizeText(state.dayLabel, dayPaint, leftMaxW - 11f * u)
            canvas.drawText(dayStr, padX + 9.5f * u, baselineY(topCenterY, dayPaint), dayPaint)

            // 3. Строка пары и кабинета
            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = activeAccent
                textSize = 9.8f * u * fs
                letterSpacing = 0.03f
                typeface = tfBold
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textSecondary
                textSize = 9.5f * u * fs
                typeface = tfReg
                fontFeatureSettings = "tnum"
            }
            val metaCenterY = topCenterY + 15.5f * u
            val badgeStr = ellipsizeText(state.badgeText, badgePaint, leftMaxW * 0.58f)
            canvas.drawText(badgeStr, padX, baselineY(metaCenterY, badgePaint), badgePaint)

            val metaSub = if (config.showRooms) state.subText else {
                state.subText.replace(Regex("·\\s*каб\\.\\s*[^·]+"), "").trim()
            }
            if (metaSub.isNotBlank()) {
                val badgeW = badgePaint.measureText(badgeStr)
                val subX = padX + badgeW + 4.5f * u
                val subAvail = (splitX - subX - 9f * u).coerceAtLeast(0f)
                canvas.drawText(
                    ellipsizeText(metaSub, subPaint, subAvail),
                    subX, baselineY(metaCenterY, subPaint), subPaint
                )
            }

            // 4. Крупный заголовок предмета
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textPrimary
                textSize = 21.5f * u * fs
                letterSpacing = -0.025f
                typeface = tfBold
            }
            while (titlePaint.textSize > 13.5f * u && titlePaint.measureText(state.mainTitle) > leftMaxW) {
                titlePaint.textSize -= 0.7f * u
            }
            val titleStr = ellipsizeText(state.mainTitle, titlePaint, leftMaxW)
            val titleCenterY = metaCenterY + 20.5f * u
            canvas.drawText(titleStr, padX, baselineY(titleCenterY, titlePaint), titlePaint)

            // 5. Аккуратный тег пометки (без эмодзи)
            if (config.showNotes && state.noteText.isNotBlank()) {
                val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = baseColors.warning
                    textSize = 7.6f * u * fs
                    letterSpacing = 0.05f
                    typeface = tfBold
                }
                val noteStr = ellipsizeText(state.noteText.uppercase(), notePaint, leftMaxW - 10f * u)
                val noteH = 13.5f * u
                val noteW = (notePaint.measureText(noteStr) + 10f * u).coerceAtMost(leftMaxW)
                val noteTop = titleCenterY + 12.5f * u
                val noteRect = RectF(padX, noteTop, padX + noteW, noteTop + noteH)

                val noteBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = ThemePrefs.withAlpha(baseColors.warning, if (isLightUi) 32 else 40)
                }
                canvas.drawRoundRect(noteRect, 4f * u, 4f * u, noteBg)
                canvas.drawText(noteStr, noteRect.left + 5f * u, baselineY(noteRect.centerY(), notePaint), notePaint)
            }

            // 6. Нижний таймер: 3 настраиваемых стиля (Полоса / Кольцо / Текст)
            val bottomLimitY = h - padY
            val trackBgColor = when {
                hasPhoto -> Color.argb(48, 255, 255, 255)
                isLightUi -> baseColors.cardAlt
                else -> Color.argb(30, 255, 255, 255)
            }
            val ratio = (state.ringRatio ?: 0f).coerceIn(0f, 1f)

            when (config.timerStyle) {
                WidgetTimerStyle.BAR -> {
                    val barH = 4f * u
                    val barY = bottomLimitY - barH
                    val barRect = RectF(padX, barY, splitX - 11f * u, bottomLimitY)

                    val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = trackBgColor }
                    canvas.drawRoundRect(barRect, barH / 2f, barH / 2f, trackPaint)

                    if (ratio > 0f) {
                        val fillW = (barRect.width() * ratio.coerceAtLeast(0.04f)).coerceAtLeast(barH)
                        val fillRect = RectF(barRect.left, barRect.top, barRect.left + fillW, barRect.bottom)
                        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = activeAccent }
                        canvas.drawRoundRect(fillRect, barH / 2f, barH / 2f, fillPaint)
                    }

                    val timerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = textPrimary
                        textSize = 15.5f * u * fs
                        typeface = tfBold
                        fontFeatureSettings = "tnum"
                    }
                    val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = textMuted
                        textSize = 8.4f * u * fs
                        letterSpacing = 0.04f
                        typeface = tfBold
                    }
                    val timerText = state.ringText
                    val timerUnit = if (state.ringUnit.isNotBlank()) " ${state.ringUnit.lowercase()}" else ""
                    val rowCy = barY - 12.5f * u
                    canvas.drawText(timerText, padX, baselineY(rowCy, timerPaint), timerPaint)
                    val tw = timerPaint.measureText(timerText)
                    if (timerUnit.isNotBlank()) {
                        canvas.drawText(timerUnit, padX + tw, baselineY(rowCy + 1.5f * u, unitPaint), unitPaint)
                    }

                    val nextRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = textSecondary
                        textSize = 9.2f * u * fs
                        typeface = tfReg
                        textAlign = Paint.Align.RIGHT
                    }
                    val nextAvail = (barRect.right - (padX + tw + unitPaint.measureText(timerUnit) + 6f * u)).coerceAtLeast(0f)
                    if (nextAvail > 24f * u) {
                        val nextCompact = ellipsizeText("→ ${state.nextSubj}", nextRightPaint, nextAvail)
                        canvas.drawText(nextCompact, barRect.right, baselineY(rowCy + 1f * u, nextRightPaint), nextRightPaint)
                    }
                }

                WidgetTimerStyle.RING -> {
                    val ringR = 17.5f * u
                    val ringCx = padX + ringR + 1f * u
                    val ringCy = bottomLimitY - ringR - 1f * u
                    val ringRect = RectF(ringCx - ringR, ringCy - ringR, ringCx + ringR, ringCy + ringR)

                    val bgArc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 3.2f * u
                        color = trackBgColor
                    }
                    canvas.drawArc(ringRect, 0f, 360f, false, bgArc)

                    if (ratio > 0f) {
                        val fgArc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            style = Paint.Style.STROKE
                            strokeWidth = 3.2f * u
                            strokeCap = Paint.Cap.ROUND
                            color = activeAccent
                        }
                        canvas.drawArc(ringRect, -90f, 360f * ratio.coerceAtLeast(0.03f), false, fgArc)
                    }

                    val isTimeStr = state.ringText.length > 3
                    val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = textPrimary
                        textSize = (if (isTimeStr) 9.2f else 12.2f) * u * fs
                        typeface = tfBold
                        textAlign = Paint.Align.CENTER
                        fontFeatureSettings = "tnum"
                    }
                    if (state.ringUnit.isNotBlank()) {
                        canvas.drawText(state.ringText, ringCx, baselineY(ringCy - 3.6f * u, numPaint), numPaint)
                        val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = textMuted
                            textSize = 6.0f * u * fs
                            letterSpacing = 0.05f
                            typeface = tfBold
                            textAlign = Paint.Align.CENTER
                        }
                        canvas.drawText(state.ringUnit, ringCx, baselineY(ringCy + 6.8f * u, unitPaint), unitPaint)
                    } else {
                        canvas.drawText(state.ringText, ringCx, baselineY(ringCy, numPaint), numPaint)
                    }

                    val nextX = ringCx + ringR + 9.5f * u
                    val nextMaxW = (splitX - nextX - 9f * u).coerceAtLeast(18f * u)
                    val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = textMuted
                        textSize = 8.8f * u * fs
                        typeface = tfReg
                    }
                    val subjPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = textPrimary
                        textSize = 10.8f * u * fs
                        typeface = tfBold
                    }
                    canvas.drawText(ellipsizeText(state.nextLabel, lblPaint, nextMaxW), nextX, baselineY(ringCy - 6f * u, lblPaint), lblPaint)
                    canvas.drawText(ellipsizeText(state.nextSubj, subjPaint, nextMaxW), nextX, baselineY(ringCy + 7f * u, subjPaint), subjPaint)
                }

                WidgetTimerStyle.MINIMAL -> {
                    val line1Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = textPrimary
                        textSize = 13.5f * u * fs
                        typeface = tfBold
                        fontFeatureSettings = "tnum"
                    }
                    val line2Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = textSecondary
                        textSize = 9.5f * u * fs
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

            // 7. Вертикальный тонкий разделитель
            val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeWidth = 0.9f * u
                color = if (hasPhoto) Color.argb(42, 255, 255, 255) else baseColors.border
            }
            canvas.drawLine(splitX, padY + 2f * u, splitX, h - padY - 2f * u, divPaint)

            // 8. Правая колонка — чистый список пар (строго ОДНА подсвеченная)
            val listLeft = splitX + 9.5f * u
            val listRight = w - padX
            val count = state.items.size.coerceAtLeast(1)
            val gap = (if (count > 5) 3.2f else 4.8f) * u
            val availH = h - padY * 2f - gap * (count - 1)
            val rowH = (availH / count).coerceAtMost(31f * u)
            val rowScale = (rowH / (29.5f * u)).coerceIn(0.75f, 1f)
            val totalListH = rowH * count + gap * (count - 1)
            var curY = (h - totalListH) / 2f

            val highlightPair = state.highlightedPair

            for (item in state.items) {
                val rowRect = RectF(listLeft, curY, listRight, curY + rowH)
                val rowRadius = (config.cornerRadiusDp * 0.42f).coerceIn(3f, 10f) * u
                val isEmpty = !item.hasSubject()
                val isHighlight = highlightPair != null && item.num == highlightPair
                val isPast = !isHighlight && item.num in state.pastPairs

                val alphaMul = when {
                    isHighlight -> 1f
                    isEmpty -> 0.34f
                    isPast -> 0.45f
                    else -> 0.95f
                }

                // Фон строки
                val rowFill = when {
                    isHighlight -> ThemePrefs.withAlpha(activeAccent, if (isLightUi) 28 else 42)
                    hasPhoto -> Color.argb((26 * alphaMul).toInt().coerceIn(8, 255), 255, 255, 255)
                    isLightUi -> ThemePrefs.withAlpha(baseColors.cardAlt, (210 * alphaMul).toInt().coerceIn(50, 255))
                    else -> ThemePrefs.withAlpha(baseColors.cardAlt, (200 * alphaMul).toInt().coerceIn(45, 255))
                }
                val rowBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = rowFill }
                canvas.drawRoundRect(rowRect, rowRadius, rowRadius, rowBgPaint)

                if (isHighlight) {
                    val rowStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 1.0f * u
                        color = ThemePrefs.withAlpha(activeAccent, if (isLightUi) 150 else 165)
                    }
                    canvas.drawRoundRect(rowRect, rowRadius, rowRadius, rowStroke)

                    // Чёткая вертикальная метка активной пары
                    val barRect = RectF(
                        rowRect.left + 1.5f * u,
                        rowRect.top + rowH * 0.22f,
                        rowRect.left + 3.8f * u,
                        rowRect.bottom - rowH * 0.22f
                    )
                    val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = activeAccent }
                    canvas.drawRoundRect(barRect, 2f * u, 2f * u, barPaint)
                }

                // Номер пары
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

                // Правые бейджи: кабинет и пометка
                var rightEdge = rowRect.right - 5.5f * u
                if (!isEmpty) {
                    if (config.showRooms && item.room.isNotBlank()) {
                        val roomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = if (isHighlight) textPrimary else ThemePrefs.withAlpha(textSecondary, (255 * alphaMul).toInt().coerceIn(80, 255))
                            textSize = 8.4f * u * rowScale * fs
                            typeface = tfBold
                            textAlign = Paint.Align.CENTER
                            fontFeatureSettings = "tnum"
                        }
                        val tagW = (roomPaint.measureText(item.room) + 8.5f * u).coerceAtLeast(17f * u)
                        val tagH = (15f * u * rowScale).coerceAtMost(rowH - 6f * u)
                        val tagRect = RectF(rightEdge - tagW, rowRect.centerY() - tagH / 2f, rightEdge, rowRect.centerY() + tagH / 2f)
                        val tagBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = when {
                                isHighlight -> ThemePrefs.withAlpha(activeAccent, if (isLightUi) 40 else 58)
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
                            textSize = 7.2f * u * rowScale * fs
                            typeface = tfBold
                            textAlign = Paint.Align.CENTER
                        }
                        val noteLabel = sNote.uppercase()
                        val tagW = noteTagPaint.measureText(noteLabel) + 7f * u
                        val tagH = (14f * u * rowScale).coerceAtMost(rowH - 6f * u)
                        val tagRect = RectF(rightEdge - tagW, rowRect.centerY() - tagH / 2f, rightEdge, rowRect.centerY() + tagH / 2f)
                        val tagBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = ThemePrefs.withAlpha(baseColors.warning, (48 * alphaMul).toInt().coerceIn(14, 255))
                        }
                        canvas.drawRoundRect(tagRect, 4f * u, 4f * u, tagBg)
                        canvas.drawText(noteLabel, tagRect.centerX(), baselineY(tagRect.centerY(), noteTagPaint), noteTagPaint)
                        rightEdge = tagRect.left - 3.5f * u
                    }
                }

                // Название предмета
                val subjPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (isHighlight) {
                        textPrimary
                    } else {
                        ThemePrefs.withAlpha(textPrimary, (235 * alphaMul).toInt().coerceIn(70, 255))
                    }
                    textSize = 10.2f * u * rowScale * fs
                    typeface = if (isHighlight) tfBold else tfReg
                }
                val nameX = rowRect.left + 19.5f * u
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
