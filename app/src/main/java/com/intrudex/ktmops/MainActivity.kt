package com.intrudex.ktmops

import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.cos
import kotlin.math.sin

class MainActivity : AppCompatActivity() {

    private lateinit var rootFrame: FrameLayout
    private lateinit var mainContainer: FrameLayout
    private lateinit var photoOverlay: FrameLayout
    private lateinit var zoomPhotoView: ZoomablePhotoView

    private var cachedData: ScheduleData = ScheduleData()
    private var selectedDayKey: String? = null
    private var isSyncing = false

    private val handler = Handler(Looper.getMainLooper())
    private val minuteUpdater = object : Runnable {
        override fun run() {
            rebuildScreen()
            handler.postDelayed(this, 15_000L)
        }
    }

    private val pickSchedulePhotoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val ok = ThemePrefs.saveImageFromUri(this, uri, ThemePrefs.FILE_SCHEDULE_PHOTO, maxDim = 2400)
            if (ok) {
                Toast.makeText(this, "Фото расписания сохранено", Toast.LENGTH_SHORT).show()
                rebuildScreen()
                openPhotoOverlay()
            } else {
                Toast.makeText(this, "Не удалось загрузить изображение", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        rootFrame = FrameLayout(this)
        mainContainer = FrameLayout(this)
        rootFrame.addView(
            mainContainer,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        photoOverlay = buildPhotoOverlay()
        photoOverlay.visibility = View.GONE
        rootFrame.addView(
            photoOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(rootFrame)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (photoOverlay.visibility == View.VISIBLE) {
                    closePhotoOverlay()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        rebuildScreen()
        syncNow()
    }

    override fun onResume() {
        super.onResume()
        rebuildScreen()
        handler.postDelayed(minuteUpdater, 15_000L)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(minuteUpdater)
    }

    private fun rebuildScreen() {
        val config = ThemePrefs.load(this)
        val colors = ThemePrefs.colorsFor(config)
        val tfReg = ThemePrefs.resolveTypeface(config.font, bold = false)
        val tfBold = ThemePrefs.resolveTypeface(config.font, bold = true)

        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = colors.isLight
            isAppearanceLightNavigationBars = colors.isLight
        }

        val prefs = getSharedPreferences(ScheduleWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val rawJson = prefs.getString(ScheduleWidgetProvider.KEY_JSON, null)
        val isOnline = prefs.getBoolean(ScheduleWidgetProvider.KEY_ONLINE, false)

        cachedData = ScheduleEngine.parseSchedule(rawJson)
        val ui = ScheduleEngine.computeState(cachedData, isOnline)
        if (selectedDayKey == null) {
            selectedDayKey = if (ui.displayDayKey == "sun") "mon" else ui.displayDayKey
        }

        val activeAccent = if (ui.mode == "break" || ui.mode == "before") colors.success else colors.accent
        val hasSchedulePhoto = ThemePrefs.hasImage(this, ThemePrefs.FILE_SCHEDULE_PHOTO)

        mainContainer.setBackgroundColor(colors.bg)
        mainContainer.removeAllViews()

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(14f), dp(18f), dp(36f))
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

        val groupTitle = TextView(this).apply {
            text = "РУ-1 / ТЭ-1"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTextColor(colors.textPrimary)
            typeface = tfBold
            letterSpacing = -0.025f
        }

        val periodSub = TextView(this).apply {
            text = when {
                isSyncing -> "Обновление..."
                ui.period.isNotBlank() -> ui.period
                isOnline -> "Синхронизировано"
                else -> "Офлайн-кэш"
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colors.textSecondary)
            typeface = tfReg
            setPadding(0, dp(2f), 0, 0)
        }

        titleCol.addView(groupTitle)
        titleCol.addView(periodSub)

        // 3 минималистичные кнопки действий: Фото, Обновить, Шестерёнка
        val photoBtn = makeIconBtn(IconKind.PHOTO, colors, highlightDot = hasSchedulePhoto) {
            if (hasSchedulePhoto) {
                openPhotoOverlay()
            } else {
                pickSchedulePhotoLauncher.launch("image/*")
            }
        }
        val refreshBtn = makeIconBtn(IconKind.REFRESH, colors, highlightDot = false) {
            if (!isSyncing) syncNow()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8f)
        }
        val gearBtn = makeIconBtn(IconKind.GEAR, colors, highlightDot = false) {
            startActivity(Intent(this, SettingsActivity::class.java))
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8f)
        }

        headerRow.addView(titleCol)
        headerRow.addView(photoBtn)
        headerRow.addView(refreshBtn)
        headerRow.addView(gearBtn)
        col.addView(headerRow)

        // === ПЛАШКА ПРИКРЕПЛЁННОГО ФОТО РАСПИСАНИЯ ===
        if (hasSchedulePhoto) {
            val photoBanner = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
                background = makeCardDrawable(14f, colors.card, colors.border, 1f)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(14f)
                }
                setOnClickListener { openPhotoOverlay() }
            }

            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(7f), dp(7f)).apply {
                    marginEnd = dp(10f)
                }
                background = makeCircle(colors.accent)
            }

            val bannerText = TextView(this).apply {
                text = "Фото расписания прикреплено"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(colors.textPrimary)
                typeface = tfBold
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val bannerAction = TextView(this).apply {
                text = "Открыть →"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(colors.accent)
                typeface = tfBold
            }

            photoBanner.addView(dot)
            photoBanner.addView(bannerText)
            photoBanner.addView(bannerAction)
            col.addView(photoBanner)
        }

        // === ГЛАВНАЯ КАРТОЧКА ТЕКУЩЕЙ ПАРЫ ===
        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
            background = makeCardDrawable(18f, colors.card, colors.border, 1f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(14f)
            }
        }

        val heroTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val statusDot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(7f), dp(7f)).apply {
                marginEnd = dp(7f)
            }
            background = makeCircle(activeAccent)
        }

        val statusLabel = TextView(this).apply {
            text = "${ui.statusTag} · ${ui.dayLabel}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTextColor(colors.textSecondary)
            typeface = tfBold
            letterSpacing = 0.08f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        val now = Calendar.getInstance()
        val clockTv = TextView(this).apply {
            text = String.format(Locale.US, "%02d:%02d", now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(colors.textSecondary)
            typeface = tfBold
            fontFeatureSettings = "tnum"
        }

        heroTop.addView(statusDot)
        heroTop.addView(statusLabel)
        heroTop.addView(clockTv)
        heroCard.addView(heroTop)

        val subjectTv = TextView(this).apply {
            text = ui.mainTitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            setTextColor(colors.textPrimary)
            typeface = tfBold
            letterSpacing = -0.03f
            setPadding(0, dp(10f), 0, 0)
        }
        heroCard.addView(subjectTv)

        val metaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6f), 0, 0)
        }

        val pairInfoTv = TextView(this).apply {
            val windowStr = if (ui.timeWindowText.isNotBlank()) " · ${ui.timeWindowText}" else ""
            text = "${ui.badgeText}$windowStr"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(activeAccent)
            typeface = tfBold
            fontFeatureSettings = "tnum"
        }
        metaRow.addView(pairInfoTv)

        if (ui.roomText.isNotBlank()) {
            val roomTag = TextView(this).apply {
                text = if (ui.roomText.all { it.isDigit() }) "каб. ${ui.roomText}" else ui.roomText
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(colors.textPrimary)
                typeface = tfBold
                fontFeatureSettings = "tnum"
                setPadding(dp(8f), dp(2.5f), dp(8f), dp(2.5f))
                background = makeCardDrawable(7f, colors.cardAlt, colors.border, 0.8f)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(10f)
                }
            }
            metaRow.addView(roomTag)
        }
        heroCard.addView(metaRow)

        if (ui.noteText.isNotBlank()) {
            val noteTv = TextView(this).apply {
                text = ui.noteText.uppercase()
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setTextColor(colors.warning)
                typeface = tfBold
                letterSpacing = 0.05f
                setPadding(dp(8f), dp(3f), dp(8f), dp(3f))
                background = makeCardDrawable(
                    6f,
                    ThemePrefs.withAlpha(colors.warning, if (colors.isLight) 30 else 36),
                    ThemePrefs.withAlpha(colors.warning, 90),
                    0.8f
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(8f)
                }
            }
            heroCard.addView(noteTv)
        }

        // Тонкий разделитель перед блоком прогресса
        heroCard.addView(View(this).apply {
            setBackgroundColor(colors.border)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1f)).apply {
                topMargin = dp(14f)
                bottomMargin = dp(12f)
            }
        })

        // Блок остатка времени и следующей пары
        val progressMeta = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val remainTv = TextView(this).apply {
            text = if (ui.ringUnit.isNotBlank()) "${ui.ringText} ${ui.ringUnit.lowercase()}" else ui.ringText
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(colors.textPrimary)
            typeface = tfBold
            fontFeatureSettings = "tnum"
        }

        val nextTv = TextView(this).apply {
            text = "${ui.nextLabel} ${ui.nextSubj}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(colors.textSecondary)
            typeface = tfReg
            gravity = Gravity.END
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12f)
            }
        }

        progressMeta.addView(remainTv)
        progressMeta.addView(nextTv)
        heroCard.addView(progressMeta)

        // Линейный прогресс-бар
        val barView = LinearProgressBarView(this).apply {
            setProgress(ui.ringRatio ?: 0f, activeAccent, colors.cardAlt)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(5f)).apply {
                topMargin = dp(10f)
            }
        }
        heroCard.addView(barView)
        col.addView(heroCard)

        // === ПЕРЕКЛЮЧАТЕЛЬ ДНЕЙ НЕДЕЛИ ===
        val tabsBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            background = makeCardDrawable(14f, colors.card, colors.border, 1f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16f)
            }
        }

        val todayKey = ScheduleEngine.todayKey()
        ScheduleEngine.weekDays.forEachIndexed { idx, (key, shortName) ->
            val isSelected = key == selectedDayKey
            val isToday = key == todayKey

            val tab = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(0, dp(8f), 0, dp(6f))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = dp(3f)
                }
                background = if (isSelected) {
                    makeCardDrawable(10f, colors.accent, colors.accent, 0f)
                } else {
                    null
                }
                setOnClickListener {
                    selectedDayKey = key
                    rebuildScreen()
                }
            }

            val selectedTextColor = if (ThemePrefs.isDarkColor(colors.accent)) Color.WHITE else Color.parseColor("#111113")
            val lbl = TextView(this).apply {
                text = shortName
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(if (isSelected) selectedTextColor else colors.textSecondary)
                typeface = tfBold
            }

            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(4f), dp(4f)).apply {
                    topMargin = dp(3.5f)
                }
                visibility = if (isToday) View.VISIBLE else View.INVISIBLE
                background = makeCircle(if (isSelected) selectedTextColor else colors.accent)
            }

            tab.addView(lbl)
            tab.addView(dot)
            tabsBar.addView(tab)
        }
        col.addView(tabsBar)

        // === СПИСОК ПАР ВЫБРАННОГО ДНЯ ===
        val dayKey = selectedDayKey ?: "mon"
        val dayItems = ScheduleEngine.dayItemsForKey(cachedData.days, dayKey)
        val isDisplayDay = ui.displayDayKey == dayKey
        val highlightPair = if (isDisplayDay) ui.highlightedPair else null
        val dayTitle = ScheduleEngine.fullDayNames[dayKey] ?: ""

        val sectionHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), dp(16f), dp(2f), dp(8f))
        }

        val dayHeaderTv = TextView(this).apply {
            text = if (dayKey == todayKey) "$dayTitle · СЕГОДНЯ" else dayTitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(colors.textMuted)
            typeface = tfBold
            letterSpacing = 0.08f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val activeCount = dayItems.count { it.hasSubject() }
        val countTv = TextView(this).apply {
            text = when (activeCount) {
                0 -> "выходной"
                1 -> "1 пара"
                2, 3, 4 -> "$activeCount пары"
                else -> "$activeCount пар"
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(colors.textMuted)
            typeface = tfReg
        }
        sectionHeader.addView(dayHeaderTv)
        sectionHeader.addView(countTv)
        col.addView(sectionHeader)

        val listCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardDrawable(18f, colors.card, colors.border, 1f)
        }

        if (activeCount == 0) {
            listCard.addView(TextView(this).apply {
                text = "В этот день пар нет"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(colors.textSecondary)
                typeface = tfReg
                gravity = Gravity.CENTER
                setPadding(dp(18f), dp(28f), dp(18f), dp(28f))
            })
        } else {
            dayItems.forEachIndexed { idx, item ->
                val isEmpty = !item.hasSubject()
                val isHighlight = highlightPair != null && item.num == highlightPair
                val isCurrent = isHighlight && ui.activePair == item.num
                val isPast = !isHighlight && isDisplayDay && item.num in ui.pastPairs

                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(14f), dp(13f), dp(14f), dp(13f))
                    alpha = when {
                        isHighlight -> 1f
                        isEmpty -> 0.40f
                        isPast -> 0.50f
                        else -> 1f
                    }
                    if (isHighlight) {
                        setBackgroundColor(ThemePrefs.withAlpha(activeAccent, if (colors.isLight) 20 else 28))
                    }
                }

                // Время пары
                val timeCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.END
                    layoutParams = LinearLayout.LayoutParams(dp(44f), LinearLayout.LayoutParams.WRAP_CONTENT)
                }
                timeCol.addView(TextView(this).apply {
                    text = ScheduleEngine.pairStartStr(item.num)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    setTextColor(if (isHighlight) colors.textPrimary else colors.textSecondary)
                    typeface = tfBold
                    fontFeatureSettings = "tnum"
                })
                timeCol.addView(TextView(this).apply {
                    text = ScheduleEngine.pairEndStr(item.num)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setTextColor(colors.textMuted)
                    typeface = tfReg
                    fontFeatureSettings = "tnum"
                })

                // Полоска статуса
                val strip = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        dp(if (isHighlight) 3f else 1.5f),
                        dp(32f)
                    ).apply {
                        marginStart = dp(11f)
                        marginEnd = dp(12f)
                    }
                    background = GradientDrawable().apply {
                        cornerRadius = dpF(99f)
                        setColor(
                            when {
                                isHighlight -> activeAccent
                                isPast -> colors.textMuted
                                else -> colors.border
                            }
                        )
                    }
                }

                // Центр: предмет + пометка
                val midCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }

                val pairTop = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                pairTop.addView(TextView(this).apply {
                    text = if (isPast) "✓ ПАРА ${item.num}" else "ПАРА ${item.num}"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    setTextColor(if (isHighlight) activeAccent else colors.textMuted)
                    typeface = tfBold
                    letterSpacing = 0.06f
                })
                if (isHighlight) {
                    pairTop.addView(TextView(this).apply {
                        text = if (isCurrent) "СЕЙЧАС" else "ДАЛЕЕ"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
                        setTextColor(if (ThemePrefs.isDarkColor(activeAccent)) Color.WHITE else Color.parseColor("#111113"))
                        typeface = tfBold
                        letterSpacing = 0.05f
                        setPadding(dp(6f), dp(1.5f), dp(6f), dp(1.5f))
                        background = makeCardDrawable(5f, activeAccent, activeAccent, 0f)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply {
                            marginStart = dp(7f)
                        }
                    })
                }
                midCol.addView(pairTop)

                midCol.addView(TextView(this).apply {
                    text = if (isEmpty) "Нет пары" else item.subject
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setTextColor(if (isEmpty) colors.textMuted else colors.textPrimary)
                    typeface = if (isHighlight) tfBold else tfReg
                    setPadding(0, dp(2f), 0, 0)
                })

                if (!isEmpty && item.note.isNotBlank()) {
                    midCol.addView(TextView(this).apply {
                        text = item.note.uppercase()
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                        setTextColor(colors.warning)
                        typeface = tfBold
                        letterSpacing = 0.04f
                        setPadding(dp(6f), dp(2f), dp(6f), dp(2f))
                        background = makeCardDrawable(
                            5f,
                            ThemePrefs.withAlpha(colors.warning, if (colors.isLight) 28 else 36),
                            ThemePrefs.withAlpha(colors.warning, 85),
                            0.7f
                        )
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply {
                            topMargin = dp(5f)
                        }
                    })
                }

                row.addView(timeCol)
                row.addView(strip)
                row.addView(midCol)

                if (!isEmpty && item.room.isNotBlank()) {
                    row.addView(TextView(this).apply {
                        text = item.room
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                        setTextColor(if (isHighlight) colors.textPrimary else colors.textSecondary)
                        typeface = tfBold
                        fontFeatureSettings = "tnum"
                        gravity = Gravity.CENTER
                        minWidth = dp(34f)
                        setPadding(dp(8f), dp(5f), dp(8f), dp(5f))
                        background = makeCardDrawable(8f, colors.cardAlt, colors.border, 0.8f)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply {
                            marginStart = dp(8f)
                        }
                    })
                }

                listCard.addView(row)
                if (idx < dayItems.lastIndex) {
                    listCard.addView(View(this).apply {
                        setBackgroundColor(colors.border)
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(0.8f)).apply {
                            marginStart = dp(14f)
                            marginEnd = dp(14f)
                        }
                    })
                }
            }
        }
        col.addView(listCard)

        // === РАСПИСАНИЕ ЗВОНКОВ ===
        col.addView(TextView(this).apply {
            text = "ЗВОНКИ"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(colors.textMuted)
            typeface = tfBold
            letterSpacing = 0.08f
            setPadding(dp(2f), dp(18f), 0, dp(8f))
        })

        val bellsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            background = makeCardDrawable(18f, colors.card, colors.border, 1f)
        }

        val bells = listOf(
            "1 пара" to "09:00–09:40  /  09:45–10:25",
            "2 пара" to "10:35–11:15  /  11:20–12:00",
            "Обед" to "12:00–12:30",
            "3 пара" to "12:30–13:10  /  13:15–13:55",
            "4 пара" to "14:05–14:45  /  14:50–15:30",
            "5 пара" to "15:40–17:00"
        )
        bells.forEachIndexed { idx, (label, time) ->
            val isLunch = label == "Обед"
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(7f), 0, dp(7f))
            }
            row.addView(TextView(this).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(if (isLunch) colors.success else colors.textPrimary)
                typeface = tfBold
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(this).apply {
                text = time
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(if (isLunch) colors.success else colors.textSecondary)
                typeface = tfReg
                fontFeatureSettings = "tnum"
            })
            bellsCard.addView(row)
            if (idx < bells.lastIndex) {
                bellsCard.addView(View(this).apply {
                    setBackgroundColor(colors.border)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(0.8f))
                })
            }
        }
        col.addView(bellsCard)

        scroll.addView(col)
        mainContainer.addView(scroll)
    }

    private fun buildPhotoOverlay(): FrameLayout {
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#F208080A"))
            isClickable = true
            isFocusable = true
        }

        zoomPhotoView = ZoomablePhotoView(this)
        overlay.addView(
            zoomPhotoView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
            setBackgroundColor(Color.argb(190, 10, 10, 14))
        }
        ViewCompat.setOnApplyWindowInsetsListener(topBar) { v, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
            v.setPadding(dp(16f), top + dp(10f), dp(16f), dp(12f))
            insets
        }

        val title = TextView(this).apply {
            text = "Фото расписания"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val replaceBtn = TextView(this).apply {
            text = "Заменить"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.parseColor("#E4E4E7"))
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(dp(12f), dp(7f), dp(12f), dp(7f))
            background = makeCardDrawable(10f, Color.argb(45, 255, 255, 255), Color.argb(65, 255, 255, 255), 0.8f)
            setOnClickListener { pickSchedulePhotoLauncher.launch("image/*") }
        }

        val closeBtn = TextView(this).apply {
            text = "Закрыть"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(dp(12f), dp(7f), dp(12f), dp(7f))
            background = makeCardDrawable(10f, Color.argb(70, 255, 255, 255), Color.argb(90, 255, 255, 255), 0.8f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(8f)
            }
            setOnClickListener { closePhotoOverlay() }
        }

        topBar.addView(title)
        topBar.addView(replaceBtn)
        topBar.addView(closeBtn)

        overlay.addView(
            topBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )
        return overlay
    }

    private fun openPhotoOverlay() {
        val bmp = ThemePrefs.loadImageBitmap(this, ThemePrefs.FILE_SCHEDULE_PHOTO, maxDim = 2400)
        if (bmp == null) {
            Toast.makeText(this, "Сначала выберите фото", Toast.LENGTH_SHORT).show()
            return
        }
        zoomPhotoView.setBitmap(bmp)
        photoOverlay.visibility = View.VISIBLE
    }

    private fun closePhotoOverlay() {
        photoOverlay.visibility = View.GONE
        zoomPhotoView.clearBitmap()
    }

    private fun syncNow() {
        isSyncing = true
        rebuildScreen()
        val cfg = ThemePrefs.load(this)

        thread {
            try {
                val conn = (URL("${cfg.jsonUrl}?t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection).apply {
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

            ScheduleWidgetProvider.renderAllForContext(this)
            ScheduleWidgetProvider.scheduleNextMinuteTick(this)

            runOnUiThread {
                isSyncing = false
                rebuildScreen()
            }
        }
    }

    private enum class IconKind { GEAR, REFRESH, PHOTO }

    private fun makeIconBtn(
        kind: IconKind,
        colors: ThemeColors,
        highlightDot: Boolean,
        onClick: () -> Unit
    ): FrameLayout {
        val box = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f))
            background = makeCardDrawable(12f, colors.card, colors.border, 1f)
            setOnClickListener { onClick() }
        }
        val icon = VectorIconView(this, kind, colors.textPrimary).apply {
            layoutParams = FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.CENTER)
        }
        box.addView(icon)

        if (highlightDot) {
            val dot = View(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(7f), dp(7f), Gravity.TOP or Gravity.END).apply {
                    topMargin = dp(6f)
                    marginEnd = dp(6f)
                }
                background = makeCircle(colors.accent)
            }
            box.addView(dot)
        }
        return box
    }

    private fun dp(v: Float): Int {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
    }

    private fun dpF(v: Float): Float {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
    }

    private fun makeCardDrawable(radiusDp: Float, fillColor: Int, strokeColor: Int, strokeDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpF(radiusDp)
            setColor(fillColor)
            if (strokeDp > 0f) setStroke(dp(strokeDp).coerceAtLeast(1), strokeColor)
        }
    }

    private fun makeCircle(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
    }

    // === ЧИСТЫЕ ВЕКТОРНЫЕ ИКОНКИ БЕЗ ЭМОДЗИ ===
    private class VectorIconView(
        context: Context,
        private val kind: IconKind,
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
            strokePaint.strokeWidth = s * 0.095f

            when (kind) {
                IconKind.GEAR -> {
                    canvas.drawCircle(cx, cy, s * 0.16f, strokePaint)
                    canvas.drawCircle(cx, cy, s * 0.31f, strokePaint)
                    for (i in 0 until 8) {
                        val rad = Math.toRadians(i * 45.0)
                        val x1 = cx + s * 0.31f * cos(rad).toFloat()
                        val y1 = cy + s * 0.31f * sin(rad).toFloat()
                        val x2 = cx + s * 0.43f * cos(rad).toFloat()
                        val y2 = cy + s * 0.43f * sin(rad).toFloat()
                        canvas.drawLine(x1, y1, x2, y2, strokePaint)
                    }
                }
                IconKind.REFRESH -> {
                    val r = s * 0.34f
                    val rect = RectF(cx - r, cy - r, cx + r, cy + r)
                    canvas.drawArc(rect, -45f, 290f, false, strokePaint)
                    val ax = cx + r * cos(Math.toRadians(-45.0)).toFloat()
                    val ay = cy + r * sin(Math.toRadians(-45.0)).toFloat()
                    canvas.drawLine(ax, ay, ax - s * 0.16f, ay + s * 0.02f, strokePaint)
                    canvas.drawLine(ax, ay, ax - s * 0.02f, ay - s * 0.16f, strokePaint)
                }
                IconKind.PHOTO -> {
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
            }
        }
    }

    // === ЛИНЕЙНАЯ ПОЛОСА ПРОГРЕССА ===
    private class LinearProgressBarView(context: Context) : View(context) {
        private var ratio = 0f
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        fun setProgress(r: Float, fgColor: Int, bgColor: Int) {
            ratio = r.coerceIn(0f, 1f)
            fgPaint.color = fgColor
            bgPaint.color = bgColor
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat().coerceAtLeast(1f)
            val h = height.toFloat().coerceAtLeast(1f)
            val rad = h / 2f
            canvas.drawRoundRect(RectF(0f, 0f, w, h), rad, rad, bgPaint)
            if (ratio > 0f) {
                val fw = (w * ratio).coerceAtLeast(h)
                canvas.drawRoundRect(RectF(0f, 0f, fw, h), rad, rad, fgPaint)
            }
        }
    }

    // === ПРОСМОТРЩИК ФОТО С ЗУМОМ И ПЕРЕМЕЩЕНИЕМ ===
    private class ZoomablePhotoView(context: Context) : View(context) {
        private var bitmap: Bitmap? = null
        private var scale = 1f
        private var offsetX = 0f
        private var offsetY = 0f
        private var lastX = 0f
        private var lastY = 0f
        private var isDragging = false

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val prev = scale
                scale = (scale * detector.scaleFactor).coerceIn(1f, 5f)
                if (scale == 1f) {
                    offsetX = 0f
                    offsetY = 0f
                } else {
                    val ratio = scale / prev
                    offsetX = (offsetX - (detector.focusX - width / 2f)) * ratio + (detector.focusX - width / 2f)
                    offsetY = (offsetY - (detector.focusY - height / 2f)) * ratio + (detector.focusY - height / 2f)
                    clampOffsets()
                }
                invalidate()
                return true
            }
        })

        private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (scale > 1.2f) {
                    scale = 1f
                    offsetX = 0f
                    offsetY = 0f
                } else {
                    scale = 2.6f
                    offsetX = (width / 2f - e.x) * 1.3f
                    offsetY = (height / 2f - e.y) * 1.3f
                    clampOffsets()
                }
                invalidate()
                return true
            }
        })

        fun setBitmap(bmp: Bitmap) {
            bitmap?.recycle()
            bitmap = bmp
            scale = 1f
            offsetX = 0f
            offsetY = 0f
            invalidate()
        }

        fun clearBitmap() {
            bitmap?.recycle()
            bitmap = null
            invalidate()
        }

        private fun clampOffsets() {
            val maxX = width * (scale - 1f) * 0.6f
            val maxY = height * (scale - 1f) * 0.6f
            offsetX = offsetX.coerceIn(-maxX, maxX)
            offsetY = offsetY.coerceIn(-maxY, maxY)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            scaleDetector.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = event.x
                    lastY = event.y
                    isDragging = true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isDragging && !scaleDetector.isInProgress && scale > 1f) {
                        offsetX += event.x - lastX
                        offsetY += event.y - lastY
                        clampOffsets()
                        invalidate()
                    }
                    lastX = event.x
                    lastY = event.y
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> isDragging = false
            }
            return true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val bmp = bitmap ?: return
            if (width <= 0 || height <= 0) return

            val baseScale = minOf(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
            val drawW = bmp.width * baseScale * scale
            val drawH = bmp.height * baseScale * scale
            val left = (width - drawW) / 2f + offsetX
            val top = (height - drawH) / 2f + offsetY
            canvas.drawBitmap(bmp, null, RectF(left, top, left + drawW, top + drawH), paint)
        }
    }
}
