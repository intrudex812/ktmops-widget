package com.intrudex.ktmops

import android.app.AlertDialog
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
import android.view.animation.DecelerateInterpolator
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.util.Calendar
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var rootFrame: FrameLayout
    private lateinit var bgView: DynamicBackgroundView
    private lateinit var contentHost: FrameLayout
    private lateinit var particleView: ParticleOverlayView
    private lateinit var garlandView: GarlandOverlayView
    private lateinit var photoOverlay: FrameLayout
    private lateinit var zoomPhotoView: ZoomablePhotoView

    private var dayTabsView: AnimatedDayTabsView? = null
    private var daySectionContainer: LinearLayout? = null

    private var mergedSchedule: ScheduleData = ScheduleData()
    private var lastUiState: WidgetUiState? = null
    private var selectedDayKey: String? = null
    private var isSyncing = false

    private var statusTopInset = 0
    private var navBottomInset = 0

    private val handler = Handler(Looper.getMainLooper())
    private val minuteUpdater = object : Runnable {
        override fun run() {
            rebuildScreen(animateEntrance = false)
            handler.postDelayed(this, 15_000L)
        }
    }

    private val pickAndOcrPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val ok = ThemePrefs.saveImageFromUri(this, uri, ThemePrefs.FILE_SCHEDULE_PHOTO, maxDim = 2200)
            if (ok) {
                runPhotoOcrFlow()
            } else {
                Toast.makeText(this, "Не удалось прочитать фото", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        // Запасной отступ статус-бара до прихода WindowInsets
        val resId = resources.getIdentifier("status_bar_height", "dimen", "android")
        if (resId > 0) statusTopInset = resources.getDimensionPixelSize(resId)

        rootFrame = FrameLayout(this)

        bgView = DynamicBackgroundView(this)
        rootFrame.addView(bgView, matchParentParams())

        contentHost = FrameLayout(this)
        rootFrame.addView(contentHost, matchParentParams())

        particleView = ParticleOverlayView(this)
        rootFrame.addView(particleView, matchParentParams())

        garlandView = GarlandOverlayView(this)
        rootFrame.addView(garlandView, matchParentParams())

        photoOverlay = buildPhotoOverlay()
        photoOverlay.visibility = View.GONE
        rootFrame.addView(photoOverlay, matchParentParams())

        setContentView(rootFrame)

        ViewCompat.setOnApplyWindowInsetsListener(rootFrame) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val changed = (bars.top != statusTopInset || bars.bottom != navBottomInset)
            statusTopInset = maxOf(bars.top, statusTopInset)
            navBottomInset = bars.bottom
            garlandView.setTopInset(statusTopInset)
            if (changed) {
                rebuildScreen(animateEntrance = false)
            }
            insets
        }
        ViewCompat.requestApplyInsets(rootFrame)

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

        rebuildScreen(animateEntrance = true)
        syncNow()
    }

    override fun onResume() {
        super.onResume()
        val cfg = ThemePrefs.load(this)
        bgView.applyConfig(cfg)
        bgView.setActive(true)
        particleView.applyConfig(cfg)
        particleView.setActive(true)
        garlandView.applyConfig(cfg)
        garlandView.setActive(true)
        rebuildScreen(animateEntrance = true)
        handler.postDelayed(minuteUpdater, 15_000L)
    }

    override fun onPause() {
        super.onPause()
        bgView.setActive(false)
        particleView.setActive(false)
        garlandView.setActive(false)
        handler.removeCallbacks(minuteUpdater)
    }

    private fun matchParentParams() = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT
    )

    private fun rebuildScreen(animateEntrance: Boolean) {
        val config = ThemePrefs.load(this)
        val colors = ThemePrefs.colorsFor(config)
        val tfReg = ThemePrefs.resolveTypeface(this, config.font, bold = false)
        val tfBold = ThemePrefs.resolveTypeface(this, config.font, bold = true)
        val fs = config.appFontScale

        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = colors.isLight
            isAppearanceLightNavigationBars = colors.isLight
        }

        bgView.applyConfig(config)
        particleView.applyConfig(config)
        garlandView.setTopInset(statusTopInset)
        garlandView.applyConfig(config)

        mergedSchedule = ScheduleWidgetProvider.currentMergedSchedule(this)
        val ui = ScheduleWidgetProvider.currentUiState(this)
        lastUiState = ui

        if (selectedDayKey == null) {
            selectedDayKey = if (ui.displayDayKey == "sun") "mon" else ui.displayDayKey
        }

        val activeAccent = if (ui.mode == "break" || ui.mode == "before") colors.success else colors.accent
        val hasPhoto = ThemePrefs.hasFile(this, ThemePrefs.FILE_SCHEDULE_PHOTO)

        contentHost.removeAllViews()

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }

        val garlandExtra = if (config.garlandEnabled) dp(24f) else dp(8f)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                dp(18f),
                statusTopInset + garlandExtra,
                dp(18f),
                navBottomInset + dp(34f)
            )
        }

        var animIndex = 0

        // === ВЕРХНЯЯ ПАНЕЛЬ ===
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        titleCol.addView(TextView(this).apply {
            text = config.groupTitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f * fs)
            setTextColor(colors.textPrimary)
            typeface = tfBold
            letterSpacing = -0.025f
        })

        titleCol.addView(TextView(this).apply {
            text = when {
                isSyncing -> "Обновление расписания..."
                ui.hasLocalOverrides && ui.period.isNotBlank() -> "${ui.period} · с правками"
                ui.hasLocalOverrides -> "Активны правки с фото"
                ui.period.isNotBlank() -> ui.period
                ui.isOnline -> "Синхронизировано"
                else -> "Офлайн-кэш"
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f * fs)
            setTextColor(colors.textSecondary)
            typeface = tfReg
            setPadding(0, dp(2f), 0, 0)
        })

        val photoBtn = makeIconBtn(AppIconKind.PHOTO, config, colors, highlightDot = hasPhoto || ui.hasLocalOverrides) {
            showPhotoMenuDialog()
        }
        val refreshBtn = makeIconBtn(AppIconKind.REFRESH, config, colors, highlightDot = false) {
            if (!isSyncing) syncNow()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8f)
        }
        val gearBtn = makeIconBtn(AppIconKind.GEAR, config, colors, highlightDot = false) {
            startActivity(Intent(this, SettingsActivity::class.java))
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8f)
        }

        headerRow.addView(titleCol)
        headerRow.addView(photoBtn)
        headerRow.addView(refreshBtn)
        headerRow.addView(gearBtn)
        col.addView(headerRow)
        if (animateEntrance) UiMotion.enterStagger(headerRow, animIndex++, config)

        // === БАННЕР ФОТО / ПРАВОК ===
        if (hasPhoto || ui.hasLocalOverrides) {
            val bannerCard = SnowCardLayout(this).apply {
                configureCard(
                    fillColor = colors.card,
                    alphaPercent = config.cardAlpha,
                    borderColor = colors.border,
                    borderWidthDp = config.borderWidthDp,
                    cornerRadiusDp = (config.cardRadiusDp * 0.78f).toInt().coerceIn(8, 22),
                    snowOnTop = false
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(12f)
                }
                setOnClickListener { showPhotoMenuDialog() }
            }
            UiMotion.attachPressBounce(bannerCard, config)

            val bannerRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
            }

            bannerRow.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(7f), dp(7f)).apply { marginEnd = dp(10f) }
                background = makeCircle(colors.accent)
            })

            bannerRow.addView(TextView(this).apply {
                text = if (ui.hasLocalOverrides) "Применены изменения с фото" else "Фото расписания загружено"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f * fs)
                setTextColor(colors.textPrimary)
                typeface = tfBold
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })

            bannerRow.addView(TextView(this).apply {
                text = "Управление →"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f * fs)
                setTextColor(colors.accent)
                typeface = tfBold
            })

            bannerCard.addView(bannerRow)
            col.addView(bannerCard)
            if (animateEntrance) UiMotion.enterStagger(bannerCard, animIndex++, config)
        }

        // === ГЛАВНАЯ КАРТОЧКА ТЕКУЩЕЙ / БЛИЖАЙШЕЙ ПАРЫ ===
        val heroCard = SnowCardLayout(this).apply {
            configureCard(
                fillColor = colors.card,
                alphaPercent = config.cardAlpha,
                borderColor = colors.border,
                borderWidthDp = config.borderWidthDp,
                cornerRadiusDp = config.cardRadiusDp,
                snowOnTop = config.snowCapsApp,
                seed = 1
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(14f)
            }
        }

        val heroInner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val topPad = if (config.snowCapsApp) dp(20f) else dp(16f)
            setPadding(dp(18f), topPad, dp(18f), dp(16f))
        }

        val heroTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        heroTop.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(7f), dp(7f)).apply { marginEnd = dp(8f) }
            background = makeCircle(activeAccent)
        })

        heroTop.addView(TextView(this).apply {
            text = ui.heroHeaderLabel
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f * fs)
            setTextColor(colors.textSecondary)
            typeface = tfBold
            letterSpacing = 0.08f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        val now = Calendar.getInstance()
        heroTop.addView(TextView(this).apply {
            text = String.format(Locale.US, "%02d:%02d", now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * fs)
            setTextColor(colors.textSecondary)
            typeface = tfBold
            fontFeatureSettings = "tnum"
        })
        heroInner.addView(heroTop)

        heroInner.addView(TextView(this).apply {
            text = ui.mainTitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f * fs)
            setTextColor(colors.textPrimary)
            typeface = tfBold
            letterSpacing = -0.025f
            setPadding(0, dp(10f), 0, 0)
        })

        val metaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6f), 0, 0)
        }
        metaRow.addView(TextView(this).apply {
            val windowStr = if (ui.timeWindowText.isNotBlank()) " · ${ui.timeWindowText}" else ""
            text = "${ui.badgeText}$windowStr"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * fs)
            setTextColor(activeAccent)
            typeface = tfBold
            fontFeatureSettings = "tnum"
        })

        if (ui.roomText.isNotBlank()) {
            metaRow.addView(TextView(this).apply {
                text = if (ui.roomText.all { it.isDigit() }) "каб. ${ui.roomText}" else ui.roomText
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f * fs)
                setTextColor(colors.textPrimary)
                typeface = tfBold
                fontFeatureSettings = "tnum"
                setPadding(dp(8f), dp(2.5f), dp(8f), dp(2.5f))
                background = makeBoxDrawable(7f, colors.cardAlt, colors.border, 0.8f)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(10f) }
            })
        }
        heroInner.addView(metaRow)

        if (ui.teacherText.isNotBlank()) {
            heroInner.addView(TextView(this).apply {
                text = "Преподаватель: ${ui.teacherText}"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f * fs)
                setTextColor(colors.textSecondary)
                typeface = tfReg
                setPadding(0, dp(5f), 0, 0)
            })
        }

        if (ui.noteText.isNotBlank()) {
            heroInner.addView(TextView(this).apply {
                text = ui.noteText.uppercase()
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f * fs)
                setTextColor(colors.warning)
                typeface = tfBold
                letterSpacing = 0.05f
                setPadding(dp(8f), dp(3f), dp(8f), dp(3f))
                background = makeBoxDrawable(
                    6f,
                    ThemePrefs.withAlpha(colors.warning, if (colors.isLight) 30 else 38),
                    ThemePrefs.withAlpha(colors.warning, 95),
                    0.8f
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8f) }
            })
        }

        heroInner.addView(View(this).apply {
            setBackgroundColor(colors.border)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1f)).apply {
                topMargin = dp(14f)
                bottomMargin = dp(12f)
            }
        })

        val progressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        progressRow.addView(TextView(this).apply {
            text = if (ui.ringUnit.isNotBlank()) "${ui.ringText} ${ui.ringUnit.lowercase()}" else ui.ringText
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f * fs)
            setTextColor(colors.textPrimary)
            typeface = tfBold
            fontFeatureSettings = "tnum"
        })
        progressRow.addView(TextView(this).apply {
            text = "${ui.nextLabel} ${ui.nextSubj}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f * fs)
            setTextColor(colors.textSecondary)
            typeface = tfReg
            gravity = Gravity.END
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12f)
            }
        })
        heroInner.addView(progressRow)

        val smoothBar = SmoothProgressBar(this).apply {
            setProgress(ui.ringRatio ?: 0f, activeAccent, colors.cardAlt, animate = config.animationsEnabled && animateEntrance)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(5.5f)).apply {
                topMargin = dp(10f)
            }
        }
        heroInner.addView(smoothBar)
        heroCard.addView(heroInner)
        col.addView(heroCard)
        if (animateEntrance) UiMotion.enterStagger(heroCard, animIndex++, config)

        // === ПЛАВНЫЙ ПЕРЕКЛЮЧАТЕЛЬ ДНЕЙ (ТЕКСТ СТРОГО ПО ЦЕНТРУ) ===
        val tabs = AnimatedDayTabsView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16f)
            }
            configure(
                newConfig = config,
                newColors = colors,
                selectedKey = selectedDayKey ?: "mon",
                todayKey = ScheduleEngine.todayKey(),
                animate = false
            )
            onDaySelected = { newKey ->
                selectedDayKey = newKey
                renderDaySection(animateSwitch = true)
            }
        }
        dayTabsView = tabs
        col.addView(tabs)
        if (animateEntrance) UiMotion.enterStagger(tabs, animIndex++, config)

        // === КОНТЕЙНЕР РАСПИСАНИЯ ВЫБРАННОГО ДНЯ ===
        val daySec = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        daySectionContainer = daySec
        col.addView(daySec)
        renderDaySection(animateSwitch = animateEntrance)

        // === ПОЛНОЕ РАСПИСАНИЕ ЗВОНКОВ СО ВСЕМИ ПЕРЕМЕНАМИ ===
        if (config.showBellsCard) {
            val bellsTitle = TextView(this).apply {
                text = "ЗВОНКИ И ПЕРЕМЕНЫ"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f * fs)
                setTextColor(colors.textMuted)
                typeface = tfBold
                letterSpacing = 0.08f
                setPadding(dp(2f), dp(18f), 0, dp(8f))
            }
            col.addView(bellsTitle)

            val bellsCard = SnowCardLayout(this).apply {
                configureCard(
                    fillColor = colors.card,
                    alphaPercent = config.cardAlpha,
                    borderColor = colors.border,
                    borderWidthDp = config.borderWidthDp,
                    cornerRadiusDp = config.cardRadiusDp,
                    snowOnTop = config.snowCapsApp,
                    seed = 3
                )
            }

            val bellsInner = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                val topPad = if (config.snowCapsApp) dp(16f) else dp(8f)
                setPadding(dp(14f), topPad, dp(14f), dp(10f))
            }

            val rows = ScheduleEngine.fullBellDisplayRows
            rows.forEachIndexed { idx, bRow ->
                val line = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(6f), dp(if (bRow.isBreak) 6f else 8f), dp(6f), dp(if (bRow.isBreak) 6f else 8f))
                    if (bRow.isLunch) {
                        background = makeBoxDrawable(
                            8f,
                            ThemePrefs.withAlpha(colors.success, if (colors.isLight) 24 else 30),
                            ThemePrefs.withAlpha(colors.success, 75),
                            0.7f
                        )
                    } else if (bRow.isBreak) {
                        setBackgroundColor(ThemePrefs.withAlpha(colors.cardAlt, 115))
                    }
                }

                val leftCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }

                leftCol.addView(TextView(this).apply {
                    text = bRow.title
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, (if (bRow.isBreak) 11.5f else 12.8f) * fs)
                    setTextColor(
                        when {
                            bRow.isLunch -> colors.success
                            bRow.isBreak -> colors.textSecondary
                            else -> colors.textPrimary
                        }
                    )
                    typeface = if (bRow.isBreak && !bRow.isLunch) tfReg else tfBold
                })

                if (!bRow.isBreak && bRow.subNote.isNotBlank()) {
                    leftCol.addView(TextView(this).apply {
                        text = bRow.subNote
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f * fs)
                        setTextColor(colors.textMuted)
                        typeface = tfReg
                    })
                }

                val rightCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.END
                }

                rightCol.addView(TextView(this).apply {
                    text = bRow.time
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, (if (bRow.isBreak) 11.5f else 12f) * fs)
                    setTextColor(
                        when {
                            bRow.isLunch -> colors.success
                            bRow.isBreak -> colors.textMuted
                            else -> colors.textSecondary
                        }
                    )
                    typeface = if (bRow.isLunch) tfBold else tfReg
                    fontFeatureSettings = "tnum"
                })

                if (bRow.isBreak && bRow.subNote.isNotBlank()) {
                    rightCol.addView(TextView(this).apply {
                        text = bRow.subNote
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.8f * fs)
                        setTextColor(if (bRow.isLunch) colors.success else colors.textMuted)
                        typeface = tfBold
                    })
                }

                line.addView(leftCol)
                line.addView(rightCol)
                bellsInner.addView(line)

                if (idx < rows.lastIndex) {
                    bellsInner.addView(View(this).apply {
                        setBackgroundColor(colors.border)
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(0.7f))
                    })
                }
            }

            bellsCard.addView(bellsInner)
            col.addView(bellsCard)
            if (animateEntrance) UiMotion.enterStagger(bellsCard, animIndex++, config)
        }

        scroll.addView(col)
        contentHost.addView(scroll)
    }

    private fun renderDaySection(animateSwitch: Boolean) {
        val container = daySectionContainer ?: return
        val config = ThemePrefs.load(this)
        val colors = ThemePrefs.colorsFor(config)
        val tfReg = ThemePrefs.resolveTypeface(this, config.font, bold = false)
        val tfBold = ThemePrefs.resolveTypeface(this, config.font, bold = true)
        val fs = config.appFontScale

        val ui = lastUiState ?: ScheduleWidgetProvider.currentUiState(this)
        val activeAccent = if (ui.mode == "break" || ui.mode == "before") colors.success else colors.accent
        val todayKey = ScheduleEngine.todayKey()
        val dayKey = selectedDayKey ?: "mon"
        val dayItems = ScheduleEngine.dayItemsForKey(mergedSchedule.days, dayKey)
        val isDisplayDay = ui.displayDayKey == dayKey
        val highlightPair = if (isDisplayDay) ui.highlightedPair else null
        val dayTitle = ScheduleEngine.fullDayNames[dayKey] ?: ""
        val activeCount = dayItems.count { it.hasSubject() }
        val dayHasOverrides = ScheduleOverrides.hasOverridesForDay(this, dayKey)

        container.removeAllViews()

        val sectionHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), dp(16f), dp(2f), dp(8f))
        }

        sectionHeader.addView(TextView(this).apply {
            val todaySuffix = if (dayKey == todayKey) " · СЕГОДНЯ" else ""
            val ovSuffix = if (dayHasOverrides) " · ПРАВКИ" else ""
            text = "$dayTitle$todaySuffix$ovSuffix"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f * fs)
            setTextColor(colors.textMuted)
            typeface = tfBold
            letterSpacing = 0.08f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        sectionHeader.addView(TextView(this).apply {
            text = when (activeCount) {
                0 -> "выходной"
                1 -> "1 пара"
                2, 3, 4 -> "$activeCount пары"
                else -> "$activeCount пар"
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f * fs)
            setTextColor(colors.textMuted)
            typeface = tfReg
        })
        container.addView(sectionHeader)

        val listCard = SnowCardLayout(this).apply {
            configureCard(
                fillColor = colors.card,
                alphaPercent = config.cardAlpha,
                borderColor = colors.border,
                borderWidthDp = config.borderWidthDp,
                cornerRadiusDp = config.cardRadiusDp,
                snowOnTop = config.snowCapsApp,
                seed = 2
            )
        }

        val listInner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            if (config.snowCapsApp) setPadding(0, dp(6f), 0, 0)
        }

        if (activeCount == 0) {
            val emptyBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(18f), dp(26f), dp(18f), dp(26f))
            }
            emptyBox.addView(TextView(this).apply {
                text = "В этот день пар нет"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * fs)
                setTextColor(colors.textSecondary)
                typeface = tfReg
            })
            emptyBox.addView(TextView(this).apply {
                text = "Нажми, чтобы добавить пару вручную"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f * fs)
                setTextColor(colors.accent)
                typeface = tfBold
                setPadding(0, dp(8f), 0, 0)
                setOnClickListener { showLessonDetailDialog(dayKey, LessonItem(1, "—", "", "")) }
            })
            listInner.addView(emptyBox)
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
                        isEmpty -> 0.42f
                        isPast -> 0.52f
                        else -> 1f
                    }
                    if (isHighlight) {
                        setBackgroundColor(ThemePrefs.withAlpha(activeAccent, if (colors.isLight) 22 else 30))
                    }
                    setOnClickListener {
                        showLessonDetailDialog(dayKey, item)
                    }
                }
                UiMotion.attachPressBounce(row, config)

                // Время
                val timeCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.END
                    layoutParams = LinearLayout.LayoutParams(dp(44f), LinearLayout.LayoutParams.WRAP_CONTENT)
                }
                timeCol.addView(TextView(this).apply {
                    text = ScheduleEngine.pairStartStr(item.num)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f * fs)
                    setTextColor(if (isHighlight) colors.textPrimary else colors.textSecondary)
                    typeface = tfBold
                    fontFeatureSettings = "tnum"
                })
                timeCol.addView(TextView(this).apply {
                    text = ScheduleEngine.pairEndStr(item.num)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f * fs)
                    setTextColor(colors.textMuted)
                    typeface = tfReg
                    fontFeatureSettings = "tnum"
                })

                // Полоска статуса
                val strip = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        dp(if (isHighlight) 3.2f else 1.5f),
                        dp(34f)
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

                // Центр: номер пары + предмет + преподаватель + пометка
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
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f * fs)
                    setTextColor(if (isHighlight) activeAccent else colors.textMuted)
                    typeface = tfBold
                    letterSpacing = 0.06f
                })
                if (isHighlight) {
                    pairTop.addView(TextView(this).apply {
                        text = if (isCurrent) "СЕЙЧАС" else "ДАЛЕЕ"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.8f * fs)
                        setTextColor(if (ThemePrefs.isDarkColor(activeAccent)) Color.WHITE else Color.parseColor("#111113"))
                        typeface = tfBold
                        letterSpacing = 0.05f
                        setPadding(dp(6f), dp(1.5f), dp(6f), dp(1.5f))
                        background = makeBoxDrawable(5f, activeAccent, activeAccent, 0f)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { marginStart = dp(7f) }
                    })
                }
                if (item.isOverridden) {
                    pairTop.addView(TextView(this).apply {
                        text = "ИЗМЕНЕНО"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.2f * fs)
                        setTextColor(colors.accent)
                        typeface = tfBold
                        setPadding(dp(5f), dp(1f), dp(5f), dp(1f))
                        background = makeBoxDrawable(4f, ThemePrefs.withAlpha(colors.accent, 30), ThemePrefs.withAlpha(colors.accent, 90), 0.7f)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { marginStart = dp(6f) }
                    })
                }
                midCol.addView(pairTop)

                midCol.addView(TextView(this).apply {
                    text = if (isEmpty) "Нет пары" else item.subject
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f * fs)
                    setTextColor(if (isEmpty) colors.textMuted else colors.textPrimary)
                    typeface = if (isHighlight) tfBold else tfReg
                    setPadding(0, dp(2f), 0, 0)
                })

                if (!isEmpty && config.showTeacherHint && item.teacher.isNotBlank()) {
                    midCol.addView(TextView(this).apply {
                        text = item.teacher
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f * fs)
                        setTextColor(colors.textSecondary)
                        typeface = tfReg
                        setPadding(0, dp(2f), 0, 0)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                }

                if (!isEmpty && item.note.isNotBlank()) {
                    midCol.addView(TextView(this).apply {
                        text = item.note.uppercase()
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f * fs)
                        setTextColor(colors.warning)
                        typeface = tfBold
                        letterSpacing = 0.04f
                        setPadding(dp(6f), dp(2f), dp(6f), dp(2f))
                        background = makeBoxDrawable(
                            5f,
                            ThemePrefs.withAlpha(colors.warning, if (colors.isLight) 28 else 38),
                            ThemePrefs.withAlpha(colors.warning, 90),
                            0.7f
                        )
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(5f) }
                    })
                }

                row.addView(timeCol)
                row.addView(strip)
                row.addView(midCol)

                if (!isEmpty && item.room.isNotBlank()) {
                    row.addView(TextView(this).apply {
                        text = item.room
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f * fs)
                        setTextColor(if (isHighlight) colors.textPrimary else colors.textSecondary)
                        typeface = tfBold
                        fontFeatureSettings = "tnum"
                        gravity = Gravity.CENTER
                        minWidth = dp(34f)
                        setPadding(dp(8f), dp(5f), dp(8f), dp(5f))
                        background = makeBoxDrawable(8f, colors.cardAlt, colors.border, 0.8f)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { marginStart = dp(8f) }
                    })
                }

                listInner.addView(row)
                if (idx < dayItems.lastIndex) {
                    listInner.addView(View(this).apply {
                        setBackgroundColor(colors.border)
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(0.8f)).apply {
                            marginStart = dp(14f)
                            marginEnd = dp(14f)
                        }
                    })
                }
            }
        }

        listCard.addView(listInner)
        container.addView(listCard)

        if (animateSwitch && config.animationsEnabled) {
            val speedMul = 100f / config.animationSpeed.coerceIn(40, 180)
            listCard.alpha = 0f
            listCard.translationY = dp(12f).toFloat()
            listCard.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration((240f * speedMul).toLong().coerceIn(110L, 420L))
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()
        }
    }

    // === КАРТОЧКА ПАРЫ: ФИО ПРЕПОДАВАТЕЛЯ, ДЕТАЛИ И БЫСТРАЯ ПРАВКА ===
    private fun showLessonDetailDialog(dayKey: String, item: LessonItem) {
        val config = ThemePrefs.load(this)
        val colors = ThemePrefs.colorsFor(config)
        val tfReg = ThemePrefs.resolveTypeface(this, config.font, bold = false)
        val tfBold = ThemePrefs.resolveTypeface(this, config.font, bold = true)

        val root = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(20f), dp(20f), dp(18f))
            background = makeBoxDrawable(20f, colors.card, colors.border, 1f)
        }

        val dayName = ScheduleEngine.fullDayNames[dayKey] ?: ""
        box.addView(TextView(this).apply {
            text = "$dayName · ПАРА ${item.num}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(colors.accent)
            typeface = tfBold
            letterSpacing = 0.08f
        })

        box.addView(TextView(this).apply {
            text = if (item.hasSubject()) item.subject else "Нет пары"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            setTextColor(colors.textPrimary)
            typeface = tfBold
            setPadding(0, dp(4f), 0, dp(12f))
        })

        // Блок преподавателя (ФИО)
        val teacherCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = makeBoxDrawable(12f, colors.cardAlt, colors.border, 0.8f)
        }
        teacherCard.addView(TextView(this).apply {
            text = "ПРЕПОДАВАТЕЛЬ (ФИО)"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            setTextColor(colors.textMuted)
            typeface = tfBold
            letterSpacing = 0.07f
        })
        teacherCard.addView(TextView(this).apply {
            text = if (item.teacher.isNotBlank()) item.teacher else "Не указан — можно вписать ниже (запомнится для этого предмета)"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (item.teacher.isNotBlank()) 15.5f else 12.5f)
            setTextColor(if (item.teacher.isNotBlank()) colors.textPrimary else colors.textSecondary)
            typeface = if (item.teacher.isNotBlank()) tfBold else tfReg
            setPadding(0, dp(3f), 0, 0)
        })
        box.addView(teacherCard)

        // Подробное время и кабинет
        box.addView(TextView(this).apply {
            val roomLine = if (item.room.isNotBlank()) "\nКабинет: ${item.room}" else ""
            val noteLine = if (item.note.isNotBlank()) "\nПометка: ${item.note}" else ""
            text = ScheduleEngine.pairDetailedTime(item.num) + roomLine + noteLine
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(colors.textSecondary)
            typeface = tfReg
            setPadding(dp(2f), dp(12f), dp(2f), dp(14f))
        })

        // Поля редактирования (сразу доступны)
        box.addView(TextView(this).apply {
            text = "РЕДАКТИРОВАТЬ ПАРУ / ФИО"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTextColor(colors.textMuted)
            typeface = tfBold
            letterSpacing = 0.08f
            setPadding(dp(2f), 0, 0, dp(8f))
        })

        val subjInput = makeStyledInput(if (item.hasSubject()) item.subject else "", "Предмет (или «—» если нет)", colors, tfReg)
        val teacherInput = makeStyledInput(item.teacher, "ФИО преподавателя (например, Иванов И.И.)", colors, tfReg)
        val roomInput = makeStyledInput(item.room, "Кабинет (например, 12 или с.з)", colors, tfReg)
        val noteInput = makeStyledInput(item.note, "Пометка (семестровая / зачёт / замена)", colors, tfReg)

        box.addView(subjInput)
        box.addView(teacherInput.apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(8f) })
        box.addView(roomInput.apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(8f) })
        box.addView(noteInput.apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(8f) })

        val dialog = AlertDialog.Builder(this).setView(root).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(16f), 0, 0)
        }

        val saveBtn = makeDialogBtn("Сохранить", true, colors, tfBold) {
            val newSubj = subjInput.text.toString().trim().ifEmpty { "—" }
            val newTeacher = teacherInput.text.toString().trim()
            val newRoom = roomInput.text.toString().trim()
            val newNote = noteInput.text.toString().trim()

            // Если изменили только ФИО преподавателя и предмет совпал — сохраняем в справочник преподавателей
            val onlyTeacherChanged = newSubj == item.subject &&
                newRoom == item.room &&
                newNote == item.note &&
                !item.isOverridden

            if (onlyTeacherChanged && item.hasSubject()) {
                ScheduleOverrides.saveTeacherForSubject(this, item.subject, newTeacher)
            } else {
                ScheduleOverrides.setLessonOverride(
                    this,
                    dayKey,
                    LessonItem(item.num, newSubj, newRoom, newNote, newTeacher, isOverridden = true)
                )
            }

            ScheduleWidgetProvider.renderAllForContext(this)
            dialog.dismiss()
            rebuildScreen(animateEntrance = false)
            Toast.makeText(this, "Сохранено в приложение и виджет", Toast.LENGTH_SHORT).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnRow.addView(saveBtn)

        if (item.isOverridden) {
            btnRow.addView(makeDialogBtn("Сброс", false, colors, tfBold) {
                ScheduleOverrides.clearLessonOverride(this, dayKey, item.num)
                ScheduleWidgetProvider.renderAllForContext(this)
                dialog.dismiss()
                rebuildScreen(animateEntrance = false)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(8f) }
            })
        }

        btnRow.addView(makeDialogBtn("Закрыть", false, colors, tfBold) {
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8f) }
        })

        box.addView(btnRow)
        root.addView(box)
        dialog.show()
    }

    // === МЕНЮ ФОТО РАСПИСАНИЯ И РАСПОЗНАВАНИЯ ===
    private fun showPhotoMenuDialog() {
        val config = ThemePrefs.load(this)
        val colors = ThemePrefs.colorsFor(config)
        val tfReg = ThemePrefs.resolveTypeface(this, config.font, bold = false)
        val tfBold = ThemePrefs.resolveTypeface(this, config.font, bold = true)
        val hasPhoto = ThemePrefs.hasFile(this, ThemePrefs.FILE_SCHEDULE_PHOTO)
        val hasOverrides = ScheduleOverrides.hasAnyOverrides(this)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(20f), dp(20f), dp(18f))
            background = makeBoxDrawable(20f, colors.card, colors.border, 1f)
        }

        box.addView(TextView(this).apply {
            text = "Фото расписания и замены"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(colors.textPrimary)
            typeface = tfBold
        })
        box.addView(TextView(this).apply {
            text = "Загрузи фото изменений — приложение распознает пары с картинки и сразу применит их и в приложении, и в виджете."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(colors.textSecondary)
            typeface = tfReg
            setPadding(0, dp(6f), 0, dp(14f))
        })

        val dialog = AlertDialog.Builder(this).setView(box).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        box.addView(makeDialogBtn("Загрузить фото и распознать уроки", true, colors, tfBold) {
            dialog.dismiss()
            pickAndOcrPhotoLauncher.launch("image/*")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        })

        if (hasPhoto) {
            box.addView(makeDialogBtn("Распознать сохранённое фото ещё раз", false, colors, tfBold) {
                dialog.dismiss()
                runPhotoOcrFlow()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8f)
                }
            })

            box.addView(makeDialogBtn("Открыть фото на весь экран", false, colors, tfBold) {
                dialog.dismiss()
                openPhotoOverlay()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8f)
                }
            })
        }

        if (hasOverrides) {
            box.addView(makeDialogBtn("Сбросить все локальные правки", false, colors, tfBold) {
                ScheduleOverrides.clearAllOverrides(this)
                ScheduleWidgetProvider.renderAllForContext(this)
                dialog.dismiss()
                rebuildScreen(animateEntrance = false)
                Toast.makeText(this, "Возвращено расписание с сайта", Toast.LENGTH_SHORT).show()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8f)
                }
            })
        }

        box.addView(makeDialogBtn("Закрыть", false, colors, tfBold) {
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8f)
            }
        })

        dialog.show()
    }

    private fun runPhotoOcrFlow() {
        val config = ThemePrefs.load(this)
        val colors = ThemePrefs.colorsFor(config)
        val tfBold = ThemePrefs.resolveTypeface(this, config.font, bold = true)
        val tfReg = ThemePrefs.resolveTypeface(this, config.font, bold = false)

        val progressBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20f), dp(20f), dp(20f), dp(20f))
            background = makeBoxDrawable(18f, colors.card, colors.border, 1f)
        }
        progressBox.addView(ProgressBar(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(30f), dp(30f)).apply { marginEnd = dp(14f) }
        })
        progressBox.addView(TextView(this).apply {
            text = "Распознаю расписание с фото..."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(colors.textPrimary)
            typeface = tfBold
        })

        val loadingDialog = AlertDialog.Builder(this).setView(progressBox).setCancelable(false).create()
        loadingDialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        loadingDialog.show()

        thread {
            val result = SchedulePhotoOcr.recognizeFromSavedPhoto(this)
            runOnUiThread {
                loadingDialog.dismiss()
                showOcrReviewDialog(result, colors, tfReg, tfBold)
            }
        }
    }

    private fun showOcrReviewDialog(
        result: OcrParseResult,
        colors: ThemeColors,
        tfReg: Typeface,
        tfBold: Typeface
    ) {
        var targetDayKey = result.detectedDayKey ?: selectedDayKey ?: "mon"
        val existingForDay = ScheduleEngine.dayItemsForKey(mergedSchedule.days, targetDayKey).associateBy { it.num }
        val recognizedByNum = result.lessons.associateBy { it.num }
        val maxPair = maxOf(4, recognizedByNum.keys.maxOrNull() ?: 4, existingForDay.keys.maxOrNull() ?: 4)

        val root = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(18f), dp(18f), dp(18f))
            background = makeBoxDrawable(20f, colors.card, colors.border, 1f)
        }

        box.addView(TextView(this).apply {
            text = if (result.lessons.isNotEmpty()) "Проверь распознанные пары" else "Ручная правка по фото"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(colors.textPrimary)
            typeface = tfBold
        })

        if (result.errorMessage.isNotBlank()) {
            box.addView(TextView(this).apply {
                text = result.errorMessage
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(colors.warning)
                typeface = tfReg
                setPadding(0, dp(4f), 0, dp(8f))
            })
        }

        // Выбор дня недели для применения правок
        box.addView(TextView(this).apply {
            text = "ДЕНЬ НЕДЕЛИ ДЛЯ ПРИМЕНЕНИЯ"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTextColor(colors.textMuted)
            typeface = tfBold
            letterSpacing = 0.07f
            setPadding(0, dp(8f), 0, dp(6f))
        })

        val dayPickRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val dayButtons = mutableListOf<Pair<String, TextView>>()
        fun refreshDayButtons() {
            val selText = if (ThemePrefs.isDarkColor(colors.accent)) Color.WHITE else Color.parseColor("#111113")
            for ((k, tv) in dayButtons) {
                val sel = k == targetDayKey
                tv.setTextColor(if (sel) selText else colors.textSecondary)
                tv.background = makeBoxDrawable(8f, if (sel) colors.accent else colors.cardAlt, if (sel) colors.accent else colors.border, 0.9f)
            }
        }
        ScheduleEngine.weekDays.forEachIndexed { idx, (k, label) ->
            val tv = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = tfBold
                setPadding(0, dp(8f), 0, dp(8f))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = dp(4f)
                }
                setOnClickListener {
                    targetDayKey = k
                    refreshDayButtons()
                }
            }
            dayButtons.add(k to tv)
            dayPickRow.addView(tv)
        }
        refreshDayButtons()
        box.addView(dayPickRow)

        // Поля пар (предмет + кабинет + преподаватель)
        data class PairFields(val num: Int, val subj: EditText, val room: EditText, val teacher: EditText, val note: String)
        val fieldList = mutableListOf<PairFields>()

        for (p in 1..maxPair) {
            val item = recognizedByNum[p] ?: existingForDay[p] ?: LessonItem(p, "—", "", "")
            box.addView(TextView(this).apply {
                text = "ПАРА $p (${ScheduleEngine.pairTimeRange(p)})"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setTextColor(colors.accent)
                typeface = tfBold
                setPadding(dp(2f), dp(11f), 0, dp(4f))
            })

            val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val subjEt = makeStyledInput(if (item.hasSubject()) item.subject else "", "Предмет или «—»", colors, tfReg).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val roomEt = makeStyledInput(item.room, "Каб.", colors, tfReg).apply {
                layoutParams = LinearLayout.LayoutParams(dp(68f), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(6f)
                }
            }
            row1.addView(subjEt)
            row1.addView(roomEt)
            box.addView(row1)

            val teacherEt = makeStyledInput(item.teacher, "ФИО преподавателя (необязательно)", colors, tfReg).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(5f)
                }
            }
            box.addView(teacherEt)
            fieldList.add(PairFields(p, subjEt, roomEt, teacherEt, item.note))
        }

        val dialog = AlertDialog.Builder(this).setView(root).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(16f), 0, 0)
        }
        actions.addView(makeDialogBtn("Применить в приложение и виджет", true, colors, tfBold) {
            val updated = fieldList.map { f ->
                LessonItem(
                    num = f.num,
                    subject = f.subj.text.toString().trim().ifEmpty { "—" },
                    room = f.room.text.toString().trim(),
                    note = f.note,
                    teacher = f.teacher.text.toString().trim(),
                    isOverridden = true
                )
            }
            ScheduleOverrides.setDayLessons(this, targetDayKey, updated)
            ScheduleWidgetProvider.renderAllForContext(this)
            selectedDayKey = targetDayKey
            dialog.dismiss()
            rebuildScreen(animateEntrance = false)
            Toast.makeText(this, "Расписание и виджет обновлены с фото", Toast.LENGTH_SHORT).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        actions.addView(makeDialogBtn("Отмена", false, colors, tfBold) {
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8f) }
        })

        box.addView(actions)
        root.addView(box)
        dialog.show()
    }

    private fun buildPhotoOverlay(): FrameLayout {
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#F408080A"))
            isClickable = true
            isFocusable = true
        }

        zoomPhotoView = ZoomablePhotoView(this)
        overlay.addView(zoomPhotoView, matchParentParams())

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
            setBackgroundColor(Color.argb(200, 10, 10, 14))
        }
        ViewCompat.setOnApplyWindowInsetsListener(topBar) { v, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
            v.setPadding(dp(16f), top + dp(10f), dp(16f), dp(12f))
            insets
        }

        topBar.addView(TextView(this).apply {
            text = "Фото расписания"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        topBar.addView(TextView(this).apply {
            text = "Распознать"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(dp(11f), dp(7f), dp(11f), dp(7f))
            background = makeBoxDrawable(10f, Color.argb(55, 56, 189, 248), Color.argb(120, 56, 189, 248), 0.8f)
            setOnClickListener {
                closePhotoOverlay()
                runPhotoOcrFlow()
            }
        })

        topBar.addView(TextView(this).apply {
            text = "Закрыть"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(dp(11f), dp(7f), dp(11f), dp(7f))
            background = makeBoxDrawable(10f, Color.argb(65, 255, 255, 255), Color.argb(95, 255, 255, 255), 0.8f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8f) }
            setOnClickListener { closePhotoOverlay() }
        })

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
            Toast.makeText(this, "Фото расписания не загружено", Toast.LENGTH_SHORT).show()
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
        rebuildScreen(animateEntrance = false)
        ScheduleWidgetProvider.fetchRemoteAsync(this) {
            ScheduleWidgetProvider.scheduleNextMinuteTick(this)
            runOnUiThread {
                isSyncing = false
                rebuildScreen(animateEntrance = false)
            }
        }
    }

    private fun makeIconBtn(
        kind: AppIconKind,
        config: UiConfig,
        colors: ThemeColors,
        highlightDot: Boolean,
        onClick: () -> Unit
    ): FrameLayout {
        val alphaInt = ((config.cardAlpha / 100f) * 255f).toInt().coerceIn(55, 255)
        val box = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f))
            background = makeBoxDrawable(12f, ThemePrefs.withAlpha(colors.card, alphaInt), colors.border, config.borderWidthDp.toFloat())
            setOnClickListener { onClick() }
        }
        UiMotion.attachPressBounce(box, config)
        box.addView(VectorIconView(this, kind, colors.textPrimary).apply {
            layoutParams = FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.CENTER)
        })
        if (highlightDot) {
            box.addView(View(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(7f), dp(7f), Gravity.TOP or Gravity.END).apply {
                    topMargin = dp(6f)
                    marginEnd = dp(6f)
                }
                background = makeCircle(colors.accent)
            })
        }
        return box
    }

    private fun makeStyledInput(value: String, hint: String, colors: ThemeColors, tfReg: Typeface): EditText {
        return EditText(this).apply {
            setText(value)
            this.hint = hint
            setHintTextColor(colors.textMuted)
            setTextColor(colors.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = tfReg
            setSingleLine(true)
            setPadding(dp(11f), dp(9f), dp(11f), dp(9f))
            background = makeBoxDrawable(10f, colors.cardAlt, colors.border, 1f)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun makeDialogBtn(
        label: String,
        primary: Boolean,
        colors: ThemeColors,
        tfBold: Typeface,
        onClick: () -> Unit
    ): TextView {
        val textCol = if (primary) {
            if (ThemePrefs.isDarkColor(colors.accent)) Color.WHITE else Color.parseColor("#111113")
        } else {
            colors.textPrimary
        }
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(textCol)
            typeface = tfBold
            setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
            background = makeBoxDrawable(
                11f,
                if (primary) colors.accent else colors.cardAlt,
                if (primary) colors.accent else colors.border,
                1f
            )
            setOnClickListener { onClick() }
        }
    }

    private fun dp(v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

    private fun dpF(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    private fun makeBoxDrawable(radiusDp: Float, fillColor: Int, strokeColor: Int, strokeDp: Float): GradientDrawable {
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

    // === ПРОСМОТРЩИК ФОТО С ЗУМОМ ===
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
