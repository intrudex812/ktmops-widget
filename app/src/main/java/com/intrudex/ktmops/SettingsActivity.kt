package com.intrudex.ktmops

import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

class SettingsActivity : AppCompatActivity() {

    private lateinit var rootLayout: LinearLayout
    private lateinit var previewImage: ImageView
    private lateinit var scrollContainer: ScrollView

    private val pickSchedulePhoto = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val ok = ThemePrefs.saveImageFromUri(this, uri, ThemePrefs.FILE_SCHEDULE_PHOTO, maxDim = 2400)
            Toast.makeText(
                this,
                if (ok) "Фото расписания загружено" else "Ошибка чтения файла",
                Toast.LENGTH_SHORT
            ).show()
            rebuildUi()
        }
    }

    private val pickWidgetBg = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val ok = ThemePrefs.saveImageFromUri(this, uri, ThemePrefs.FILE_WIDGET_BG, maxDim = 1280)
            if (ok) {
                Toast.makeText(this, "Фон виджета обновлён", Toast.LENGTH_SHORT).show()
                applyAndRefreshWidget()
                rebuildUi()
            } else {
                Toast.makeText(this, "Ошибка чтения файла", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        setContentView(rootLayout)
        rebuildUi()
    }

    override fun onPause() {
        super.onPause()
        ScheduleWidgetProvider.renderAllForContext(this)
    }

    private fun applyAndRefreshWidget() {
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
        val tfReg = ThemePrefs.resolveTypeface(cfg.font, bold = false)
        val tfBold = ThemePrefs.resolveTypeface(cfg.font, bold = true)

        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = colors.isLight
            isAppearanceLightNavigationBars = colors.isLight
        }

        rootLayout.setBackgroundColor(colors.bg)
        rootLayout.removeAllViews()

        // === ВЕРХНЯЯ ПАНЕЛЬ НАСТРОЕК ===
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(12f), dp(16f), dp(10f))
        }
        ViewCompat.setOnApplyWindowInsetsListener(topBar) { v, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
            v.setPadding(dp(16f), top + dp(10f), dp(16f), dp(10f))
            insets
        }

        val backBtn = TextView(this).apply {
            text = "← Назад"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(colors.accent)
            typeface = tfBold
            setPadding(dp(2f), dp(6f), dp(10f), dp(6f))
            setOnClickListener { finish() }
        }

        val titleTv = TextView(this).apply {
            text = "Кастомизация"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(colors.textPrimary)
            typeface = tfBold
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val resetBtn = TextView(this).apply {
            text = "Сброс"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(colors.textSecondary)
            typeface = tfBold
            setPadding(dp(10f), dp(6f), dp(2f), dp(6f))
            setOnClickListener {
                ThemePrefs.reset(this@SettingsActivity)
                Toast.makeText(this@SettingsActivity, "Настройки сброшены", Toast.LENGTH_SHORT).show()
                applyAndRefreshWidget()
                rebuildUi()
            }
        }

        topBar.addView(backBtn)
        topBar.addView(titleTv)
        topBar.addView(resetBtn)
        rootLayout.addView(topBar)

        // === ЗАКРЕПЛЁННЫЙ ЖИВОЙ ПРЕДПРОСМОТР ВИДЖЕТА ===
        val previewHolder = FrameLayout(this).apply {
            setPadding(dp(16f), dp(10f), dp(16f), dp(12f))
            setBackgroundColor(colors.cardAlt)
        }

        previewImage = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                dp(156f)
            )
        }
        previewHolder.addView(previewImage)
        rootLayout.addView(previewHolder)
        rootLayout.addView(View(this).apply {
            setBackgroundColor(colors.border)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1f))
        })

        // === ПРОКРУЧИВАЕМЫЕ НАСТРОЙКИ ===
        scrollContainer = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        ViewCompat.setOnApplyWindowInsetsListener(scrollContainer) { v, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            v.setPadding(0, 0, 0, bottom)
            insets
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(14f), dp(16f), dp(30f))
        }

        // --- 1. ФОТО РАСПИСАНИЯ ---
        content.addView(sectionHeader("ФОТО РАСПИСАНИЯ", colors, tfBold))
        val photoCard = makeSectionCard(colors)
        photoCard.addView(TextView(this).apply {
            text = "Если расписание с сайта не совпадает с реальным — загрузи фото, и оно будет открываться в 1 нажатие с главного экрана."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(colors.textSecondary)
            typeface = tfReg
            setPadding(0, 0, 0, dp(12f))
        })

        val hasSchedPhoto = ThemePrefs.hasImage(this, ThemePrefs.FILE_SCHEDULE_PHOTO)
        val photoRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        photoRow.addView(makeActionButton(
            if (hasSchedPhoto) "Заменить фото" else "Загрузить фото расписания",
            primary = true,
            colors = colors,
            tfBold = tfBold
        ) {
            pickSchedulePhoto.launch("image/*")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        if (hasSchedPhoto) {
            photoRow.addView(makeActionButton("Удалить", primary = false, colors = colors, tfBold = tfBold) {
                ThemePrefs.deleteImage(this, ThemePrefs.FILE_SCHEDULE_PHOTO)
                Toast.makeText(this, "Фото расписания удалено", Toast.LENGTH_SHORT).show()
                rebuildUi()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(8f)
                }
            })
        }
        photoCard.addView(photoRow)
        content.addView(photoCard)

        // --- 2. ТЕМА И ЦВЕТ АКЦЕНТА ---
        content.addView(sectionHeader("ТЕМА ОФОРМЛЕНИЯ", colors, tfBold))
        val themeCard = makeSectionCard(colors)

        val themes = AppThemeId.values()
        for (rowIdx in 0 until 2) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                if (rowIdx > 0) setPadding(0, dp(8f), 0, 0)
            }
            for (colIdx in 0 until 3) {
                val t = themes[rowIdx * 3 + colIdx]
                val selected = cfg.theme == t
                val tColors = ThemePrefs.colorsFor(cfg.copy(theme = t))

                val chip = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
                    background = makeBoxDrawable(
                        11f,
                        if (selected) ThemePrefs.withAlpha(colors.accent, if (colors.isLight) 24 else 36) else colors.cardAlt,
                        if (selected) colors.accent else colors.border,
                        if (selected) 1.4f else 0.9f
                    )
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (colIdx > 0) marginStart = dp(7f)
                    }
                    setOnClickListener {
                        ThemePrefs.setTheme(this@SettingsActivity, t)
                        applyAndRefreshWidget()
                        rebuildUi()
                    }
                }

                val previewDot = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(13f), dp(13f)).apply {
                        marginEnd = dp(7f)
                    }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(tColors.bg)
                        setStroke(dp(1.2f), tColors.border)
                    }
                }

                val lbl = TextView(this).apply {
                    text = t.title
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(if (selected) colors.textPrimary else colors.textSecondary)
                    typeface = if (selected) tfBold else tfReg
                    maxLines = 1
                }

                chip.addView(previewDot)
                chip.addView(lbl)
                row.addView(chip)
            }
            themeCard.addView(row)
        }

        // Выбор акцентного цвета
        themeCard.addView(TextView(this).apply {
            text = "Акцентный цвет"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colors.textSecondary)
            typeface = tfBold
            setPadding(0, dp(16f), 0, dp(9f))
        })

        val swatchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        ThemePrefs.accentPresets.forEachIndexed { idx, (hex, _) ->
            val colInt = ThemePrefs.parseColorSafe(hex)
            val isSelected = cfg.accentHex.equals(hex, ignoreCase = true)
            val wrap = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(36f), 1f).apply {
                    if (idx > 0) marginStart = dp(5f)
                }
                setOnClickListener {
                    ThemePrefs.setAccentHex(this@SettingsActivity, hex)
                    applyAndRefreshWidget()
                    rebuildUi()
                }
            }
            val circle = View(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(28f), dp(28f), Gravity.CENTER)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(colInt)
                    if (isSelected) {
                        setStroke(dp(2.5f), colors.textPrimary)
                    } else {
                        setStroke(dp(1f), colors.border)
                    }
                }
            }
            wrap.addView(circle)
            swatchRow.addView(wrap)
        }
        themeCard.addView(swatchRow)

        // Свой HEX-цвет
        val hexRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12f), 0, 0)
        }
        val hexInput = EditText(this).apply {
            setText(cfg.accentHex)
            hint = "#FF5A1F"
            setHintTextColor(colors.textMuted)
            setTextColor(colors.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = tfReg
            setSingleLine(true)
            setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
            background = makeBoxDrawable(10f, colors.cardAlt, colors.border, 1f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val hexApplyBtn = makeActionButton("Применить HEX", primary = false, colors = colors, tfBold = tfBold) {
            val raw = hexInput.text.toString().trim()
            val normalized = if (raw.startsWith("#")) raw else "#$raw"
            if (Regex("^#[0-9A-Fa-f]{6}$").matches(normalized)) {
                ThemePrefs.setAccentHex(this, normalized.uppercase())
                applyAndRefreshWidget()
                rebuildUi()
            } else {
                Toast.makeText(this, "Формат HEX: #RRGGBB (например #FF5A1F)", Toast.LENGTH_SHORT).show()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(8f)
            }
        }
        hexRow.addView(hexInput)
        hexRow.addView(hexApplyBtn)
        themeCard.addView(hexRow)
        content.addView(themeCard)

        // --- 3. ФОН ВИДЖЕТА ---
        content.addView(sectionHeader("ФОН ВИДЖЕТА", colors, tfBold))
        val bgCard = makeSectionCard(colors)
        val hasWidgetBg = ThemePrefs.hasImage(this, ThemePrefs.FILE_WIDGET_BG)

        val bgBtnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bgBtnRow.addView(makeActionButton(
            if (hasWidgetBg) "Сменить фото фона" else "Выбрать фото для фона",
            primary = true,
            colors = colors,
            tfBold = tfBold
        ) {
            pickWidgetBg.launch("image/*")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (hasWidgetBg) {
            bgBtnRow.addView(makeActionButton("Убрать", primary = false, colors = colors, tfBold = tfBold) {
                ThemePrefs.deleteImage(this, ThemePrefs.FILE_WIDGET_BG)
                applyAndRefreshWidget()
                rebuildUi()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(8f)
                }
            })
        }
        bgCard.addView(bgBtnRow)

        bgCard.addView(makeSliderRow(
            title = "Непрозрачность фона",
            initial = cfg.widgetBgAlpha,
            min = 0,
            max = 100,
            format = { "$it%" },
            colors = colors,
            tfBold = tfBold,
            tfReg = tfReg
        ) { value ->
            ThemePrefs.setWidgetBgAlpha(this, value)
            updateLivePreview()
        })

        if (hasWidgetBg) {
            bgCard.addView(makeSliderRow(
                title = "Затемнение фото (читаемость)",
                initial = cfg.widgetPhotoDim,
                min = 0,
                max = 90,
                format = { "$it%" },
                colors = colors,
                tfBold = tfBold,
                tfReg = tfReg
            ) { value ->
                ThemePrefs.setWidgetPhotoDim(this, value)
                updateLivePreview()
            })
        }
        content.addView(bgCard)

        // --- 4. ШРИФТЫ И СТИЛЬ ВИДЖЕТА ---
        content.addView(sectionHeader("ШРИФТ И ВНЕШНИЙ ВИД", colors, tfBold))
        val styleCard = makeSectionCard(colors)

        styleCard.addView(TextView(this).apply {
            text = "Шрифт"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colors.textSecondary)
            typeface = tfBold
            setPadding(0, 0, 0, dp(8f))
        })

        val fontRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        AppFontId.values().forEachIndexed { idx, f ->
            val selected = cfg.font == f
            val pill = TextView(this).apply {
                text = f.title
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(if (selected) colors.textPrimary else colors.textSecondary)
                typeface = ThemePrefs.resolveTypeface(f, bold = selected)
                setPadding(dp(4f), dp(9f), dp(4f), dp(9f))
                background = makeBoxDrawable(
                    10f,
                    if (selected) ThemePrefs.withAlpha(colors.accent, if (colors.isLight) 24 else 36) else colors.cardAlt,
                    if (selected) colors.accent else colors.border,
                    if (selected) 1.3f else 0.9f
                )
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = dp(6f)
                }
                setOnClickListener {
                    ThemePrefs.setFont(this@SettingsActivity, f)
                    applyAndRefreshWidget()
                    rebuildUi()
                }
            }
            fontRow.addView(pill)
        }
        styleCard.addView(fontRow)

        styleCard.addView(TextView(this).apply {
            text = "Стиль таймера в виджете"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colors.textSecondary)
            typeface = tfBold
            setPadding(0, dp(15f), 0, dp(8f))
        })

        val timerRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        WidgetTimerStyle.values().forEachIndexed { idx, st ->
            val selected = cfg.timerStyle == st
            val pill = TextView(this).apply {
                text = st.title
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(if (selected) colors.textPrimary else colors.textSecondary)
                typeface = if (selected) tfBold else tfReg
                setPadding(dp(4f), dp(9f), dp(4f), dp(9f))
                background = makeBoxDrawable(
                    10f,
                    if (selected) ThemePrefs.withAlpha(colors.accent, if (colors.isLight) 24 else 36) else colors.cardAlt,
                    if (selected) colors.accent else colors.border,
                    if (selected) 1.3f else 0.9f
                )
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = dp(6f)
                }
                setOnClickListener {
                    ThemePrefs.setTimerStyle(this@SettingsActivity, st)
                    applyAndRefreshWidget()
                    rebuildUi()
                }
            }
            timerRow.addView(pill)
        }
        styleCard.addView(timerRow)

        styleCard.addView(makeSliderRow(
            title = "Размер текста виджета",
            initial = (cfg.fontScale * 100).toInt(),
            min = 85,
            max = 120,
            format = { "$it%" },
            colors = colors,
            tfBold = tfBold,
            tfReg = tfReg
        ) { value ->
            ThemePrefs.setFontScale(this, value / 100f)
            updateLivePreview()
        })

        styleCard.addView(makeSliderRow(
            title = "Скругление углов виджета",
            initial = cfg.cornerRadiusDp,
            min = 0,
            max = 32,
            format = { "${it}dp" },
            colors = colors,
            tfBold = tfBold,
            tfReg = tfReg
        ) { value ->
            ThemePrefs.setCornerRadius(this, value)
            updateLivePreview()
        })

        styleCard.addView(makeToggleRow("Тонкая рамка виджета", cfg.showBorder, colors, tfReg) { checked ->
            ThemePrefs.setShowBorder(this, checked)
            applyAndRefreshWidget()
        })
        styleCard.addView(makeToggleRow("Показывать кабинеты", cfg.showRooms, colors, tfReg) { checked ->
            ThemePrefs.setShowRooms(this, checked)
            applyAndRefreshWidget()
        })
        styleCard.addView(makeToggleRow("Показывать пометки (сем / зач)", cfg.showNotes, colors, tfReg) { checked ->
            ThemePrefs.setShowNotes(this, checked)
            applyAndRefreshWidget()
        })

        content.addView(styleCard)

        // --- 5. ИСТОЧНИК РАСПИСАНИЯ (JSON URL) ---
        content.addView(sectionHeader("ИСТОЧНИК ДАННЫХ", colors, tfBold))
        val sourceCard = makeSectionCard(colors)
        sourceCard.addView(TextView(this).apply {
            text = "Ссылка на schedule.json (можно переключить на другой репозиторий):"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colors.textSecondary)
            typeface = tfReg
            setPadding(0, 0, 0, dp(8f))
        })

        val urlInput = EditText(this).apply {
            setText(cfg.jsonUrl)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(colors.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = tfReg
            setSingleLine(true)
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = makeBoxDrawable(10f, colors.cardAlt, colors.border, 1f)
        }
        sourceCard.addView(urlInput)

        val saveUrlBtn = makeActionButton("Сохранить ссылку и обновить", primary = false, colors = colors, tfBold = tfBold) {
            val v = urlInput.text.toString().trim()
            if (v.startsWith("http://") || v.startsWith("https://")) {
                ThemePrefs.setJsonUrl(this, v)
                ScheduleWidgetProvider.fetchRemoteAsync(this)
                Toast.makeText(this, "Источник сохранён, загружаем расписание...", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Ссылка должна начинаться с https://", Toast.LENGTH_SHORT).show()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10f)
            }
        }
        sourceCard.addView(saveUrlBtn)
        content.addView(sourceCard)

        scrollContainer.addView(content)
        rootLayout.addView(scrollContainer)

        updateLivePreview()
        scrollContainer.post { scrollContainer.scrollTo(0, scrollY) }
    }

    private fun sectionHeader(text: String, colors: ThemeColors, tfBold: Typeface): TextView {
        return TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(colors.textMuted)
            typeface = tfBold
            letterSpacing = 0.09f
            setPadding(dp(4f), dp(14f), 0, dp(7f))
        }
    }

    private fun makeSectionCard(colors: ThemeColors): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
            background = makeBoxDrawable(16f, colors.card, colors.border, 1f)
        }
    }

    private fun makeActionButton(
        text: String,
        primary: Boolean,
        colors: ThemeColors,
        tfBold: Typeface,
        onClick: () -> Unit
    ): TextView {
        val fill = if (primary) colors.accent else colors.cardAlt
        val stroke = if (primary) colors.accent else colors.border
        val textColor = if (primary) {
            if (ThemePrefs.isDarkColor(colors.accent)) Color.WHITE else Color.parseColor("#111113")
        } else {
            colors.textPrimary
        }
        return TextView(this).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(textColor)
            typeface = tfBold
            setPadding(dp(14f), dp(11f), dp(14f), dp(11f))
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
            setPadding(0, dp(14f), 0, 0)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(colors.textSecondary)
            typeface = tfReg
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val valTv = TextView(this).apply {
            text = format(initial)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(colors.textPrimary)
            typeface = tfBold
            fontFeatureSettings = "tnum"
        }
        top.addView(titleTv)
        top.addView(valTv)

        val seek = SeekBar(this).apply {
            this.max = (max - min).coerceAtLeast(1)
            progress = (initial - min).coerceIn(0, this.max)
            setPadding(dp(4f), dp(6f), dp(4f), dp(2f))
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
        val label = TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(colors.textPrimary)
            typeface = tfReg
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val sw = Switch(this).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
        }
        row.addView(label)
        row.addView(sw)
        return row
    }

    private fun dp(v: Float): Int {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
    }

    private fun dpF(v: Float): Float {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
    }

    private fun makeBoxDrawable(radiusDp: Float, fill: Int, stroke: Int, strokeDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpF(radiusDp)
            setColor(fill)
            if (strokeDp > 0f) setStroke(dp(strokeDp).coerceAtLeast(1), stroke)
        }
    }
}
