package com.intrudex.ktmops

import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

class SettingsActivity : AppCompatActivity() {

    private lateinit var rootFrame: FrameLayout
    private lateinit var bgView: DynamicBackgroundView
    private lateinit var particleView: ParticleOverlayView
    private lateinit var mainCol: LinearLayout
    private lateinit var previewImage: ImageView
    private lateinit var scrollContainer: ScrollView

    private var statusTopInset = 0
    private var navBottomInset = 0

    private val pickWidgetBg = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val ok = ThemePrefs.saveImageFromUri(this, uri, ThemePrefs.FILE_WIDGET_BG, maxDim = 1280)
            if (ok) {
                ThemePrefs.setWidgetBgMode(this, BgMode.PHOTO)
                Toast.makeText(this, "Фон виджета обновлён", Toast.LENGTH_SHORT).show()
                applyAndRefreshWidget()
                rebuildUi()
            } else {
                Toast.makeText(this, "Не удалось загрузить фото", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val pickAppBg = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val ok = ThemePrefs.saveImageFromUri(this, uri, ThemePrefs.FILE_APP_BG, maxDim = 1440)
            if (ok) {
                ThemePrefs.setAppBgMode(this, BgMode.PHOTO)
                Toast.makeText(this, "Фон приложения обновлён", Toast.LENGTH_SHORT).show()
                rebuildUi()
            } else {
                Toast.makeText(this, "Не удалось загрузить фото", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val pickCustomFont = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val ok = ThemePrefs.saveCustomFontFromUri(this, uri)
            if (ok) {
                Toast.makeText(this, "Свой шрифт применён!", Toast.LENGTH_SHORT).show()
                applyAndRefreshWidget()
                rebuildUi()
            } else {
                Toast.makeText(this, "Выбери корректный файл .ttf или .otf", Toast.LENGTH_SHORT).show()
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
        rootFrame.addView(bgView, matchParent())

        mainCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rootFrame.addView(mainCol, matchParent())

        particleView = ParticleOverlayView(this)
        rootFrame.addView(particleView, matchParent())

        setContentView(rootFrame)

        ViewCompat.setOnApplyWindowInsetsListener(rootFrame) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val changed = (bars.top != statusTopInset || bars.bottom != navBottomInset)
            statusTopInset = maxOf(bars.top, statusTopInset)
            navBottomInset = bars.bottom
            if (changed) rebuildUi()
            insets
        }
        ViewCompat.requestApplyInsets(rootFrame)

        rebuildUi()
    }

    override fun onResume() {
        super.onResume()
        val cfg = ThemePrefs.load(this)
        bgView.applyConfig(cfg)
        bgView.setActive(true)
        particleView.applyConfig(cfg)
        particleView.setActive(true)
    }

    override fun onPause() {
        super.onPause()
        bgView.setActive(false)
        particleView.setActive(false)
        ScheduleWidgetProvider.renderAllForContext(this)
    }

    private fun ensureNotifPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 901)
        }
    }

