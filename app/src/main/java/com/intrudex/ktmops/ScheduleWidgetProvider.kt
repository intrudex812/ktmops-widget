package com.intrudex.ktmops

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.os.Build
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

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val mgr = AppWidgetManager.getInstance(context)
        val ids = mgr.getAppWidgetIds(android.content.ComponentName(context, ScheduleWidgetProvider::class.java))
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
        private const val PREFS_NAME = "ktmops_widget_prefs"
        private const val KEY_JSON = "cached_schedule_json"
        private const val KEY_ONLINE = "last_online"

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
                set(Calendar.MILLISECOND, 120)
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
                        connectTimeout = 5000
                        readTimeout = 5000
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
                            val ids = mgr.getAppWidgetIds(android.content.ComponentName(context, ScheduleWidgetProvider::class.java))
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
            val daysMap = ScheduleEngine.parseSchedule(rawJson)
            val uiState = ScheduleEngine.computeState(daysMap, isOnline)

            for (id in ids) {
                val bmp = drawWidgetBitmap(context, uiState, widthPx = 920, heightPx = 420)
                val rv = RemoteViews(context.packageName, R.layout.widget_layout)
                rv.setImageViewBitmap(R.id.widget_canvas_view, bmp)

                val openAppIntent = Intent(context, MainActivity::class.java)
                val pi = PendingIntent.getActivity(
                    context, id, openAppIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                rv.setOnClickPendingIntent(R.id.widget_root, pi)
                mgr.updateAppWidget(id, rv)
            }
        }

        private fun drawWidgetBitmap(context: Context, state: WidgetUiState, widthPx: Int, heightPx: Int): Bitmap {
            val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val density = context.resources.displayMetrics.density
            fun dp(v: Float) = v * density

            val w = widthPx.toFloat()
            val h = heightPx.toFloat()
            val radius = dp(22f)

            val clipPath = Path().apply {
                addRoundRect(RectF(0f, 0f, w, h), radius, radius, Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(clipPath)

            // Тёмная стеклянная база + градиентные сферы под цвет пары
            canvas.drawColor(Color.parseColor("#080B12"))

            val orb1Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    w * 0.16f, h * 0.12f, w * 0.55f,
                    Color.argb(115, Color.red(state.palette.primary), Color.green(state.palette.primary), Color.blue(state.palette.primary)),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w, h, orb1Paint)

            val orb2Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    w * 0.85f, h * 0.88f, w * 0.52f,
                    Color.argb(105, Color.red(state.palette.secondary), Color.green(state.palette.secondary), Color.blue(state.palette.secondary)),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w, h, orb2Paint)

            // Диагональный блик стекла
            val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(
                        Color.argb(26, 255, 255, 255),
                        Color.argb(120, 12, 16, 26),
                        Color.argb(205, 8, 10, 16)
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w, h, glassPaint)

            // Тонкая рамка стекла внутри
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = dp(1.2f)
                color = Color.argb(38, 255, 255, 255)
            }
            canvas.drawRoundRect(RectF(1f, 1f, w - 1f, h - 1f), radius, radius, borderPaint)

            val padX = dp(16f)
            val padY = dp(14f)
            val splitX = w * 0.54f

            // Пилюля дня недели
            val pillRect = RectF(padX, padY, padX + dp(116f), padY + dp(22f))
            val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(24, 255, 255, 255)
            }
            canvas.drawRoundRect(pillRect, dp(11f), dp(11f), pillBg)

            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (state.isOnline) Color.parseColor("#34D399") else Color.parseColor("#FBBF24")
            }
            canvas.drawCircle(pillRect.left + dp(10f), pillRect.centerY(), dp(3.2f), dotPaint)

            val dayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#E2E8F0")
                textSize = dp(9.5f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            canvas.drawText(state.dayLabel, pillRect.left + dp(18f), pillRect.centerY() + dp(3.2f), dayPaint)

            // Строка пары и кабинета
            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = state.palette.primary
                textSize = dp(11f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val metaY = pillRect.bottom + dp(18f)
            canvas.drawText(state.badgeText, padX, metaY, badgePaint)

            val badgeWidth = badgePaint.measureText(state.badgeText)
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#94A3B8")
                textSize = dp(10.5f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            canvas.drawText(state.subText, padX + badgeWidth + dp(5f), metaY, subPaint)

            // Главный заголовок предмета
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = dp(23f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val titleY = metaY + dp(25f)
            canvas.drawText(state.mainTitle, padX, titleY, titlePaint)

            // Бейдж важной пометки (семестровая / зачёт / экзамен)
            var bottomTopOffset = titleY + dp(10f)
            if (state.noteText.isNotBlank()) {
                val noteLabel = "⚡ ${state.noteText.uppercase()}"
                val noteTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#FCD34D")
                    textSize = dp(9.5f)
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                val nw = noteTextPaint.measureText(noteLabel) + dp(14f)
                val nh = dp(18f)
                val noteRect = RectF(padX, titleY + dp(6f), padX + nw, titleY + dp(6f) + nh)
                val noteBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(46, 245, 158, 11)
                }
                canvas.drawRoundRect(noteRect, dp(5f), dp(5f), noteBg)
                canvas.drawText(noteLabel, noteRect.left + dp(7f), noteRect.centerY() + dp(3.2f), noteTextPaint)
                bottomTopOffset = noteRect.bottom + dp(8f)
            }

            // Кольцо обратного отсчёта + блок «Далее»
            val ringCenterX = padX + dp(24f)
            val ringCenterY = maxOf(bottomTopOffset + dp(22f), h - padY - dp(22f))
            val ringRadius = dp(20f)
            val ringRect = RectF(
                ringCenterX - ringRadius, ringCenterY - ringRadius,
                ringCenterX + ringRadius, ringCenterY + ringRadius
            )

            val ringBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = dp(4.5f)
                color = Color.argb(30, 255, 255, 255)
            }
            canvas.drawArc(ringRect, 0f, 360f, false, ringBgPaint)

            if (state.ringRatio != null && state.ringRatio > 0f) {
                val ringFgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = dp(4.5f)
                    strokeCap = Paint.Cap.ROUND
                    color = state.palette.primary
                }
                canvas.drawArc(ringRect, -90f, 360f * state.ringRatio, false, ringFgPaint)
            }

            val ringNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = if (state.ringText.length > 3) dp(10.5f) else dp(13.5f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val unitOffset = if (state.ringUnit.isNotEmpty()) dp(4f) else 0f
            canvas.drawText(state.ringText, ringCenterX, ringCenterY + dp(4.5f) - unitOffset, ringNumPaint)

            if (state.ringUnit.isNotEmpty()) {
                val ringUnitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#94A3B8")
                    textSize = dp(7.5f)
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(state.ringUnit, ringCenterX, ringCenterY + dp(13.5f), ringUnitPaint)
            }

            val nextX = ringCenterX + ringRadius + dp(11f)
            val nextLblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#94A3B8")
                textSize = dp(10.5f)
            }
            canvas.drawText(state.nextLabel, nextX, ringCenterY - dp(2f), nextLblPaint)

            val nextSubjPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#F1F5F9")
                textSize = dp(12.5f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            canvas.drawText(state.nextSubj, nextX, ringCenterY + dp(14f), nextSubjPaint)

            // Вертикальный разделитель
            val divPaint = Paint().apply {
                color = Color.argb(24, 255, 255, 255)
                strokeWidth = dp(1f)
            }
            canvas.drawLine(splitX, padY + dp(4f), splitX, h - padY - dp(4f), divPaint)

            // Правая колонка со списком пар
            val listLeft = splitX + dp(11f)
            val listRight = w - padX
            val count = state.items.size.coerceAtLeast(1)
            val gap = dp(5f)
            val availH = h - padY * 2f - gap * (count - 1)
            val rowH = (availH / count).coerceAtMost(dp(44f))
            val totalListH = rowH * count + gap * (count - 1)
            var curY = (h - totalListH) / 2f

            for (item in state.items) {
                val rowRect = RectF(listLeft, curY, listRight, curY + rowH)
                val isEmpty = !item.hasSubject()
                val isActive = item.num == state.activePair
                val isNext = item.num == state.nextPair
                val isPast = item.num in state.pastPairs

                val alphaMul = when {
                    isActive || isNext -> 1f
                    isEmpty -> 0.35f
                    isPast -> 0.45f
                    else -> 0.85f
                }

                val rowBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (isActive || isNext) {
                        Color.argb(52, Color.red(state.palette.primary), Color.green(state.palette.primary), Color.blue(state.palette.primary))
                    } else {
                        Color.argb((12 * alphaMul).toInt().coerceIn(4, 255), 255, 255, 255)
                    }
                }
                canvas.drawRoundRect(rowRect, dp(9f), dp(9f), rowBg)

                if (isActive || isNext) {
                    val rowBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = dp(1.2f)
                        color = Color.argb(120, Color.red(state.palette.primary), Color.green(state.palette.primary), Color.blue(state.palette.primary))
                    }
                    canvas.drawRoundRect(rowRect, dp(9f), dp(9f), rowBorder)
                }

                val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (isActive || isNext) state.palette.primary else Color.argb((150 * alphaMul).toInt().coerceIn(30, 255), 148, 163, 184)
                    textSize = dp(10.5f)
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                canvas.drawText(item.num.toString(), rowRect.left + dp(8f), rowRect.centerY() + dp(3.5f), numPaint)

                val subjPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (isActive || isNext) Color.WHITE else Color.argb((220 * alphaMul).toInt().coerceIn(50, 255), 203, 213, 225)
                    textSize = dp(11.5f)
                    typeface = Typeface.create(Typeface.SANS_SERIF, if (isActive || isNext) Typeface.BOLD else Typeface.NORMAL)
                }
                canvas.drawText(item.shortSubject(), rowRect.left + dp(22f), rowRect.centerY() + dp(4f), subjPaint)

                if (!isEmpty && item.room.isNotBlank()) {
                    val roomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = if (isActive || isNext) Color.WHITE else Color.argb((190 * alphaMul).toInt().coerceIn(40, 255), 203, 213, 225)
                        textSize = dp(10f)
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                        textAlign = Paint.Align.RIGHT
                    }
                    canvas.drawText(item.room, rowRect.right - dp(8f), rowRect.centerY() + dp(3.5f), roomPaint)
                }

                curY += rowH + gap
            }

            canvas.restore()
            return bmp
        }
    }
}
