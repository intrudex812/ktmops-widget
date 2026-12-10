package com.intrudex.ktmops

import android.animation.ValueAnimator
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import kotlin.concurrent.thread
import kotlin.math.cos
import kotlin.math.sin

class MainActivity : AppCompatActivity(), Choreographer.FrameCallback {

    private lateinit var auroraView: Aurora60FpsView
    private lateinit var periodText: TextView
    private lateinit var syncBtnText: TextView
    private lateinit var syncDotView: View
    private lateinit var heroDayText: TextView
    private lateinit var heroClockText: TextView
    private lateinit var heroBadgeText: TextView
    private lateinit var heroSubText: TextView
    private lateinit var heroTitleText: TextView
    private lateinit var heroNoteText: TextView
    private lateinit var heroRingView: ProgressRingView
    private lateinit var heroNextLabel: TextView
    private lateinit var heroNextSubj: TextView
    private lateinit var dayTabsRow: LinearLayout
    private lateinit var selectedDayTitle: TextView
    private lateinit var scheduleContainer: LinearLayout

    private var currentPrimary: Int = Color.parseColor("#38BDF8")
    private var currentSecondary: Int = Color.parseColor("#818CF8")
    private var currentTertiary: Int = Color.parseColor("#0EA5E9")
    private var colorAnimator: ValueAnimator? = null
    private var isRunning60Fps = false

    private var cachedData: ScheduleData = ScheduleData()
    private var lastUiState: WidgetUiState? = null
    private var selectedDayKey: String? = null
    private var isSyncing = false

    private val handler = Handler(Looper.getMainLooper())
    private val minuteUpdater = object : Runnable {
        override fun run() {
            refreshUiFromCache()
            handler.postDelayed(this, 15_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        val root = FrameLayout(this)
        auroraView = Aurora60FpsView(this)
        root.addView(
            auroraView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(14f), dp(18f), dp(28f))
        }

        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }

        // === ВЕРХНЯЯ ПАНЕЛЬ ===
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val titleTv = TextView(this).apply {
            text = "РУ-1 / ТЭ-1"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = -0.02f
        }

        periodText = TextView(this).apply {
            text = "Загрузка расписания..."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, dp(2f), 0, 0)
        }

        titleCol.addView(titleTv)
        titleCol.addView(periodText)