    private fun matchParent() = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT
    )

    private fun applyAndRefreshWidget() {
        val cfg = ThemePrefs.load(this)
        bgView.applyConfig(cfg)
        particleView.applyConfig(cfg)
        updateLivePreview()
        ScheduleWidgetProvider.renderAllForContext(this)
    }

    private fun updateLivePreview() {
        if (!::previewImage.isInitialized) return
        val cfg = ThemePrefs.load(this)
        val state = ScheduleWidgetProvider.currentUiState(this)
        val bmp = ScheduleWidgetProvider.drawWidgetBitmap(this, state, cfg, 920, 435)
        previewImage.setImageBitmap(bmp)
    }

    private fun rebuildUi() {
        val scrollY = if (::scrollContainer.isInitialized) scrollContainer.scrollY else 0

        val cfg = ThemePrefs.load(this)
        val colors = ThemePrefs.colorsFor(cfg)
        val tfReg = ThemePrefs.resolveTypeface(this, cfg.font, bold = false)
        val tfBold = ThemePrefs.resolveTypeface(this, cfg.font, bold = true)

        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = colors.isLight
            isAppearanceLightNavigationBars = colors.isLight
        }

        bgView.applyConfig(cfg)
        particleView.applyConfig(cfg)

        mainCol.removeAllViews()

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), statusTopInset + dp(10f), dp(16f), dp(10f))
            setBackgroundColor(ThemePrefs.withAlpha(colors.bg, 210))
        }

        topBar.addView(TextView(this).apply {
            text = "← Назад"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(colors.accent)
            typeface = tfBold
            setPadding(dp(2f), dp(6f), dp(10f), dp(6f))
            setOnClickListener { finish() }
        })

        topBar.addView(TextView(this).apply {
            text = "Кастомизация"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(colors.textPrimary)
            typeface = tfBold
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        topBar.addView(TextView(this).apply {
            text = "Сброс"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(colors.textSecondary)
            typeface = tfBold
            setPadding(dp(10f), dp(6f), dp(2f), dp(6f))
            setOnClickListener {
                ThemePrefs.reset(this@SettingsActivity)
                Toast.makeText(this@SettingsActivity, "Все настройки сброшены", Toast.LENGTH_SHORT).show()
                applyAndRefreshWidget()
                rebuildUi()
            }
        })
        mainCol.addView(topBar)

        val previewHolder = FrameLayout(this).apply {
            setPadding(dp(16f), dp(8f), dp(16f), dp(11f))
            setBackgroundColor(ThemePrefs.withAlpha(colors.cardAlt, 195))
        }
        previewImage = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(148f))
        }
        previewHolder.addView(previewImage)
        mainCol.addView(previewHolder)
        mainCol.addView(View(this).apply {
            setBackgroundColor(colors.border)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1f))
        })

        scrollContainer = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(12f), dp(16f), navBottomInset + dp(34f))
        }

        // 1. ТЕМЫ ОФОРМЛЕНИЯ (12) + ЭКСПОРТ/ИМПОРТ
        content.addView(sectionTitle("ТЕМЫ ОФОРМЛЕНИЯ (12)", colors, tfBold))
        val themeCard = makeSectionCard(cfg, colors)
        val themes = AppThemeId.values()
        for (rowIdx in 0 until 4) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                if (rowIdx > 0) setPadding(0, dp(7f), 0, 0)
            }
            for (colIdx in 0 until 3) {
                val t = themes[rowIdx * 3 + colIdx]
                val selected = cfg.theme == t
                val tColors = ThemePrefs.colorsFor(cfg.copy(theme = t, accentHex = t.defaultAccent))

                val chip = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(9f), dp(10f), dp(8f), dp(10f))
                    background = makeBoxDrawable(
                        11f,
                        if (selected) ThemePrefs.withAlpha(colors.accent, if (colors.isLight) 28 else 40) else colors.cardAlt,
                        if (selected) colors.accent else colors.border,
                        if (selected) 1.5f else 0.9f
                    )
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (colIdx > 0) marginStart = dp(6f)
                    }
                    setOnClickListener {
                        ThemePrefs.applyThemePreset(this@SettingsActivity, t)
                        applyAndRefreshWidget()
                        rebuildUi()
                    }
                }

                val dot = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(14f), dp(14f)).apply { marginEnd = dp(6f) }
                    background = GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(tColors.bg, tColors.accent)
                    ).apply {
                        shape = GradientDrawable.OVAL
                        setStroke(dp(1f), tColors.border)
                    }
                }

                chip.addView(dot)
                chip.addView(TextView(this).apply {
                    text = t.title
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    setTextColor(if (selected) colors.textPrimary else colors.textSecondary)
                    typeface = if (selected) tfBold else tfReg
                    maxLines = 1
                })
                row.addView(chip)
            }
            themeCard.addView(row)
        }

        themeCard.addView(subLabel("Акцентный цвет", colors, tfBold, topDp = 16f))
        for (r in 0 until 2) {
            val swatchRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                if (r > 0) setPadding(0, dp(6f), 0, 0)
            }
            for (c in 0 until 6) {
                val (hex, _) = ThemePrefs.accentPresets[r * 6 + c]
                val colInt = ThemePrefs.parseColorSafe(hex)
                val isSelected = cfg.accentHex.equals(hex, ignoreCase = true)
                val wrap = FrameLayout(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, dp(36f), 1f).apply {
                        if (c > 0) marginStart = dp(4f)
                    }
                    setOnClickListener {
                        ThemePrefs.setAccentHex(this@SettingsActivity, hex)
                        applyAndRefreshWidget()
                        rebuildUi()
                    }
                }
                wrap.addView(View(this).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(28f), dp(28f), Gravity.CENTER)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(colInt)
                        setStroke(dp(if (isSelected) 2.5f else 1f), if (isSelected) colors.textPrimary else colors.border)
                    }
                })
                swatchRow.addView(wrap)
            }
            themeCard.addView(swatchRow)
        }
        themeCard.addView(makeHexRow(cfg.accentHex, "Свой HEX (#FF5A1F)", colors, tfReg, tfBold) { hex ->
            ThemePrefs.setAccentHex(this, hex)
            applyAndRefreshWidget()
            rebuildUi()
        })

        // Экспорт и импорт пресета дизайна
        val presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12f), 0, 0)
        }
        presetRow.addView(makeActionBtn("Поделиться темой", false, colors, tfBold) {
            val code = ThemePrefs.exportPresetCode(this)
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("KTMOPS Theme", code))
            Toast.makeText(this, "Код темы скопирован в буфер", Toast.LENGTH_SHORT).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        presetRow.addView(makeActionBtn("Вставить код темы", false, colors, tfBold) {
            showImportPresetDialog(colors, tfReg, tfBold)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8f)
            }
        })
        themeCard.addView(presetRow)
        content.addView(themeCard)

        // 2. ЗАДНИЙ ФОН
        content.addView(sectionTitle("ЗАДНИЙ ФОН И ПЕРЕЛИВЫ", colors, tfBold))
        val bgCard = makeSectionCard(cfg, colors)

        bgCard.addView(subLabel("Фон приложения", colors, tfBold, topDp = 0f))
        bgCard.addView(makeSegmentedRow(BgMode.values().toList(), cfg.appBgMode, { it.title }, colors, tfReg, tfBold) { mode ->
            ThemePrefs.setAppBgMode(this, mode)
            applyAndRefreshWidget()
            rebuildUi()
        })

        bgCard.addView(subLabel("Фон виджета", colors, tfBold, topDp = 14f))
        bgCard.addView(makeSegmentedRow(BgMode.values().toList(), cfg.widgetBgMode, { it.title }, colors, tfReg, tfBold) { mode ->
            ThemePrefs.setWidgetBgMode(this, mode)
            applyAndRefreshWidget()
            rebuildUi()
        })

        val hasAppPhoto = ThemePrefs.hasFile(this, ThemePrefs.FILE_APP_BG)
        val hasWidgetPhoto = ThemePrefs.hasFile(this, ThemePrefs.FILE_WIDGET_BG)

        val appPhotoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12f), 0, 0)
        }
        appPhotoRow.addView(makeActionBtn(
            if (hasAppPhoto) "Сменить фото фона приложения" else "Фото на фон приложения",
            primary = cfg.appBgMode == BgMode.PHOTO,
            colors = colors,
            tfBold = tfBold
        ) { pickAppBg.launch("image/*") }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (hasAppPhoto) {
            appPhotoRow.addView(makeActionBtn("Убрать", false, colors, tfBold) {
                ThemePrefs.deleteFile(this, ThemePrefs.FILE_APP_BG)
                if (cfg.appBgMode == BgMode.PHOTO) ThemePrefs.setAppBgMode(this, BgMode.AURORA)
                rebuildUi()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(8f)
                }
            })
        }
        bgCard.addView(appPhotoRow)

        val widPhotoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8f), 0, 0)
        }
        widPhotoRow.addView(makeActionBtn(
            if (hasWidgetPhoto) "Сменить фото фона виджета" else "Фото на фон виджета",
            primary = cfg.widgetBgMode == BgMode.PHOTO,
            colors = colors,
            tfBold = tfBold
        ) { pickWidgetBg.launch("image/*") }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (hasWidgetPhoto) {
            widPhotoRow.addView(makeActionBtn("Убрать", false, colors, tfBold) {
                ThemePrefs.deleteFile(this, ThemePrefs.FILE_WIDGET_BG)
                if (cfg.widgetBgMode == BgMode.PHOTO) ThemePrefs.setWidgetBgMode(this, BgMode.AURORA)
                applyAndRefreshWidget()
                rebuildUi()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(8f)
                }
            })
        }
        bgCard.addView(widPhotoRow)

        bgCard.addView(subLabel("Цвета перелива / градиента (1 · 2 · 3)", colors, tfBold, topDp = 16f))
        bgCard.addView(makeAuroraColorPicker("Цвет 1", cfg.auroraColor1, colors, tfReg, tfBold) { hex ->
            ThemePrefs.setAuroraColor(this, 1, hex); applyAndRefreshWidget(); rebuildUi()
        })
        bgCard.addView(makeAuroraColorPicker("Цвет 2", cfg.auroraColor2, colors, tfReg, tfBold) { hex ->
            ThemePrefs.setAuroraColor(this, 2, hex); applyAndRefreshWidget(); rebuildUi()
        })
        bgCard.addView(makeAuroraColorPicker("Цвет 3", cfg.auroraColor3, colors, tfReg, tfBold) { hex ->
            ThemePrefs.setAuroraColor(this, 3, hex); applyAndRefreshWidget(); rebuildUi()
        })

        bgCard.addView(makeSliderRow("Яркость перелива / градиента", cfg.auroraIntensity, 15, 100, { "$it%" }, colors, tfBold, tfReg) { v ->
            ThemePrefs.setAuroraIntensity(this, v); bgView.applyConfig(ThemePrefs.load(this)); updateLivePreview()
        })
        bgCard.addView(makeSliderRow("Скорость перелива (приложение)", cfg.auroraSpeed, 15, 220, { "$it%" }, colors, tfBold, tfReg) { v ->
            ThemePrefs.setAuroraSpeed(this, v); bgView.applyConfig(ThemePrefs.load(this))
        })
        bgCard.addView(makeSliderRow("Угол градиента", cfg.gradientAngle, 0, 360, { "$it°" }, colors, tfBold, tfReg) { v ->
            ThemePrefs.setGradientAngle(this, v); bgView.applyConfig(ThemePrefs.load(this)); updateLivePreview()
        })
        bgCard.addView(makeSliderRow("Непрозрачность фона виджета", cfg.widgetBgAlpha, 0, 100, { "$it%" }, colors, tfBold, tfReg) { v ->
            ThemePrefs.setWidgetBgAlpha(this, v); updateLivePreview()
        })
        if (hasWidgetPhoto) {
            bgCard.addView(makeSliderRow("Затемнение фото виджета", cfg.widgetPhotoDim, 0, 90, { "$it%" }, colors, tfBold, tfReg) { v ->
                ThemePrefs.setWidgetPhotoDim(this, v); updateLivePreview()
            })
        }
        if (hasAppPhoto) {
            bgCard.addView(makeSliderRow("Затемнение фото приложения", cfg.appPhotoDim, 0, 90, { "$it%" }, colors, tfBold, tfReg) { v ->
                ThemePrefs.setAppPhotoDim(this, v); bgView.applyConfig(ThemePrefs.load(this))
            })
        }
        content.addView(bgCard)

        // 3. ЧАСТИЦЫ И НОВЫЙ ГОД
        content.addView(sectionTitle("ЧАСТИЦЫ И НОВОГОДНИЕ ЭФФЕКТЫ", colors, tfBold))
        val fxCard = makeSectionCard(cfg, colors)

        fxCard.addView(subLabel("Тип частиц", colors, tfBold, topDp = 0f))
        val pModes = ParticleMode.values().toList()
        fxCard.addView(makeSegmentedRow(pModes.subList(0, 4), cfg.particleMode, { it.title }, colors, tfReg, tfBold) { m ->
            ThemePrefs.setParticleMode(this, m); applyAndRefreshWidget(); rebuildUi()
        })
        fxCard.addView(makeSegmentedRow(pModes.subList(4, pModes.size), cfg.particleMode, { it.title }, colors, tfReg, tfBold) { m ->
            ThemePrefs.setParticleMode(this, m); applyAndRefreshWidget(); rebuildUi()
        }.apply { setPadding(0, dp(6f), 0, 0) })

        if (cfg.particleMode != ParticleMode.NONE) {
            fxCard.addView(makeSliderRow("Количество частиц", cfg.particleCount, 10, 130, { "$it" }, colors, tfBold, tfReg) { v ->
                ThemePrefs.setParticleCount(this, v); particleView.applyConfig(ThemePrefs.load(this)); updateLivePreview()
            })
            fxCard.addView(makeSliderRow("Скорость частиц", cfg.particleSpeed, 25, 220, { "$it%" }, colors, tfBold, tfReg) { v ->
                ThemePrefs.setParticleSpeed(this, v); particleView.applyConfig(ThemePrefs.load(this))
            })
            fxCard.addView(makeSliderRow("Размер частиц", cfg.particleSize, 50, 180, { "$it%" }, colors, tfBold, tfReg) { v ->
                ThemePrefs.setParticleSize(this, v); particleView.applyConfig(ThemePrefs.load(this)); updateLivePreview()
            })
        }

        fxCard.addView(makeToggleRow("Снежные сугробы на блоках в приложении", cfg.snowCapsApp, colors, tfReg) { checked ->
            ThemePrefs.setSnowCapsApp(this, checked); rebuildUi()
        })
        fxCard.addView(makeToggleRow("Снежная шапка сверху виджета", cfg.snowCapsWidget, colors, tfReg) { checked ->
            ThemePrefs.setSnowCapsWidget(this, checked); applyAndRefreshWidget()
        })
        fxCard.addView(makeToggleRow("Новогодняя гирлянда (приложение + виджет)", cfg.garlandEnabled, colors, tfReg) { checked ->
            ThemePrefs.setGarlandEnabled(this, checked); applyAndRefreshWidget()
        })
        content.addView(fxCard)

        // 4. ШРИФТЫ
        content.addView(sectionTitle("ШРИФТЫ И ТИПОГРАФИКА", colors, tfBold))
        val fontCard = makeSectionCard(cfg, colors)

        val fonts = AppFontId.values()
        for (r in 0 until 2) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                if (r > 0) setPadding(0, dp(6f), 0, 0)
            }
            for (c in 0 until 4) {
                val f = fonts[r * 4 + c]
                val selected = cfg.font == f
                val pill = TextView(this).apply {
                    text = f.title
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    setTextColor(if (selected) colors.textPrimary else colors.textSecondary)
                    typeface = ThemePrefs.resolveTypeface(this@SettingsActivity, f, bold = selected)
                    setPadding(dp(2f), dp(9f), dp(2f), dp(9f))
                    background = makeBoxDrawable(
                        10f,
                        if (selected) ThemePrefs.withAlpha(colors.accent, if (colors.isLight) 26 else 40) else colors.cardAlt,
                        if (selected) colors.accent else colors.border,
                        if (selected) 1.4f else 0.9f
                    )
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (c > 0) marginStart = dp(5f)
                    }
                    setOnClickListener {
                        if (f == AppFontId.CUSTOM && !ThemePrefs.hasCustomFont(this@SettingsActivity)) {
                            pickCustomFont.launch(arrayOf("*/*"))
                        } else {
                            ThemePrefs.setFont(this@SettingsActivity, f); applyAndRefreshWidget(); rebuildUi()
                        }
                    }
                }
                row.addView(pill)
            }
            fontCard.addView(row)
        }

        val hasCustomFont = ThemePrefs.hasCustomFont(this)
        val customFontRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10f), 0, 0)
        }
        customFontRow.addView(makeActionBtn(
            if (hasCustomFont) "Загрузить другой .ttf / .otf шрифт" else "Добавить свой шрифт (.ttf / .otf)",
            primary = false,
            colors = colors,
            tfBold = tfBold
        ) { pickCustomFont.launch(arrayOf("*/*")) }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (hasCustomFont) {
            customFontRow.addView(makeActionBtn("Удалить", false, colors, tfBold) {
                ThemePrefs.deleteFile(this, ThemePrefs.FILE_CUSTOM_FONT)
                if (cfg.font == AppFontId.CUSTOM) ThemePrefs.setFont(this, AppFontId.SANS)
                applyAndRefreshWidget(); rebuildUi()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(8f)
                }
            })
        }
        fontCard.addView(customFontRow)

        fontCard.addView(makeSliderRow("Размер текста виджета", (cfg.fontScale * 100).toInt(), 80, 125, { "$it%" }, colors, tfBold, tfReg) { v ->
            ThemePrefs.setFontScale(this, v / 100f); updateLivePreview()
        })
        fontCard.addView(makeSliderRow("Размер текста приложения", (cfg.appFontScale * 100).toInt(), 85, 120, { "$it%" }, colors, tfBold, tfReg) { v ->
            ThemePrefs.setAppFontScale(this, v / 100f)
        })
        content.addView(fontCard)

        // 5. ВИДЖЕТ, КАРТОЧКИ И УВЕДОМЛЕНИЯ
        content.addView(sectionTitle("ВИДЖЕТ, КАРТОЧКИ И УВЕДОМЛЕНИЯ", colors, tfBold))
        val geomCard = makeSectionCard(cfg, colors)

        geomCard.addView(subLabel("Стиль таймера на виджете", colors, tfBold, topDp = 0f))
        geomCard.addView(makeSegmentedRow(WidgetTimerStyle.values().toList(), cfg.timerStyle, { it.title }, colors, tfReg, tfBold) { st ->
            ThemePrefs.setTimerStyle(this, st); applyAndRefreshWidget(); rebuildUi()
        })

        geomCard.addView(subLabel("Плотность виджета", colors, tfBold, topDp = 14f))
        geomCard.addView(makeSegmentedRow(WidgetDensity.values().toList(), cfg.widgetDensity, { it.title }, colors, tfReg, tfBold) { d ->
            ThemePrefs.setWidgetDensity(this, d); applyAndRefreshWidget(); rebuildUi()
        })

        geomCard.addView(makeSliderRow("Скругление виджета", cfg.cornerRadiusDp, 0, 34, { "${it}dp" }, colors, tfBold, tfReg) { v ->
            ThemePrefs.setCornerRadius(this, v); updateLivePreview()
        })
        geomCard.addView(makeSliderRow("Скругление карточек приложения", cfg.cardRadiusDp, 6, 30, { "${it}dp" }, colors, tfBold, tfReg) { v ->
            ThemePrefs.setCardRadius(this, v)
        })
        geomCard.addView(makeSliderRow("Непрозрачность карточек приложения", cfg.cardAlpha, 30, 100, { "$it%" }, colors, tfBold, tfReg) { v ->
            ThemePrefs.setCardAlpha(this, v)
        })
        geomCard.addView(makeSliderRow("Толщина рамок", cfg.borderWidthDp, 0, 3, { "${it}dp" }, colors, tfBold, tfReg) { v ->
            ThemePrefs.setBorderWidth(this, v); updateLivePreview()
        })

        geomCard.addView(makeToggleRow("Пуш-уведомления о заменах в расписании", ThemePrefs.isNotifyChanges(this), colors, tfReg) { checked ->
            ThemePrefs.setNotifyChanges(this, checked)
            if (checked) ensureNotifPermission()
        })
        geomCard.addView(makeToggleRow("Напоминания до 1-й пары и конца перемены", ThemePrefs.isNotifyBells(this), colors, tfReg) { checked ->
            ThemePrefs.setNotifyBells(this, checked)
            if (checked) ensureNotifPermission()
        })
        geomCard.addView(makeToggleRow("Рамка вокруг виджета", cfg.showBorder, colors, tfReg) { checked ->
            ThemePrefs.setShowBorder(this, checked); applyAndRefreshWidget()
        })
        geomCard.addView(makeToggleRow("Показывать кабинеты в виджете", cfg.showRooms, colors, tfReg) { checked ->
            ThemePrefs.setShowRooms(this, checked); applyAndRefreshWidget()
        })
        geomCard.addView(makeToggleRow("Показывать пометки (сем / зач)", cfg.showNotes, colors, tfReg) { checked ->
            ThemePrefs.setShowNotes(this, checked); applyAndRefreshWidget()
        })
        geomCard.addView(makeToggleRow("Показывать ФИО прямо в списке пар", cfg.showTeacherHint, colors, tfReg) { checked ->
            ThemePrefs.setShowTeacherHint(this, checked)
        })
        geomCard.addView(makeToggleRow("Блок звонков и перемен на главном экране", cfg.showBellsCard, colors, tfReg) { checked ->
            ThemePrefs.setShowBellsCard(this, checked)
        })
        geomCard.addView(makeToggleRow("Плавные анимации интерфейса", cfg.animationsEnabled, colors, tfReg) { checked ->
            ThemePrefs.setAnimationsEnabled(this, checked)
            bgView.applyConfig(ThemePrefs.load(this))
            particleView.applyConfig(ThemePrefs.load(this))
        })
        if (cfg.animationsEnabled) {
            geomCard.addView(makeSliderRow("Скорость анимаций", cfg.animationSpeed, 40, 180, { "$it%" }, colors, tfBold, tfReg) { v ->
                ThemePrefs.setAnimationSpeed(this, v)
            })
        }
        content.addView(geomCard)

        // 6. ГРУППА, ИСТОЧНИК ДАННЫХ И АДМИНКА
        content.addView(sectionTitle("ГРУППА И ИСТОЧНИК ДАННЫХ", colors, tfBold))
        val dataCard = makeSectionCard(cfg, colors)

        dataCard.addView(subLabel("Название группы в шапке", colors, tfBold, topDp = 0f))
        val groupInput = makeInput(cfg.groupTitle, "РУ-1 / ТЭ-1", colors, tfReg)
        dataCard.addView(groupInput)

        dataCard.addView(subLabel("Ссылка на schedule.json", colors, tfBold, topDp = 12f))
        val urlInput = makeInput(cfg.jsonUrl, ScheduleEngine.DEFAULT_JSON_URL, colors, tfReg).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        dataCard.addView(urlInput)

        val quickRepoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8f), 0, 0)
        }
        quickRepoRow.addView(makeActionBtn("raw (быстрый)", false, colors, tfBold) {
            urlInput.setText(ScheduleEngine.DEFAULT_JSON_URL)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        quickRepoRow.addView(makeActionBtn("Pages", false, colors, tfBold) {
            urlInput.setText(ScheduleEngine.FALLBACK_JSON_URL)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8f)
            }
        })
        dataCard.addView(quickRepoRow)

        dataCard.addView(subLabel("OCR API ключ (для фото расписания)", colors, tfBold, topDp = 12f))
        val ocrKeyInput = makeInput(cfg.ocrApiKey, "helloworld", colors, tfReg)
        dataCard.addView(ocrKeyInput)

        dataCard.addView(makeActionBtn("Сохранить данные и синхронизировать", true, colors, tfBold) {
            val grp = groupInput.text.toString().trim()
            val url = urlInput.text.toString().trim()
            val ocrKey = ocrKeyInput.text.toString().trim()
            if (grp.isNotEmpty()) ThemePrefs.setGroupTitle(this, grp)
            if (url.startsWith("http://") || url.startsWith("https://")) {
                ThemePrefs.setJsonUrl(this, url)
            }
            ThemePrefs.setOcrApiKey(this, ocrKey)
            ScheduleWidgetProvider.fetchRemoteAsync(this) {
                runOnUiThread {
                    updateLivePreview()
                    Toast.makeText(this, "Сохранено и обновлено", Toast.LENGTH_SHORT).show()
                }
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12f)
            }
        })

        if (ScheduleOverrides.hasAnyOverrides(this)) {
            dataCard.addView(makeActionBtn("Сбросить правки расписания с фото", false, colors, tfBold) {
                ScheduleOverrides.clearAllOverrides(this)
                applyAndRefreshWidget()
                rebuildUi()
                Toast.makeText(this, "Правки очищены", Toast.LENGTH_SHORT).show()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8f)
                }
            })
        }

        dataCard.addView(makeActionBtn("Панель аналитики (Admin)", false, colors, tfBold) {
            val i = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("open_admin", true)
            }
            startActivity(i)
            finish()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8f)
            }
        })

        content.addView(dataCard)

        scrollContainer.addView(content)
        mainCol.addView(scrollContainer)

        updateLivePreview()
        scrollContainer.post { scrollContainer.scrollTo(0, scrollY) }
    }

    private fun showImportPresetDialog(colors: ThemeColors, tfReg: Typeface, tfBold: Typeface) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(18f), dp(18f), dp(18f))
            background = makeBoxDrawable(18f, colors.card, colors.border, 1f)
        }
        box.addView(TextView(this).apply {
            text = "Импорт темы"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(colors.textPrimary)
            typeface = tfBold
        })
        val input = makeInput("", "Вставь код KTMOPS:...", colors, tfReg).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10f)
            }
        }
        box.addView(input)

        val dialog = AlertDialog.Builder(this).setView(box).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        box.addView(makeActionBtn("Применить тему", true, colors, tfBold) {
            val ok = ThemePrefs.importPresetCode(this, input.text.toString())
            if (ok) {
                dialog.dismiss()
                applyAndRefreshWidget()
                rebuildUi()
                Toast.makeText(this, "Тема применена!", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Некорректный код темы", Toast.LENGTH_SHORT).show()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12f)
            }
        })
        dialog.show()
    }

    private fun sectionTitle(text: String, colors: ThemeColors, tfBold: Typeface): TextView {
        return TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(colors.textMuted)
            typeface = tfBold
            letterSpacing = 0.09f
            setPadding(dp(4f), dp(16f), 0, dp(7f))
        }
    }

    private fun subLabel(text: String, colors: ThemeColors, tfBold: Typeface, topDp: Float): TextView {
        return TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colors.textSecondary)
            typeface = tfBold
            setPadding(0, dp(topDp), 0, dp(8f))
        }
    }

    private fun makeSectionCard(cfg: UiConfig, colors: ThemeColors): LinearLayout {
        val alphaInt = ((cfg.cardAlpha / 100f) * 255f).toInt().coerceIn(55, 255)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
            background = makeBoxDrawable(18f, ThemePrefs.withAlpha(colors.card, alphaInt), colors.border, cfg.borderWidthDp.toFloat().coerceAtLeast(1f))
        }
    }

    private fun <T> makeSegmentedRow(
        items: List<T>,
        selected: T,
        labelOf: (T) -> String,
        colors: ThemeColors,
        tfReg: Typeface,
        tfBold: Typeface,
        onSelect: (T) -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        items.forEachIndexed { idx, item ->
            val isSel = item == selected
            val tv = TextView(this).apply {
                text = labelOf(item)
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(if (isSel) colors.textPrimary else colors.textSecondary)
                typeface = if (isSel) tfBold else tfReg
                setPadding(dp(3f), dp(9f), dp(3f), dp(9f))
                background = makeBoxDrawable(
                    10f,
                    if (isSel) ThemePrefs.withAlpha(colors.accent, if (colors.isLight) 26 else 40) else colors.cardAlt,
                    if (isSel) colors.accent else colors.border,
                    if (isSel) 1.4f else 0.9f
                )
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = dp(5f)
                }
                setOnClickListener { onSelect(item) }
            }
            row.addView(tv)
        }
        return row
    }

    private fun makeAuroraColorPicker(
        label: String,
        currentHex: String,
        colors: ThemeColors,
        tfReg: Typeface,
        tfBold: Typeface,
        onPick: (String) -> Unit
    ): LinearLayout {
        val quickColors = listOf("#38BDF8", "#6366F1", "#EC4899", "#10B981", "#F59E0B", "#EF4444", "#A855F7")
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4f), 0, dp(6f))
        }
        row.addView(TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colors.textSecondary)
            typeface = tfReg
            layoutParams = LinearLayout.LayoutParams(dp(54f), LinearLayout.LayoutParams.WRAP_CONTENT)
        })
        quickColors.forEachIndexed { idx, hex ->
            val sel = currentHex.equals(hex, ignoreCase = true)
            val wrap = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(30f), 1f).apply {
                    if (idx > 0) marginStart = dp(3f)
                }
                setOnClickListener { onPick(hex) }
            }
            wrap.addView(View(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.CENTER)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(ThemePrefs.parseColorSafe(hex))
                    setStroke(dp(if (sel) 2.2f else 0.8f), if (sel) colors.textPrimary else colors.border)
                }
            })
            row.addView(wrap)
        }
        return row
    }

    private fun makeHexRow(
        currentHex: String,
        hintText: String,
        colors: ThemeColors,
        tfReg: Typeface,
        tfBold: Typeface,
        onApply: (String) -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10f), 0, 0)
        }
        val input = makeInput(currentHex, hintText, colors, tfReg).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btn = makeActionBtn("OK", false, colors, tfBold) {
            val raw = input.text.toString().trim()
            val norm = if (raw.startsWith("#")) raw else "#$raw"
            if (Regex("^#[0-9A-Fa-f]{6}$").matches(norm)) {
                onApply(norm.uppercase())
            } else {
                Toast.makeText(this, "Формат HEX: #RRGGBB", Toast.LENGTH_SHORT).show()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8f)
            }
        }
        row.addView(input)
        row.addView(btn)
        return row
    }

    private fun makeInput(value: String, hint: String, colors: ThemeColors, tfReg: Typeface): EditText {
        return EditText(this).apply {
            setText(value)
            this.hint = hint
            setHintTextColor(colors.textMuted)
            setTextColor(colors.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = tfReg
            setSingleLine(true)
            setPadding(dp(11f), dp(9f), dp(11f), dp(9f))
            background = makeBoxDrawable(10f, colors.cardAlt, colors.border, 1f)
        }
    }

    private fun makeActionBtn(
        text: String,
        primary: Boolean,
        colors: ThemeColors,
        tfBold: Typeface,
        onClick: () -> Unit
    ): TextView {
        val fill = if (primary) colors.accent else colors.cardAlt
        val stroke = if (primary) colors.accent else colors.border
        val textCol = if (primary) {
            if (ThemePrefs.isDarkColor(colors.accent)) Color.WHITE else Color.parseColor("#111113")
        } else {
            colors.textPrimary
        }
        return TextView(this).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(textCol)
            typeface = tfBold
            setPadding(dp(13f), dp(10.5f), dp(13f), dp(10.5f))
            background = makeBoxDrawable(11f, fill, stroke, 1f)
            setOnClickListener { onClick() }
        }
    }

    private fun makeSliderRow(
        title: String,
        initial: Int,
        min: Int,
        max: Int,
        format: (Int) -> String,
        colors: ThemeColors,
        tfBold: Typeface,
        tfReg: Typeface,
        onChange: (Int) -> Unit
    ): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12f), 0, 0)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(colors.textSecondary)
            typeface = tfReg
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val valTv = TextView(this).apply {
            text = format(initial)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(colors.textPrimary)
            typeface = tfBold
            fontFeatureSettings = "tnum"
        }
        top.addView(valTv)

        val seek = SeekBar(this).apply {
            this.max = (max - min).coerceAtLeast(1)
            progress = (initial - min).coerceIn(0, this.max)
            setPadding(dp(4f), dp(5f), dp(4f), dp(2f))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = min + p
                    valTv.text = format(v)
                    if (fromUser) onChange(v)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    ScheduleWidgetProvider.renderAllForContext(this@SettingsActivity)
                }
            })
        }

        box.addView(top)
        box.addView(seek)
        return box
    }

    private fun makeToggleRow(
        title: String,
        checked: Boolean,
        colors: ThemeColors,
        tfReg: Typeface,
        onToggle: (Boolean) -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10f), 0, dp(2f))
        }
        row.addView(TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(colors.textPrimary)
            typeface = tfReg
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        row.addView(Switch(this).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
        })
        return row
    }

    private fun dp(v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

    private fun dpF(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    private fun makeBoxDrawable(radiusDp: Float, fill: Int, stroke: Int, strokeDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpF(radiusDp)
            setColor(fill)
            if (strokeDp > 0f) setStroke(dp(strokeDp).coerceAtLeast(1), stroke)
        }
    }
}
