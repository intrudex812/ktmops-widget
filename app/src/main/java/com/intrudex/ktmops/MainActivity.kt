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
    private var selectedWeekKey: String? = null
    private var selectedDayKey: String? = null
    private var isSyncing = false

    private var titleTapCount = 0
    private var lastTitleTapMs = 0L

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

        BackendClient.sendAnalyticsPing(this, "android_app")
        rebuildScreen(animateEntrance = true)
        syncNow()

        if (intent?.getBooleanExtra("open_admin", false) == true) {
            handler.post { showAdminDialog() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("open_admin", false)) {
            showAdminDialog()
        }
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

    private fun activeWeekKey(): String {
        return selectedWeekKey ?: mergedSchedule.activeWeek.ifBlank { "cur" }
    }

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
        if (selectedWeekKey != null && selectedWeekKey !in mergedSchedule.weeks.keys) {
            selectedWeekKey = null
        }

        val shownWeek = mergedSchedule.forWeek(selectedWeekKey)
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
            setOnClickListener {
                val nowMs = System.currentTimeMillis()
                if (nowMs - lastTitleTapMs > 1500L) titleTapCount = 0
                lastTitleTapMs = nowMs
                titleTapCount++
                if (titleTapCount >= 5) {
                    titleTapCount = 0
                    showAdminDialog()
                }
            }
        }

        titleCol.addView(TextView(this).apply {
            text = config.groupTitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f * fs)
            setTextColor(colors.textPrimary)
            typeface = tfBold
            letterSpacing = -0.025f
        })

        titleCol.addView(TextView(this).apply {
            text = when {
                isSyncing -> "Обновление расписания..."
                ui.hasLocalOverrides && shownWeek.period.isNotBlank() -> "${shownWeek.period} · с правками"
                ui.hasLocalOverrides -> "Активны правки с фото"
                shownWeek.period.isNotBlank() -> shownWeek.period
                ui.isOnline -> "Синхронизировано"
                else -> "Офлайн-кэш"
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f * fs)
            setTextColor(colors.textSecondary)
            typeface = tfReg
            setPadding(0, dp(2f), 0, 0)
        })

        val chatBtn = makeChatIconBtn(config, colors) {
            showChatDialog()
        }
        val photoBtn = makeIconBtn(AppIconKind.PHOTO, config, colors, highlightDot = hasPhoto || ui.hasLocalOverrides) {
            showPhotoMenuDialog()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(6f)
        }
        val refreshBtn = makeIconBtn(AppIconKind.REFRESH, config, colors, highlightDot = false) {
            if (!isSyncing) syncNow()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(6f)
        }
        val gearBtn = makeIconBtn(AppIconKind.GEAR, config, colors, highlightDot = false) {
            startActivity(Intent(this, SettingsActivity::class.java))
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(6f)
        }

        headerRow.addView(titleCol)
        headerRow.addView(chatBtn)
        headerRow.addView(photoBtn)
        headerRow.addView(refreshBtn)
        headerRow.addView(gearBtn)
        col.addView(headerRow)
        if (animateEntrance) UiMotion.enterStagger(headerRow, animIndex++, config)

        // === ПЕРЕКЛЮЧАТЕЛЬ НЕДЕЛЬ ===
        if (mergedSchedule.weeks.size > 1) {
            val hScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10f) }
            }
            val weekRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val currentSelWk = selectedWeekKey ?: mergedSchedule.activeWeek
            val selFg = if (ThemePrefs.isDarkColor(colors.accent)) Color.WHITE else Color.parseColor("#111113")
            val alphaInt = ((config.cardAlpha / 100f) * 255f).toInt().coerceIn(55, 255)

            mergedSchedule.weeks.keys.sorted().forEachIndexed { idx, wkKey ->
                val entry = mergedSchedule.weeks[wkKey] ?: return@forEachIndexed
                val isSel = wkKey == currentSelWk
                val cleanPeriod = entry.period.replace(Regex("\\.20\\d\\d"), "")
                val tag = if (wkKey == mergedSchedule.activeWeek) " · тек." else ""
                val chip = TextView(this).apply {
                    text = cleanPeriod + tag
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f * fs)
                    setTextColor(if (isSel) selFg else colors.textSecondary)
                    typeface = tfBold
                    setPadding(dp(11f), dp(6.5f), dp(11f), dp(6.5f))
                    background = makeBoxDrawable(
                        10f,
                        if (isSel) colors.accent else ThemePrefs.withAlpha(colors.card, alphaInt),
                        if (isSel) colors.accent else colors.border,
                        config.borderWidthDp.toFloat().coerceAtLeast(1f)
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        if (idx > 0) marginStart = dp(6f)
                    }
                    setOnClickListener {
                        selectedWeekKey = wkKey
                        rebuildScreen(animateEntrance = false)
                    }
                }
                weekRow.addView(chip)
            }
            hScroll.addView(weekRow)
            col.addView(hScroll)
        }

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
                ).apply { topMargin = dp(12f) }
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
            ).apply { topMargin = dp(14f) }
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

        // === ПЕРЕКЛЮЧАТЕЛЬ ДНЕЙ ===
        val tabs = AnimatedDayTabsView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16f) }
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

        val daySec = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        daySectionContainer = daySec
        col.addView(daySec)
        renderDaySection(animateSwitch = animateEntrance)

        // === ЗВОНКИ И ПЕРЕМЕНЫ ===
        if (config.showBellsCard) {
            col.addView(TextView(this).apply {
                text = "ЗВОНКИ И ПЕРЕМЕНЫ"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f * fs)
                setTextColor(colors.textMuted)
                typeface = tfBold
                letterSpacing = 0.08f
                setPadding(dp(2f), dp(18f), 0, dp(8f))
            })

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
                    setTextColor(when { bRow.isLunch -> colors.success; bRow.isBreak -> colors.textSecondary; else -> colors.textPrimary })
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
                    setTextColor(when { bRow.isLunch -> colors.success; bRow.isBreak -> colors.textMuted; else -> colors.textSecondary })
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
        val shownWeek = mergedSchedule.forWeek(selectedWeekKey)
        val wkKey = activeWeekKey()
        val isCurrentActiveWeek = selectedWeekKey == null || selectedWeekKey == mergedSchedule.activeWeek

        val dayItems = ScheduleEngine.dayItemsForKey(shownWeek.days, dayKey)
        val isDisplayDay = isCurrentActiveWeek && ui.displayDayKey == dayKey
        val highlightPair = if (isDisplayDay) ui.highlightedPair else null
        val dayTitle = ScheduleEngine.fullDayNames[dayKey] ?: ""
        val activeCount = dayItems.count { it.hasSubject() }
        val dayHasOverrides = isCurrentActiveWeek && ScheduleOverrides.hasOverridesForDay(this, dayKey)

        container.removeAllViews()

        val sectionHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), dp(16f), dp(2f), dp(8f))
        }
        sectionHeader.addView(TextView(this).apply {
            val todaySuffix = if (isCurrentActiveWeek && dayKey == todayKey) " · СЕГОДНЯ" else ""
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
                setOnClickListener { showLessonDetailDialog(wkKey, dayKey, LessonItem(1, "—", "", "")) }
            })
            listInner.addView(emptyBox)
        } else {
            dayItems.forEachIndexed { idx, item ->
                val isEmpty = !item.hasSubject()
                val isHighlight = highlightPair != null && item.num == highlightPair
                val isCurrent = isHighlight && ui.activePair == item.num
                val isPast = !isHighlight && isDisplayDay && item.num in ui.pastPairs
                val hw = ScheduleOverrides.getHomework(this, wkKey, dayKey, item.num)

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
                        showLessonDetailDialog(wkKey, dayKey, item)
                    }
                }
                UiMotion.attachPressBounce(row, config)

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
                        setColor(when { isHighlight -> activeAccent; isPast -> colors.textMuted; else -> colors.border })
                    }
                }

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
                if (hw != null) {
                    pairTop.addView(TextView(this).apply {
                        text = if (hw.done) "ДЗ ✓" else "ДЗ"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.2f * fs)
                        setTextColor(colors.success)
                        typeface = tfBold
                        setPadding(dp(5f), dp(1f), dp(5f), dp(1f))
                        background = makeBoxDrawable(4f, ThemePrefs.withAlpha(colors.success, 30), ThemePrefs.withAlpha(colors.success, 95), 0.7f)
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

                if (hw != null && !hw.done) {
                    midCol.addView(TextView(this).apply {
                        text = "ДЗ: ${hw.text}"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f * fs)
                        setTextColor(colors.success)
                        typeface = tfReg
                        setPadding(0, dp(2.5f), 0, 0)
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

    // === КАРТОЧКА ПАРЫ: ДЗ, ФИО И БЫСТРАЯ ПРАВКА ===
    private fun showLessonDetailDialog(wkKey: String, dayKey: String, item: LessonItem) {
        val config = ThemePrefs.load(this)
        val colors = ThemePrefs.colorsFor(config)
        val tfReg = ThemePrefs.resolveTypeface(this, config.font, bold = false)
        val tfBold = ThemePrefs.resolveTypeface(this, config.font, bold = true)
        val existingHw = ScheduleOverrides.getHomework(this, wkKey, dayKey, item.num)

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
            setPadding(0, dp(4f), 0, dp(10f))
        })

        // Блок ДЗ
        box.addView(TextView(this).apply {
            text = "ДОМАШНЕЕ ЗАДАНИЕ / ЗАМЕТКА"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTextColor(colors.success)
            typeface = tfBold
            letterSpacing = 0.08f
            setPadding(dp(2f), 0, 0, dp(6f))
        })
        val hwInput = makeStyledInput(existingHw?.text ?: "", "Например: стр. 45, упр. 3", colors, tfReg)
        box.addView(hwInput)

        val hwDoneCheck = CheckBox(this).apply {
            text = "ДЗ выполнено"
            isChecked = existingHw?.done ?: false
            setTextColor(colors.textPrimary)
            typeface = tfReg
            setPadding(dp(4f), dp(6f), 0, dp(6f))
        }
        box.addView(hwDoneCheck)

        // Подробное время и кабинет
        box.addView(TextView(this).apply {
            val roomLine = if (item.room.isNotBlank()) "\nКабинет: ${item.room}" else ""
            val noteLine = if (item.note.isNotBlank()) "\nПометка: ${item.note}" else ""
            text = ScheduleEngine.pairDetailedTime(item.num) + roomLine + noteLine
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colors.textSecondary)
            typeface = tfReg
            setPadding(dp(2f), dp(6f), dp(2f), dp(12f))
        })

        // Поля редактирования пары / ФИО
        box.addView(TextView(this).apply {
            text = "РЕДАКТИРОВАТЬ ПАРУ / ФИО"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTextColor(colors.textMuted)
            typeface = tfBold
            letterSpacing = 0.08f
            setPadding(dp(2f), 0, 0, dp(8f))
        })

        val subjInput = makeStyledInput(if (item.hasSubject()) item.subject else "", "Предмет (или «—» если нет)", colors, tfReg)
        val teacherInput = makeStyledInput(item.teacher, "ФИО преподавателя", colors, tfReg)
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
            val hwText = hwInput.text.toString().trim()
            ScheduleOverrides.saveHomework(
                this, wkKey, dayKey, item.num,
                if (hwText.isNotEmpty()) HomeworkItem(hwText, hwDoneCheck.isChecked) else null
            )

            val newSubj = subjInput.text.toString().trim().ifEmpty { "—" }
            val newTeacher = teacherInput.text.toString().trim()
            val newRoom = roomInput.text.toString().trim()
            val newNote = noteInput.text.toString().trim()

            val onlyTeacherChanged = newSubj == item.subject &&
                newRoom == item.room &&
                newNote == item.note &&
                !item.isOverridden

            if (onlyTeacherChanged) {
                if (item.hasSubject() && newTeacher != item.teacher) {
                    ScheduleOverrides.saveTeacherForSubject(this, item.subject, newTeacher)
                }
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
            Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show()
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

    // === ОБЩИЙ ЧАТ (ANDROID + IPHONE + WEB) ===
    private fun showChatDialog() {
        val config = ThemePrefs.load(this)
        val colors = ThemePrefs.colorsFor(config)
        val tfReg = ThemePrefs.resolveTypeface(this, config.font, bold = false)
        val tfBold = ThemePrefs.resolveTypeface(this, config.font, bold = true)

        if (ThemePrefs.getChatNick(this).isBlank()) {
            askNickDialog(colors, tfReg, tfBold) { showChatDialog() }
            return
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
            background = makeBoxDrawable(20f, colors.card, colors.border, 1f)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), 0, dp(2f), dp(10f))
        }
        topBar.addView(TextView(this).apply {
            text = "Общий чат"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(colors.textPrimary)
            typeface = tfBold
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        topBar.addView(makeDialogBtn("Ник", false, colors, tfBold) {
            askNickDialog(colors, tfReg, tfBold) {}
        }.apply {
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
        })

        val msgScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(360f))
            isVerticalScrollBarEnabled = false
        }
        val msgList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4f), 0, dp(8f))
        }
        msgList.addView(TextView(this).apply {
            text = "Загрузка сообщений..."
            setTextColor(colors.textSecondary)
            gravity = Gravity.CENTER
            setPadding(0, dp(24f), 0, dp(24f))
        })
        msgScroll.addView(msgList)

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10f), 0, 0)
        }
        val inputEt = makeStyledInput("", "Написать сообщение...", colors, tfReg).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val myId = ThemePrefs.getInstallId(this)
        fun refreshMessages(scrollDown: Boolean) {
            BackendClient.fetchChat { msgs ->
                if (msgs == null) return@fetchChat
                msgList.removeAllViews()
                if (msgs.isEmpty()) {
                    msgList.addView(TextView(this).apply {
                        text = "Сообщений пока нет. Напиши первым!"
                        setTextColor(colors.textSecondary)
                        gravity = Gravity.CENTER
                        setPadding(0, dp(24f), 0, dp(24f))
                    })
                    return@fetchChat
                }
                for (m in msgs) {
                    val mine = m.uid == myId
                    val wrap = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = if (mine) Gravity.END else Gravity.START
                        setPadding(0, dp(4f), 0, dp(4f))
                    }
                    val bubble = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(11f), dp(8f), dp(11f), dp(8f))
                        background = makeBoxDrawable(
                            13f,
                            if (mine) ThemePrefs.withAlpha(colors.accent, if (colors.isLight) 34 else 52) else colors.cardAlt,
                            if (mine) colors.accent else colors.border,
                            0.9f
                        )
                    }
                    val timePart = if (m.ts.length >= 16) m.ts.substring(11, 16) else ""
                    bubble.addView(TextView(this).apply {
                        text = "${m.name} · ${m.platform} · $timePart"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                        setTextColor(if (mine) colors.accent else colors.textSecondary)
                        typeface = tfBold
                    })
                    bubble.addView(TextView(this).apply {
                        text = m.text
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                        setTextColor(colors.textPrimary)
                        typeface = tfReg
                        setPadding(0, dp(2f), 0, 0)
                    })
                    wrap.addView(bubble)
                    msgList.addView(wrap)
                }
                if (scrollDown) {
                    msgScroll.post { msgScroll.fullScroll(View.FOCUS_DOWN) }
                }
            }
        }

        val sendBtn = makeDialogBtn("→", true, colors, tfBold) {
            val txt = inputEt.text.toString().trim()
            if (txt.isEmpty()) return@makeDialogBtn
            inputEt.setText("")
            BackendClient.sendChatMessage(this, txt) { ok ->
                if (ok) refreshMessages(true)
                else Toast.makeText(this, "Ошибка отправки", Toast.LENGTH_SHORT).show()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(46f), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8f)
            }
        }

        inputRow.addView(inputEt)
        inputRow.addView(sendBtn)

        val dialog = AlertDialog.Builder(this).setView(container).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        topBar.addView(makeDialogBtn("✕", false, colors, tfBold) {
            dialog.dismiss()
        }.apply {
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6f) }
        })

        container.addView(topBar)
        container.addView(msgScroll)
        container.addView(inputRow)

        val pollRunnable = object : Runnable {
            override fun run() {
                if (dialog.isShowing) {
                    refreshMessages(false)
                    handler.postDelayed(this, 5000L)
                }
            }
        }
        dialog.setOnDismissListener { handler.removeCallbacks(pollRunnable) }
        dialog.show()
        refreshMessages(true)
        handler.postDelayed(pollRunnable, 5000L)
    }

    private fun askNickDialog(colors: ThemeColors, tfReg: Typeface, tfBold: Typeface, onSaved: () -> Unit) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(18f), dp(18f), dp(18f))
            background = makeBoxDrawable(18f, colors.card, colors.border, 1f)
        }
        box.addView(TextView(this).apply {
            text = "Ник для общего чата"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(colors.textPrimary)
            typeface = tfBold
        })
        val et = makeStyledInput(ThemePrefs.getChatNick(this), "Твоё имя или ник", colors, tfReg).apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(10f)
        }
        box.addView(et)

        val d = AlertDialog.Builder(this).setView(box).create()
        d.window?.setBackgroundDrawableResource(android.R.color.transparent)

        box.addView(makeDialogBtn("Сохранить", true, colors, tfBold) {
            val n = et.text.toString().trim()
            if (n.isNotEmpty()) {
                ThemePrefs.setChatNick(this, n)
                d.dismiss()
                onSaved()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12f)
            }
        })
        d.show()
    }

    // === СКРЫТАЯ АДМИН-ПАНЕЛЬ АНАЛИТИКИ ===
    private fun showAdminDialog() {
        val config = ThemePrefs.load(this)
        val colors = ThemePrefs.colorsFor(config)
        val tfReg = ThemePrefs.resolveTypeface(this, config.font, bold = false)
        val tfBold = ThemePrefs.resolveTypeface(this, config.font, bold = true)

        val savedKey = ThemePrefs.getAdminKey(this)
        if (savedKey.isBlank()) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18f), dp(18f), dp(18f), dp(18f))
                background = makeBoxDrawable(18f, colors.card, colors.border, 1f)
            }
            box.addView(TextView(this).apply {
                text = "Вход в аналитику (Admin)"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(colors.textPrimary)
                typeface = tfBold
            })
            val et = makeStyledInput("", "Секретный ADMIN_KEY", colors, tfReg).apply {
                (layoutParams as LinearLayout.LayoutParams).topMargin = dp(10f)
            }
            box.addView(et)
            val d = AlertDialog.Builder(this).setView(box).create()
            d.window?.setBackgroundDrawableResource(android.R.color.transparent)
            box.addView(makeDialogBtn("Войти", true, colors, tfBold) {
                val k = et.text.toString().trim()
                if (k.isNotEmpty()) {
                    ThemePrefs.setAdminKey(this, k)
                    d.dismiss()
                    showAdminDialog()
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(12f)
                }
            })
            d.show()
            return
        }

        val root = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(18f), dp(18f), dp(18f))
            background = makeBoxDrawable(20f, colors.card, colors.border, 1f)
        }
        val statusTv = TextView(this).apply {
            text = "Загрузка статистики..."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(colors.textSecondary)
            typeface = tfReg
            setPadding(0, dp(8f), 0, dp(12f))
        }
        box.addView(TextView(this).apply {
            text = "Аналитика (Admin)"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(colors.textPrimary)
            typeface = tfBold
        })
        box.addView(statusTv)
        root.addView(box)

        val dialog = AlertDialog.Builder(this).setView(root).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        fun formatMap(title: String, m: Map<String, Int>): String {
            if (m.isEmpty()) return ""
            return "\n$title:\n" + m.entries.joinToString("\n") { "  • ${it.key}: ${it.value}" }
        }

        BackendClient.fetchAdminStats(savedKey) { stats ->
            if (stats == null) {
                ThemePrefs.setAdminKey(this, "")
                statusTv.text = "Неверный ADMIN_KEY или нет сети."
                statusTv.setTextColor(colors.warning)
            } else {
                statusTv.setTextColor(colors.textPrimary)
                statusTv.text = buildString {
                    append("Всего установок: ${stats.total}\n")
                    append("Активных за 24ч: ${stats.active24h}\n")
                    append("Активных за 7 дн: ${stats.active7d}")
                    append(formatMap("Платформы", stats.byPlatform))
                    append(formatMap("Темы", stats.byTheme))
                    append(formatMap("Частицы", stats.byParticles))
                    append(formatMap("Шрифты", stats.byFont))
                }
            }
        }

        box.addView(makeDialogBtn("Очистить общий чат", false, colors, tfBold) {
            BackendClient.clearChatAdmin(savedKey) { ok ->
                Toast.makeText(this, if (ok) "Чат очищен" else "Ошибка", Toast.LENGTH_SHORT).show()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        })
        box.addView(makeDialogBtn("Выйти из админки", false, colors, tfBold) {
            ThemePrefs.setAdminKey(this, "")
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8f)
            }
        })
        box.addView(makeDialogBtn("Закрыть", true, colors, tfBold) {
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8f)
            }
        })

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
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) }
            })
            box.addView(makeDialogBtn("Открыть фото на весь экран", false, colors, tfBold) {
                dialog.dismiss()
                openPhotoOverlay()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) }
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
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) }
            })
        }

        box.addView(makeDialogBtn("Закрыть", false, colors, tfBold) {
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) }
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

    private fun showOcrReviewDialog(result: OcrParseResult, colors: ThemeColors, tfReg: Typeface, tfBold: Typeface) {
        var targetDayKey = result.detectedDayKey ?: selectedDayKey ?: "mon"
        val existingForDay = ScheduleEngine.dayItemsForKey(mergedSchedule.days, targetDayKey).associateBy { it.num }
        val recognizedByNum = result.lessons.associateBy { it.num }
        val maxPair = maxOf(5, recognizedByNum.keys.maxOrNull() ?: 5, existingForDay.keys.maxOrNull() ?: 5).coerceAtMost(7)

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
                setOnClickListener { targetDayKey = k; refreshDayButtons() }
            }
            dayButtons.add(k to tv)
            dayPickRow.addView(tv)
        }
        refreshDayButtons()
        box.addView(dayPickRow)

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
                layoutParams = LinearLayout.LayoutParams(dp(68f), LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) }
            }
            row1.addView(subjEt)
            row1.addView(roomEt)
            box.addView(row1)

            val teacherEt = makeStyledInput(item.teacher, "ФИО преподавателя (необязательно)", colors, tfReg).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(5f) }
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
        actions.addView(makeDialogBtn("Применить", true, colors, tfBold) {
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
            Toast.makeText(this, "Расписание и виджет обновлены", Toast.LENGTH_SHORT).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        actions.addView(makeDialogBtn("Отмена", false, colors, tfBold) {
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8f) }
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
            setOnClickListener { closePhotoOverlay(); runPhotoOcrFlow() }
        })
        topBar.addView(TextView(this).apply {
            text = "Закрыть"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(dp(11f), dp(7f), dp(11f), dp(7f))
            background = makeBoxDrawable(10f, Color.argb(65, 255, 255, 255), Color.argb(95, 255, 255, 255), 0.8f)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8f) }
            setOnClickListener { closePhotoOverlay() }
        })

        overlay.addView(topBar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))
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

    private fun makeChatIconBtn(config: UiConfig, colors: ThemeColors, onClick: () -> Unit): FrameLayout {
        val alphaInt = ((config.cardAlpha / 100f) * 255f).toInt().coerceIn(55, 255)
        val box = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(38f), dp(38f))
            background = makeBoxDrawable(12f, ThemePrefs.withAlpha(colors.card, alphaInt), colors.border, config.borderWidthDp.toFloat())
            setOnClickListener { onClick() }
        }
        UiMotion.attachPressBounce(box, config)
        box.addView(object : View(this) {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = dpF(1.8f)
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = colors.textPrimary
            }
            override fun onDraw(c: Canvas) {
                val w = width.toFloat(); val h = height.toFloat()
                val rect = RectF(w * 0.14f, h * 0.16f, w * 0.86f, h * 0.72f)
                c.drawRoundRect(rect, w * 0.22f, w * 0.22f, p)
                val tail = Path().apply {
                    moveTo(w * 0.30f, h * 0.72f)
                    lineTo(w * 0.18f, h * 0.88f)
                    lineTo(w * 0.48f, h * 0.72f)
                }
                c.drawPath(tail, p)
            }
        }.apply {
            layoutParams = FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.CENTER)
        })
        return box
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
            layoutParams = LinearLayout.LayoutParams(dp(38f), dp(38f))
            background = makeBoxDrawable(12f, ThemePrefs.withAlpha(colors.card, alphaInt), colors.border, config.borderWidthDp.toFloat())
            setOnClickListener { onClick() }
        }
        UiMotion.attachPressBounce(box, config)
        box.addView(VectorIconView(this, kind, colors.textPrimary).apply {
            layoutParams = FrameLayout.LayoutParams(dp(19f), dp(19f), Gravity.CENTER)
        })
        if (highlightDot) {
            box.addView(View(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(7f), dp(7f), Gravity.TOP or Gravity.END).apply {
                    topMargin = dp(5f)
                    marginEnd = dp(5f)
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

    private fun makeDialogBtn(label: String, primary: Boolean, colors: ThemeColors, tfBold: Typeface, onClick: () -> Unit): TextView {
        val textCol = if (primary) {
            if (ThemePrefs.isDarkColor(colors.accent)) Color.WHITE else Color.parseColor("#111113")
        } else colors.textPrimary
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(textCol)
            typeface = tfBold
            setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
            background = makeBoxDrawable(11f, if (primary) colors.accent else colors.cardAlt, if (primary) colors.accent else colors.border, 1f)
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
                if (scale == 1f) { offsetX = 0f; offsetY = 0f } else {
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
                if (scale > 1.2f) { scale = 1f; offsetX = 0f; offsetY = 0f } else {
                    scale = 2.6f
                    offsetX = (width / 2f - e.x) * 1.3f
                    offsetY = (height / 2f - e.y) * 1.3f
                    clampOffsets()
                }
                invalidate()
                return true
            }
        })

        fun setBitmap(bmp: Bitmap) { bitmap?.recycle(); bitmap = bmp; scale = 1f; offsetX = 0f; offsetY = 0f; invalidate() }
        fun clearBitmap() { bitmap?.recycle(); bitmap = null; invalidate() }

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
                MotionEvent.ACTION_DOWN -> { lastX = event.x; lastY = event.y; isDragging = true }
                MotionEvent.ACTION_MOVE -> {
                    if (isDragging && !scaleDetector.isInProgress && scale > 1f) {
                        offsetX += event.x - lastX; offsetY += event.y - lastY
                        clampOffsets(); invalidate()
                    }
                    lastX = event.x; lastY = event.y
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