        val syncPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(8f), dp(14f), dp(8f))
            background = makeGlassDrawable(
                radiusDp = 99f,
                fillColor = Color.argb(26, 255, 255, 255),
                strokeColor = Color.argb(46, 255, 255, 255),
                strokeDp = 1f
            )
            setOnClickListener {
                if (!isSyncing) syncNow()
            }
        }

        syncDotView = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(7f), dp(7f)).apply {
                marginEnd = dp(7f)
            }
            background = makeCircleDrawable(Color.parseColor("#38BDF8"))
        }

        syncBtnText = TextView(this).apply {
            text = "Обновить"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(Color.parseColor("#F1F5F9"))
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        syncPill.addView(syncDotView)
        syncPill.addView(syncBtnText)

        headerRow.addView(titleCol)
        headerRow.addView(syncPill)
        content.addView(headerRow)

        // === ГЛАВНАЯ КАРТОЧКА ТЕКУЩЕЙ ПАРЫ ===
        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(16f), dp(18f), dp(18f))
            background = makeGlassDrawable(
                radiusDp = 24f,
                fillColor = Color.argb(135, 13, 18, 30),
                strokeColor = Color.argb(42, 255, 255, 255),
                strokeDp = 1f
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16f)
            }
        }

        val heroTopRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        heroDayText = TextView(this).apply {
            text = "ЗАГРУЗКА"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTextColor(Color.parseColor("#E2E8F0"))
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.07f
            setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
            background = makeGlassDrawable(
                radiusDp = 99f,
                fillColor = Color.argb(24, 255, 255, 255),
                strokeColor = Color.argb(35, 255, 255, 255),
                strokeDp = 0.8f
            )
        }

        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        heroClockText = TextView(this).apply {
            text = "00:00"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        heroTopRow.addView(heroDayText)
        heroTopRow.addView(spacer)
        heroTopRow.addView(heroClockText)
        heroCard.addView(heroTopRow)

        val metaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12f), 0, 0)
        }

        heroBadgeText = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(currentPrimary)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.03f
        }

        heroSubText = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(dp(6f), 0, 0, 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        metaRow.addView(heroBadgeText)
        metaRow.addView(heroSubText)
        heroCard.addView(metaRow)

        heroTitleText = TextView(this).apply {
            text = "..."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = -0.025f
            setPadding(0, dp(4f), 0, 0)
        }
        heroCard.addView(heroTitleText)

        heroNoteText = TextView(this).apply {
            visibility = View.GONE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(Color.parseColor("#FCD34D"))
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.04f
            setPadding(dp(9f), dp(4f), dp(9f), dp(4f))
            background = makeGlassDrawable(
                radiusDp = 8f,
                fillColor = Color.argb(42, 245, 158, 11),
                strokeColor = Color.argb(115, 251, 191, 36),
                strokeDp = 1f
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8f)
            }
        }
        heroCard.addView(heroNoteText)

        // Кольцо обратного отсчёта + блок «Далее»
        val heroBottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16f), 0, 0)
        }

        heroRingView = ProgressRingView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(62f), dp(62f)).apply {
                marginEnd = dp(14f)
            }
        }

        val nextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        heroNextLabel = TextView(this).apply {
            text = "Далее:"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(Color.parseColor("#94A3B8"))
        }

        heroNextSubj = TextView(this).apply {
            text = "—"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(Color.parseColor("#F8FAFC"))
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(0, dp(2f), 0, 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        nextCol.addView(heroNextLabel)
        nextCol.addView(heroNextSubj)
        heroBottom.addView(heroRingView)
        heroBottom.addView(nextCol)
        heroCard.addView(heroBottom)
        content.addView(heroCard)

        // === ПЕРЕКЛЮЧАТЕЛЬ ДНЕЙ НЕДЕЛИ (ПН – СБ) ===
        dayTabsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(18f)
            }
        }
        content.addView(dayTabsRow)

        selectedDayTitle = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
            setPadding(dp(4f), dp(16f), 0, dp(8f))
        }
        content.addView(selectedDayTitle)

        // === СПИСОК ПАР ВЫБРАННОГО ДНЯ ===
        scheduleContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(scheduleContainer)

        // === КАРТОЧКА РАСПИСАНИЯ ЗВОНКОВ ===
        content.addView(buildBellScheduleCard())

        scroll.addView(content)
        root.addView(scroll)
        setContentView(root)

        refreshUiFromCache()
        syncNow()
    }

    override fun onResume() {
        super.onResume()
        isRunning60Fps = true
        Choreographer.getInstance().postFrameCallback(this)
        handler.post(minuteUpdater)
    }

    override fun onPause() {
        super.onPause()
        isRunning60Fps = false
        Choreographer.getInstance().removeFrameCallback(this)
        handler.removeCallbacks(minuteUpdater)
        colorAnimator?.cancel()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!isRunning60Fps) return
        auroraView.tickFrame(frameTimeNanos)
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun refreshUiFromCache() {
        val prefs = getSharedPreferences(ScheduleWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val rawJson = prefs.getString(ScheduleWidgetProvider.KEY_JSON, null)
        val isOnline = prefs.getBoolean(ScheduleWidgetProvider.KEY_ONLINE, false)

        cachedData = ScheduleEngine.parseSchedule(rawJson)
        val ui = ScheduleEngine.computeState(cachedData, isOnline)
        lastUiState = ui

        if (selectedDayKey == null) {
            selectedDayKey = if (ui.displayDayKey == "sun") "mon" else ui.displayDayKey
        }

        animatePalette(ui.palette.primary, ui.palette.secondary, ui.palette.tertiary)

        periodText.text = when {
            ui.period.isNotBlank() -> ui.period
            isOnline -> "Синхронизировано"
            else -> "Офлайн-кэш"
        }

        if (!isSyncing) {
            syncDotView.background = makeCircleDrawable(
                if (isOnline) Color.parseColor("#34D399") else Color.parseColor("#FBBF24")
            )
            syncBtnText.text = "Обновить"
        }

        val now = Calendar.getInstance()
        heroClockText.text = String.format("%02d:%02d", now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE))

        heroDayText.text = ui.dayLabel
        heroBadgeText.text = ui.badgeText
        heroBadgeText.setTextColor(ui.palette.primary)
        heroSubText.text = ui.subText
        heroTitleText.text = ui.mainTitle
        heroTitleText.setTextColor(ui.palette.titleColor)

        if (ui.noteText.isNotBlank()) {
            heroNoteText.text = "⚡ ${ui.noteText.uppercase()}"
            heroNoteText.visibility = View.VISIBLE
        } else {
            heroNoteText.visibility = View.GONE
        }

        heroRingView.setState(
            ratio = ui.ringRatio ?: 0f,
            text = ui.ringText,
            unit = ui.ringUnit,
            primary = ui.palette.primary,
            secondary = ui.palette.secondary
        )
        heroNextLabel.text = ui.nextLabel
        heroNextSubj.text = ui.nextSubj

        renderDayTabs()
        renderSelectedDaySchedule()
    }

    private fun renderDayTabs() {
        val todayKey = ScheduleEngine.todayKey()
        val accent = lastUiState?.palette?.primary ?: currentPrimary
        dayTabsRow.removeAllViews()

        ScheduleEngine.weekDays.forEachIndexed { idx, (key, shortName) ->
            val isSelected = key == selectedDayKey
            val isToday = key == todayKey

            val tab = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(0, dp(9f), 0, dp(7f))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = dp(6f)
                }
                background = makeGlassDrawable(
                    radiusDp = 13f,
                    fillColor = if (isSelected) withAlpha(accent, 52) else Color.argb(18, 255, 255, 255),
                    strokeColor = if (isSelected) withAlpha(accent, 145) else Color.argb(24, 255, 255, 255),
                    strokeDp = 1f
                )
                setOnClickListener {
                    selectedDayKey = key
                    renderDayTabs()
                    renderSelectedDaySchedule()
                }
            }

            val label = TextView(this).apply {
                text = shortName
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(if (isSelected) Color.WHITE else Color.parseColor("#94A3B8"))
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }

            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(4.5f), dp(4.5f)).apply {
                    topMargin = dp(4f)
                }
                visibility = if (isToday) View.VISIBLE else View.INVISIBLE
                background = makeCircleDrawable(accent)
            }

            tab.addView(label)
            tab.addView(dot)
            dayTabsRow.addView(tab)
        }
    }

    private fun renderSelectedDaySchedule() {
        val dayKey = selectedDayKey ?: "mon"
        val ui = lastUiState
        val accent = ui?.palette?.primary ?: currentPrimary
        val items = ScheduleEngine.dayItemsForKey(cachedData.days, dayKey)
        val isDisplayDay = ui != null && ui.displayDayKey == dayKey
        val hasAnyLesson = items.any { it.hasSubject() }

        val fullName = ScheduleEngine.fullDayNames[dayKey] ?: ""
        selectedDayTitle.text = if (dayKey == ScheduleEngine.todayKey()) {
            "РАСПИСАНИЕ · $fullName (СЕГОДНЯ)"
        } else {
            "РАСПИСАНИЕ · $fullName"
        }

        scheduleContainer.removeAllViews()

        if (!hasAnyLesson) {
            val emptyCard = TextView(this).apply {
                text = "В этот день пар нет — можно отдыхать"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                setTextColor(Color.parseColor("#94A3B8"))
                gravity = Gravity.CENTER
                setPadding(dp(20f), dp(26f), dp(20f), dp(26f))
                background = makeGlassDrawable(
                    radiusDp = 18f,
                    fillColor = Color.argb(90, 15, 20, 32),
                    strokeColor = Color.argb(26, 255, 255, 255),
                    strokeDp = 1f
                )
            }
            scheduleContainer.addView(emptyCard)
            return
        }

        for (item in items) {
            val isEmpty = !item.hasSubject()
            val isActive = isDisplayDay && ui?.activePair == item.num
            val isNext = isDisplayDay && ui?.nextPair == item.num
            val isHighlight = isActive || isNext
            val isPast = isDisplayDay && ui != null && item.num in ui.pastPairs

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12f), dp(12f), dp(14f), dp(12f))
                alpha = when {
                    isHighlight -> 1f
                    isEmpty -> 0.42f
                    isPast -> 0.55f
                    else -> 0.96f
                }
                background = makeGlassDrawable(
                    radiusDp = 16f,
                    fillColor = if (isHighlight) withAlpha(accent, 44) else Color.argb(105, 13, 18, 30),
                    strokeColor = if (isHighlight) withAlpha(accent, 135) else Color.argb(26, 255, 255, 255),
                    strokeDp = 1f
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(9f)
                }
            }

            // Номер пары в квадратном стеклянном бейдже
            val numBadge = TextView(this).apply {
                text = item.num.toString()
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(if (isHighlight) accent else Color.parseColor("#CBD5E1"))
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                background = makeGlassDrawable(
                    radiusDp = 11f,
                    fillColor = if (isHighlight) withAlpha(accent, 38) else Color.argb(18, 255, 255, 255),
                    strokeColor = if (isHighlight) withAlpha(accent, 95) else Color.argb(24, 255, 255, 255),
                    strokeDp = 0.8f
                )
                layoutParams = LinearLayout.LayoutParams(dp(34f), dp(34f)).apply {
                    marginEnd = dp(12f)
                }
            }

            // Центр: название предмета + время + пометка
            val midCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val subjTv = TextView(this).apply {
                text = if (isEmpty) "Окно / нет пары" else item.subject
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(if (isEmpty) Color.parseColor("#64748B") else Color.WHITE)
                typeface = Typeface.create(
                    Typeface.SANS_SERIF,
                    if (isHighlight) Typeface.BOLD else Typeface.NORMAL
                )
            }

            val timeTv = TextView(this).apply {
                val timeRange = ScheduleEngine.pairTimeRange(item.num)
                val statusTag = when {
                    isActive -> " · Сейчас"
                    isNext -> " · Далее"
                    else -> ""
                }
                text = "$timeRange$statusTag"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(if (isHighlight) accent else Color.parseColor("#94A3B8"))
                setPadding(0, dp(2f), 0, 0)
            }

            midCol.addView(subjTv)
            midCol.addView(timeTv)

            if (!isEmpty && item.note.isNotBlank()) {
                val noteBadge = TextView(this).apply {
                    text = "⚡ ${item.note}"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    setTextColor(Color.parseColor("#FCD34D"))
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    setPadding(dp(7f), dp(2f), dp(7f), dp(2f))
                    background = makeGlassDrawable(
                        radiusDp = 6f,
                        fillColor = Color.argb(44, 245, 158, 11),
                        strokeColor = Color.argb(95, 251, 191, 36),
                        strokeDp = 0.8f
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = dp(5f)
                    }
                }
                midCol.addView(noteBadge)
            }

            card.addView(numBadge)
            card.addView(midCol)

            // Справа: бейдж кабинета
            if (!isEmpty && item.room.isNotBlank()) {
                val roomBadge = TextView(this).apply {
                    text = if (item.room.all { it.isDigit() }) "каб. ${item.room}" else item.room
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    setTextColor(if (isHighlight) Color.WHITE else Color.parseColor("#CBD5E1"))
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    setPadding(dp(9f), dp(5f), dp(9f), dp(5f))
                    background = makeGlassDrawable(
                        radiusDp = 9f,
                        fillColor = if (isHighlight) Color.argb(44, 255, 255, 255) else Color.argb(20, 255, 255, 255),
                        strokeColor = Color.argb(30, 255, 255, 255),
                        strokeDp = 0.8f
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginStart = dp(8f)
                    }
                }
                card.addView(roomBadge)
            }

            scheduleContainer.addView(card)
        }
    }

    private fun buildBellScheduleCard(): LinearLayout {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(14f)
            }
        }

        val sectionTitle = TextView(this).apply {
            text = "РАСПИСАНИЕ ЗВОНКОВ"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
            setPadding(dp(4f), 0, 0, dp(8f))
        }
        wrapper.addView(sectionTitle)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            background = makeGlassDrawable(
                radiusDp = 18f,
                fillColor = Color.argb(95, 13, 18, 30),
                strokeColor = Color.argb(26, 255, 255, 255),
                strokeDp = 1f
            )
        }

        val bells = listOf(
            "1 пара" to "09:00–09:40  ·  09:45–10:25",
            "2 пара" to "10:35–11:15  ·  11:20–12:00",
            "3 пара" to "12:30–13:10  ·  13:15–13:55",
            "4 пара" to "14:05–14:45  ·  14:50–15:30",
            "5 пара" to "15:40–17:00"
        )

        bells.forEachIndexed { idx, (pair, time) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(5f), 0, dp(5f))
            }
            val left = TextView(this).apply {
                text = pair
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(Color.parseColor("#CBD5E1"))
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val right = TextView(this).apply {
                text = time
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(Color.parseColor("#94A3B8"))
            }
            row.addView(left)
            row.addView(right)
            card.addView(row)

            if (idx < bells.lastIndex) {
                val sep = View(this).apply {
                    setBackgroundColor(Color.argb(18, 255, 255, 255))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                }
                card.addView(sep)
            }
        }

        wrapper.addView(card)
        return wrapper
    }

    private fun syncNow() {
        isSyncing = true
        syncBtnText.text = "Загрузка..."
        syncDotView.background = makeCircleDrawable(Color.parseColor("#38BDF8"))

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
                        getSharedPreferences(ScheduleWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE).edit()
                            .putString(ScheduleWidgetProvider.KEY_JSON, body)
                            .putBoolean(ScheduleWidgetProvider.KEY_ONLINE, true)
                            .apply()
                    }
                }
                conn.disconnect()
            } catch (_: Exception) {
                getSharedPreferences(ScheduleWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE).edit()
                    .putBoolean(ScheduleWidgetProvider.KEY_ONLINE, false)
                    .apply()
            }

            val mgr = AppWidgetManager.getInstance(this)
            val ids = mgr.getAppWidgetIds(ComponentName(this, ScheduleWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                ScheduleWidgetProvider.renderAll(this, mgr, ids)
            }
            ScheduleWidgetProvider.scheduleNextMinuteTick(this)

            runOnUiThread {
                isSyncing = false
                refreshUiFromCache()
            }
        }
    }

    private fun animatePalette(targetP: Int, targetS: Int, targetT: Int) {
        if (targetP == currentPrimary && targetS == currentSecondary && targetT == currentTertiary) return
        colorAnimator?.cancel()
        val startP = currentPrimary
        val startS = currentSecondary
        val startT = currentTertiary
        colorAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 800L
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                currentPrimary = blendColor(startP, targetP, f)
                currentSecondary = blendColor(startS, targetS, f)
                currentTertiary = blendColor(startT, targetT, f)
                auroraView.setColors(currentPrimary, currentSecondary, currentTertiary)
                heroBadgeText.setTextColor(currentPrimary)
            }
            start()
        }
    }

    private fun blendColor(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val a = (Color.alpha(c1) * inv + Color.alpha(c2) * ratio).toInt()
        val r = (Color.red(c1) * inv + Color.red(c2) * ratio).toInt()
        val g = (Color.green(c1) * inv + Color.green(c2) * ratio).toInt()
        val b = (Color.blue(c1) * inv + Color.blue(c2) * ratio).toInt()
        return Color.argb(a, r, g, b)
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }

    private fun dp(v: Float): Int {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
    }

    private fun dpF(v: Float): Float {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
    }

    private fun makeGlassDrawable(radiusDp: Float, fillColor: Int, strokeColor: Int, strokeDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpF(radiusDp)
            setColor(fillColor)
            setStroke(dp(strokeDp).coerceAtLeast(1), strokeColor)
        }
    }

    private fun makeCircleDrawable(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
    }

    // === КАСТОМНОЕ НЕОНОВОЕ КОЛЬЦО ПРОГРЕССА ===
    private class ProgressRingView(context: Context) : View(context) {
        private var ratio = 0f
        private var mainText = "—"
        private var unitText = ""
        private var primaryColor = Color.parseColor("#38BDF8")
        private var secondaryColor = Color.parseColor("#818CF8")

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.argb(30, 255, 255, 255)
        }
        private val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F8FAFC")
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        private val rect = RectF()

        fun setState(ratio: Float, text: String, unit: String, primary: Int, secondary: Int) {
            this.ratio = ratio.coerceIn(0f, 1f)
            this.mainText = text
            this.unitText = unit
            this.primaryColor = primary
            this.secondaryColor = secondary
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val size = minOf(width, height).toFloat().coerceAtLeast(1f)
            val stroke = size * 0.095f
            val pad = stroke * 1.1f
            val cx = width / 2f
            val cy = height / 2f
            rect.set(cx - size / 2f + pad, cy - size / 2f + pad, cx + size / 2f - pad, cy + size / 2f - pad)

            bgPaint.strokeWidth = stroke
            canvas.drawArc(rect, 0f, 360f, false, bgPaint)

            if (ratio > 0f) {
                val matrix = Matrix().apply { postRotate(-90f, cx, cy) }
                fgPaint.strokeWidth = stroke
                fgPaint.shader = SweepGradient(
                    cx, cy,
                    intArrayOf(primaryColor, secondaryColor, primaryColor),
                    floatArrayOf(0f, 0.55f, 1f)
                ).apply { setLocalMatrix(matrix) }
                canvas.drawArc(rect, -90f, 360f * ratio.coerceAtLeast(0.02f), false, fgPaint)
            }

            numPaint.textSize = if (mainText.length > 3) size * 0.22f else size * 0.29f
            val fmNum = numPaint.fontMetrics
            if (unitText.isNotEmpty()) {
                val numBase = (cy - size * 0.08f) - (fmNum.ascent + fmNum.descent) / 2f
                canvas.drawText(mainText, cx, numBase, numPaint)

                unitPaint.textSize = size * 0.145f
                val fmUnit = unitPaint.fontMetrics
                val unitBase = (cy + size * 0.15f) - (fmUnit.ascent + fmUnit.descent) / 2f
                canvas.drawText(unitText, cx, unitBase, unitPaint)
            } else {
                val numBase = cy - (fmNum.ascent + fmNum.descent) / 2f
                canvas.drawText(mainText, cx, numBase, numPaint)
            }
        }
    }

    // === ПЛАВНЫЙ 60 FPS ФОН ===
    private class Aurora60FpsView(context: Context) : View(context) {
        private var primaryColor = Color.parseColor("#38BDF8")
        private var secondaryColor = Color.parseColor("#818CF8")
        private var tertiaryColor = Color.parseColor("#0EA5E9")
        private var phase = 0f

        private val paint1 = Paint(Paint.ANTI_ALIAS_FLAG)
        private val paint2 = Paint(Paint.ANTI_ALIAS_FLAG)
        private val paint3 = Paint(Paint.ANTI_ALIAS_FLAG)

        fun setColors(p: Int, s: Int, t: Int) {
            primaryColor = p
            secondaryColor = s
            tertiaryColor = t
        }

        fun tickFrame(frameTimeNanos: Long) {
            phase = ((frameTimeNanos / 1_000_000_000.0) * 0.45).toFloat()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat().coerceAtLeast(1f)
            val h = height.toFloat().coerceAtLeast(1f)

            canvas.drawColor(Color.parseColor("#07090E"))

            val cx1 = w * (0.20f + 0.18f * cos(phase))
            val cy1 = h * (0.14f + 0.10f * sin(phase * 0.8f))
            paint1.shader = RadialGradient(
                cx1, cy1, w * 0.85f,
                Color.argb(115, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, paint1)

            val cx2 = w * (0.82f + 0.16f * sin(phase * 0.7f))
            val cy2 = h * (0.68f + 0.14f * cos(phase * 0.9f))
            paint2.shader = RadialGradient(
                cx2, cy2, w * 0.80f,
                Color.argb(98, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)),
                Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, paint2)

            val cx3 = w * (0.50f + 0.14f * cos(phase * 0.6f + 1.2f))
            val cy3 = h * (0.40f + 0.12f * sin(phase * 0.5f))
            paint3.shader = RadialGradient(
                cx3, cy3, w * 0.65f,
                Color.argb(58, Color.red(tertiaryColor), Color.green(tertiaryColor), Color.blue(tertiaryColor)),
                Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, paint3)
        }
    }
}
