package com.intrudex.ktmops

import android.content.Context
import android.graphics.*
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

enum class AppThemeId(
    val title: String,
    val defaultAccent: String,
    val defaultAurora1: String,
    val defaultAurora2: String,
    val defaultAurora3: String
) {
    OBSIDIAN("Обсидиан", "#FF5A1F", "#FF5A1F", "#6366F1", "#EC4899"),
    AMOLED("AMOLED", "#38BDF8", "#38BDF8", "#818CF8", "#0EA5E9"),
    PAPER("Светлая", "#2563EB", "#60A5FA", "#A78BFA", "#34D399"),
    WINTER_FROST("Мороз", "#0284C7", "#38BDF8", "#BAE6FD", "#818CF8"),
    NEW_YEAR("Новый год", "#F59E0B", "#10B981", "#EF4444", "#F59E0B"),
    CYBERPUNK("Неон", "#22D3EE", "#22D3EE", "#E879F9", "#6366F1"),
    SUNSET("Закат", "#FB7185", "#F97316", "#EC4899", "#A855F7"),
    SAKURA("Сакура", "#F472B6", "#F472B6", "#C084FC", "#FB7185"),
    OCEAN("Океан", "#2DD4BF", "#06B6D4", "#3B82F6", "#14B8A6"),
    MATCHA("Матча", "#15803D", "#4ADE80", "#A3E635", "#2DD4BF"),
    MATRIX("Терминал", "#22C55E", "#22C55E", "#10B981", "#16A34A"),
    ESPRESSO("Эспрессо", "#D97706", "#D97706", "#92400E", "#F59E0B")
}

enum class BgMode(val title: String) {
    SOLID("Однотонный"),
    AURORA("Перелив"),
    GRADIENT("Градиент"),
    PHOTO("Фото")
}

enum class ParticleMode(val title: String) {
    NONE("Выкл"),
    SNOW("Снег"),
    STARS("Звёзды"),
    CONFETTI("Конфетти"),
    SAKURA("Лепестки"),
    RAIN("Дождь"),
    FIREFLIES("Искры")
}

enum class AppFontId(val title: String) {
    SANS("Sans"),
    LIGHT("Тонкий"),
    CONDENSED("Compact"),
    MONO("Mono"),
    SERIF("Serif"),
    CASUAL("Мягкий"),
    CURSIVE("Рукопись"),
    CUSTOM("Свой TTF")
}

enum class WidgetTimerStyle(val title: String) {
    BAR("Полоса"),
    RING("Кольцо"),
    PILL("Капсула"),
    MINIMAL("Текст")
}

enum class WidgetDensity(val title: String) {
    COMPACT("Компакт"),
    NORMAL("Стандарт"),
    SPACIOUS("Свободно")
}

data class ThemeColors(
    val isLight: Boolean,
    val bg: Int,
    val card: Int,
    val cardAlt: Int,
    val border: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textMuted: Int,
    val accent: Int,
    val success: Int,
    val warning: Int
)

data class UiConfig(
    val theme: AppThemeId,
    val accentHex: String,
    val appBgMode: BgMode,
    val widgetBgMode: BgMode,
    val auroraColor1: String,
    val auroraColor2: String,
    val auroraColor3: String,
    val auroraSpeed: Int,
    val auroraIntensity: Int,
    val gradientAngle: Int,
    val font: AppFontId,
    val fontScale: Float,
    val appFontScale: Float,
    val timerStyle: WidgetTimerStyle,
    val widgetDensity: WidgetDensity,
    val cornerRadiusDp: Int,
    val cardRadiusDp: Int,
    val cardAlpha: Int,
    val widgetBgAlpha: Int,
    val widgetPhotoDim: Int,
    val appPhotoDim: Int,
    val borderWidthDp: Int,
    val showBorder: Boolean,
    val showRooms: Boolean,
    val showNotes: Boolean,
    val showTeacherHint: Boolean,
    val showBellsCard: Boolean,
    val particleMode: ParticleMode,
    val particleCount: Int,
    val particleSpeed: Int,
    val particleSize: Int,
    val snowCapsApp: Boolean,
    val snowCapsWidget: Boolean,
    val garlandEnabled: Boolean,
    val animationsEnabled: Boolean,
    val animationSpeed: Int,
    val groupTitle: String,
    val jsonUrl: String,
    val ocrApiKey: String
)

object ThemePrefs {
    private const val PREFS_NAME = "ktmops_customization_v2"

    const val FILE_SCHEDULE_PHOTO = "schedule_photo.jpg"
    const val FILE_WIDGET_BG = "widget_bg.jpg"
    const val FILE_APP_BG = "app_bg.jpg"
    const val FILE_CUSTOM_FONT = "custom_font.ttf"

    private const val K_THEME = "theme"
    private const val K_ACCENT = "accent_hex"
    private const val K_APP_BG_MODE = "app_bg_mode"
    private const val K_WIDGET_BG_MODE = "widget_bg_mode"
    private const val K_AURORA_1 = "aurora_1"
    private const val K_AURORA_2 = "aurora_2"
    private const val K_AURORA_3 = "aurora_3"
    private const val K_AURORA_SPEED = "aurora_speed"
    private const val K_AURORA_INTENSITY = "aurora_intensity"
    private const val K_GRADIENT_ANGLE = "gradient_angle"
    private const val K_FONT = "font"
    private const val K_FONT_SCALE = "font_scale"
    private const val K_APP_FONT_SCALE = "app_font_scale"
    private const val K_TIMER_STYLE = "timer_style"
    private const val K_WIDGET_DENSITY = "widget_density"
    private const val K_RADIUS = "corner_radius_dp"
    private const val K_CARD_RADIUS = "card_radius_dp"
    private const val K_CARD_ALPHA = "card_alpha"
    private const val K_BG_ALPHA = "widget_bg_alpha"
    private const val K_PHOTO_DIM = "widget_photo_dim"
    private const val K_APP_PHOTO_DIM = "app_photo_dim"
    private const val K_BORDER_W = "border_width_dp"
    private const val K_BORDER = "show_border"
    private const val K_ROOMS = "show_rooms"
    private const val K_NOTES = "show_notes"
    private const val K_TEACHER_HINT = "show_teacher_hint"
    private const val K_BELLS_CARD = "show_bells_card"
    private const val K_PARTICLE_MODE = "particle_mode"
    private const val K_PARTICLE_COUNT = "particle_count"
    private const val K_PARTICLE_SPEED = "particle_speed"
    private const val K_PARTICLE_SIZE = "particle_size"
    private const val K_SNOW_APP = "snow_caps_app"
    private const val K_SNOW_WIDGET = "snow_caps_widget"
    private const val K_GARLAND = "garland_enabled"
    private const val K_ANIMS = "animations_enabled"
    private const val K_ANIM_SPEED = "animation_speed"
    private const val K_GROUP_TITLE = "group_title"
    private const val K_JSON_URL = "custom_json_url"
    private const val K_OCR_KEY = "ocr_api_key"

    private const val K_INSTALL_ID = "install_id"
    private const val K_CHAT_NICK = "chat_nick"
    private const val K_ADMIN_KEY = "admin_key"
    private const val K_LAST_PING = "last_ping_ms"
    private const val K_NOTIFY_CHANGES = "notify_changes"
    private const val K_NOTIFY_BELLS = "notify_bells"
    private const val K_LAST_CHANGES_HASH = "last_changes_hash"

    val accentPresets = listOf(
        "#FF5A1F" to "Оранж",
        "#38BDF8" to "Голубой",
        "#22D3EE" to "Циан",
        "#6366F1" to "Индиго",
        "#A855F7" to "Фиолет",
        "#EC4899" to "Розовый",
        "#EF4444" to "Красный",
        "#F59E0B" to "Золото",
        "#22C55E" to "Зелёный",
        "#2DD4BF" to "Мята",
        "#A3E635" to "Лайм",
        "#F4F4F5" to "Моно"
    )

    @Volatile
    private var cachedCustomTypeface: Typeface? = null
    @Volatile
    private var cachedFontTimestamp: Long = -1L

    fun load(context: Context): UiConfig {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val theme = runCatching {
            AppThemeId.valueOf(p.getString(K_THEME, AppThemeId.NEW_YEAR.name) ?: AppThemeId.NEW_YEAR.name)
        }.getOrDefault(AppThemeId.NEW_YEAR)

        val appBg = runCatching {
            BgMode.valueOf(p.getString(K_APP_BG_MODE, BgMode.AURORA.name) ?: BgMode.AURORA.name)
        }.getOrDefault(BgMode.AURORA)

        val widgetBg = runCatching {
            BgMode.valueOf(p.getString(K_WIDGET_BG_MODE, BgMode.AURORA.name) ?: BgMode.AURORA.name)
        }.getOrDefault(BgMode.AURORA)

        val font = runCatching {
            AppFontId.valueOf(p.getString(K_FONT, AppFontId.SANS.name) ?: AppFontId.SANS.name)
        }.getOrDefault(AppFontId.SANS)

        val timer = runCatching {
            WidgetTimerStyle.valueOf(p.getString(K_TIMER_STYLE, WidgetTimerStyle.RING.name) ?: WidgetTimerStyle.RING.name)
        }.getOrDefault(WidgetTimerStyle.RING)

        val density = runCatching {
            WidgetDensity.valueOf(p.getString(K_WIDGET_DENSITY, WidgetDensity.NORMAL.name) ?: WidgetDensity.NORMAL.name)
        }.getOrDefault(WidgetDensity.NORMAL)

        val particles = runCatching {
            ParticleMode.valueOf(p.getString(K_PARTICLE_MODE, ParticleMode.SNOW.name) ?: ParticleMode.SNOW.name)
        }.getOrDefault(ParticleMode.SNOW)

        return UiConfig(
            theme = theme,
            accentHex = p.getString(K_ACCENT, theme.defaultAccent) ?: theme.defaultAccent,
            appBgMode = appBg,
            widgetBgMode = widgetBg,
            auroraColor1 = p.getString(K_AURORA_1, theme.defaultAurora1) ?: theme.defaultAurora1,
            auroraColor2 = p.getString(K_AURORA_2, theme.defaultAurora2) ?: theme.defaultAurora2,
            auroraColor3 = p.getString(K_AURORA_3, theme.defaultAurora3) ?: theme.defaultAurora3,
            auroraSpeed = p.getInt(K_AURORA_SPEED, 100).coerceIn(15, 220),
            auroraIntensity = p.getInt(K_AURORA_INTENSITY, 72).coerceIn(15, 100),
            gradientAngle = p.getInt(K_GRADIENT_ANGLE, 135).coerceIn(0, 360),
            font = font,
            fontScale = p.getFloat(K_FONT_SCALE, 1.0f).coerceIn(0.80f, 1.25f),
            appFontScale = p.getFloat(K_APP_FONT_SCALE, 1.0f).coerceIn(0.85f, 1.20f),
            timerStyle = timer,
            widgetDensity = density,
            cornerRadiusDp = p.getInt(K_RADIUS, 22).coerceIn(0, 34),
            cardRadiusDp = p.getInt(K_CARD_RADIUS, 20).coerceIn(6, 30),
            cardAlpha = p.getInt(K_CARD_ALPHA, 82).coerceIn(30, 100),
            widgetBgAlpha = p.getInt(K_BG_ALPHA, 95).coerceIn(0, 100),
            widgetPhotoDim = p.getInt(K_PHOTO_DIM, 52).coerceIn(0, 90),
            appPhotoDim = p.getInt(K_APP_PHOTO_DIM, 55).coerceIn(0, 90),
            borderWidthDp = p.getInt(K_BORDER_W, 1).coerceIn(0, 3),
            showBorder = p.getBoolean(K_BORDER, true),
            showRooms = p.getBoolean(K_ROOMS, true),
            showNotes = p.getBoolean(K_NOTES, true),
            showTeacherHint = p.getBoolean(K_TEACHER_HINT, true),
            showBellsCard = p.getBoolean(K_BELLS_CARD, true),
            particleMode = particles,
            particleCount = p.getInt(K_PARTICLE_COUNT, 48).coerceIn(10, 130),
            particleSpeed = p.getInt(K_PARTICLE_SPEED, 95).coerceIn(25, 220),
            particleSize = p.getInt(K_PARTICLE_SIZE, 100).coerceIn(50, 180),
            snowCapsApp = p.getBoolean(K_SNOW_APP, true),
            snowCapsWidget = p.getBoolean(K_SNOW_WIDGET, true),
            garlandEnabled = p.getBoolean(K_GARLAND, false),
            animationsEnabled = p.getBoolean(K_ANIMS, true),
            animationSpeed = p.getInt(K_ANIM_SPEED, 100).coerceIn(40, 180),
            groupTitle = p.getString(K_GROUP_TITLE, "РУ-1 / ТЭ-1")?.takeIf { it.isNotBlank() } ?: "РУ-1 / ТЭ-1",
            jsonUrl = p.getString(K_JSON_URL, ScheduleEngine.DEFAULT_JSON_URL)
                ?.takeIf { it.startsWith("http") }
                ?: ScheduleEngine.DEFAULT_JSON_URL,
            ocrApiKey = p.getString(K_OCR_KEY, "helloworld") ?: "helloworld"
        )
    }

    fun update(context: Context, block: (android.content.SharedPreferences.Editor) -> Unit) {
        val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        block(editor)
        editor.apply()
    }

    fun applyThemePreset(context: Context, theme: AppThemeId) = update(context) {
        it.putString(K_THEME, theme.name)
        it.putString(K_ACCENT, theme.defaultAccent)
        it.putString(K_AURORA_1, theme.defaultAurora1)
        it.putString(K_AURORA_2, theme.defaultAurora2)
        it.putString(K_AURORA_3, theme.defaultAurora3)
        if (theme == AppThemeId.NEW_YEAR || theme == AppThemeId.WINTER_FROST) {
            it.putString(K_PARTICLE_MODE, ParticleMode.SNOW.name)
            it.putBoolean(K_SNOW_APP, true)
            it.putBoolean(K_SNOW_WIDGET, true)
            if (theme == AppThemeId.NEW_YEAR) it.putBoolean(K_GARLAND, true)
        } else if (theme == AppThemeId.SAKURA) {
            it.putString(K_PARTICLE_MODE, ParticleMode.SAKURA.name)
        }
    }

    fun setAccentHex(c: Context, v: String) = update(c) { it.putString(K_ACCENT, v) }
    fun setAppBgMode(c: Context, v: BgMode) = update(c) { it.putString(K_APP_BG_MODE, v.name) }
    fun setWidgetBgMode(c: Context, v: BgMode) = update(c) { it.putString(K_WIDGET_BG_MODE, v.name) }
    fun setAuroraColor(c: Context, index: Int, hex: String) = update(c) {
        when (index) {
            1 -> it.putString(K_AURORA_1, hex)
            2 -> it.putString(K_AURORA_2, hex)
            else -> it.putString(K_AURORA_3, hex)
        }
    }
    fun setAuroraSpeed(c: Context, v: Int) = update(c) { it.putInt(K_AURORA_SPEED, v.coerceIn(15, 220)) }
    fun setAuroraIntensity(c: Context, v: Int) = update(c) { it.putInt(K_AURORA_INTENSITY, v.coerceIn(15, 100)) }
    fun setGradientAngle(c: Context, v: Int) = update(c) { it.putInt(K_GRADIENT_ANGLE, v.coerceIn(0, 360)) }
    fun setFont(c: Context, v: AppFontId) = update(c) { it.putString(K_FONT, v.name) }
    fun setFontScale(c: Context, v: Float) = update(c) { it.putFloat(K_FONT_SCALE, v.coerceIn(0.80f, 1.25f)) }
    fun setAppFontScale(c: Context, v: Float) = update(c) { it.putFloat(K_APP_FONT_SCALE, v.coerceIn(0.85f, 1.20f)) }
    fun setTimerStyle(c: Context, v: WidgetTimerStyle) = update(c) { it.putString(K_TIMER_STYLE, v.name) }
    fun setWidgetDensity(c: Context, v: WidgetDensity) = update(c) { it.putString(K_WIDGET_DENSITY, v.name) }
    fun setCornerRadius(c: Context, v: Int) = update(c) { it.putInt(K_RADIUS, v.coerceIn(0, 34)) }
    fun setCardRadius(c: Context, v: Int) = update(c) { it.putInt(K_CARD_RADIUS, v.coerceIn(6, 30)) }
    fun setCardAlpha(c: Context, v: Int) = update(c) { it.putInt(K_CARD_ALPHA, v.coerceIn(30, 100)) }
    fun setWidgetBgAlpha(c: Context, v: Int) = update(c) { it.putInt(K_BG_ALPHA, v.coerceIn(0, 100)) }
    fun setWidgetPhotoDim(c: Context, v: Int) = update(c) { it.putInt(K_PHOTO_DIM, v.coerceIn(0, 90)) }
    fun setAppPhotoDim(c: Context, v: Int) = update(c) { it.putInt(K_APP_PHOTO_DIM, v.coerceIn(0, 90)) }
    fun setBorderWidth(c: Context, v: Int) = update(c) { it.putInt(K_BORDER_W, v.coerceIn(0, 3)) }
    fun setShowBorder(c: Context, v: Boolean) = update(c) { it.putBoolean(K_BORDER, v) }
    fun setShowRooms(c: Context, v: Boolean) = update(c) { it.putBoolean(K_ROOMS, v) }
    fun setShowNotes(c: Context, v: Boolean) = update(c) { it.putBoolean(K_NOTES, v) }
    fun setShowTeacherHint(c: Context, v: Boolean) = update(c) { it.putBoolean(K_TEACHER_HINT, v) }
    fun setShowBellsCard(c: Context, v: Boolean) = update(c) { it.putBoolean(K_BELLS_CARD, v) }
    fun setParticleMode(c: Context, v: ParticleMode) = update(c) { it.putString(K_PARTICLE_MODE, v.name) }
    fun setParticleCount(c: Context, v: Int) = update(c) { it.putInt(K_PARTICLE_COUNT, v.coerceIn(10, 130)) }
    fun setParticleSpeed(c: Context, v: Int) = update(c) { it.putInt(K_PARTICLE_SPEED, v.coerceIn(25, 220)) }
    fun setParticleSize(c: Context, v: Int) = update(c) { it.putInt(K_PARTICLE_SIZE, v.coerceIn(50, 180)) }
    fun setSnowCapsApp(c: Context, v: Boolean) = update(c) { it.putBoolean(K_SNOW_APP, v) }
    fun setSnowCapsWidget(c: Context, v: Boolean) = update(c) { it.putBoolean(K_SNOW_WIDGET, v) }
    fun setGarlandEnabled(c: Context, v: Boolean) = update(c) { it.putBoolean(K_GARLAND, v) }
    fun setAnimationsEnabled(c: Context, v: Boolean) = update(c) { it.putBoolean(K_ANIMS, v) }
    fun setAnimationSpeed(c: Context, v: Int) = update(c) { it.putInt(K_ANIM_SPEED, v.coerceIn(40, 180)) }
    fun setGroupTitle(c: Context, v: String) = update(c) { it.putString(K_GROUP_TITLE, v.trim()) }
    fun setJsonUrl(c: Context, v: String) = update(c) { it.putString(K_JSON_URL, v.trim()) }
    fun setOcrApiKey(c: Context, v: String) = update(c) { it.putString(K_OCR_KEY, v.trim().ifEmpty { "helloworld" }) }

    fun getInstallId(context: Context): String {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = sp.getString(K_INSTALL_ID, null)
        if (!saved.isNullOrBlank()) return saved
        val fresh = "and_" + UUID.randomUUID().toString().replace("-", "").take(12)
        sp.edit().putString(K_INSTALL_ID, fresh).apply()
        return fresh
    }

    fun getChatNick(c: Context): String = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(K_CHAT_NICK, "") ?: ""
    fun setChatNick(c: Context, v: String) = update(c) { it.putString(K_CHAT_NICK, v.trim().take(24)) }

    fun getAdminKey(c: Context): String = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(K_ADMIN_KEY, "") ?: ""
    fun setAdminKey(c: Context, v: String) = update(c) { it.putString(K_ADMIN_KEY, v.trim()) }

    fun getLastPingMs(c: Context): Long = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getLong(K_LAST_PING, 0L)
    fun setLastPingMs(c: Context, v: Long) = update(c) { it.putLong(K_LAST_PING, v) }

    fun isNotifyChanges(c: Context): Boolean = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(K_NOTIFY_CHANGES, true)
    fun setNotifyChanges(c: Context, v: Boolean) = update(c) { it.putBoolean(K_NOTIFY_CHANGES, v) }

    fun isNotifyBells(c: Context): Boolean = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(K_NOTIFY_BELLS, true)
    fun setNotifyBells(c: Context, v: Boolean) = update(c) { it.putBoolean(K_NOTIFY_BELLS, v) }

    fun getLastChangesHash(c: Context): String = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(K_LAST_CHANGES_HASH, "") ?: ""
    fun setLastChangesHash(c: Context, v: String) = update(c) { it.putString(K_LAST_CHANGES_HASH, v) }

    fun exportPresetCode(context: Context): String {
        val cfg = load(context)
        val obj = JSONObject()
            .put("th", cfg.theme.name)
            .put("ac", cfg.accentHex)
            .put("abg", cfg.appBgMode.name)
            .put("wbg", cfg.widgetBgMode.name)
            .put("a1", cfg.auroraColor1)
            .put("a2", cfg.auroraColor2)
            .put("a3", cfg.auroraColor3)
            .put("fn", cfg.font.name)
            .put("pm", cfg.particleMode.name)
            .put("ca", cfg.cardAlpha)
            .put("cr", cfg.cardRadiusDp)
            .put("sa", cfg.snowCapsApp)
            .put("sw", cfg.snowCapsWidget)
            .put("gr", cfg.garlandEnabled)
        val b64 = Base64.encodeToString(obj.toString().toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return "KTMOPS:$b64"
    }

    fun importPresetCode(context: Context, code: String): Boolean {
        return try {
            val clean = code.trim().removePrefix("KTMOPS:")
            val o = JSONObject(String(Base64.decode(clean, Base64.DEFAULT), Charsets.UTF_8))
            update(context) { e ->
                o.optString("th").takeIf { it.isNotBlank() }?.let { e.putString(K_THEME, it) }
                o.optString("ac").takeIf { it.isNotBlank() }?.let { e.putString(K_ACCENT, it) }
                o.optString("abg").takeIf { it.isNotBlank() }?.let { e.putString(K_APP_BG_MODE, it) }
                o.optString("wbg").takeIf { it.isNotBlank() }?.let { e.putString(K_WIDGET_BG_MODE, it) }
                o.optString("a1").takeIf { it.isNotBlank() }?.let { e.putString(K_AURORA_1, it) }
                o.optString("a2").takeIf { it.isNotBlank() }?.let { e.putString(K_AURORA_2, it) }
                o.optString("a3").takeIf { it.isNotBlank() }?.let { e.putString(K_AURORA_3, it) }
                o.optString("fn").takeIf { it.isNotBlank() }?.let { e.putString(K_FONT, it) }
                o.optString("pm").takeIf { it.isNotBlank() }?.let { e.putString(K_PARTICLE_MODE, it) }
                if (o.has("ca")) e.putInt(K_CARD_ALPHA, o.optInt("ca", 82))
                if (o.has("cr")) e.putInt(K_CARD_RADIUS, o.optInt("cr", 20))
                if (o.has("sa")) e.putBoolean(K_SNOW_APP, o.optBoolean("sa", true))
                if (o.has("sw")) e.putBoolean(K_SNOW_WIDGET, o.optBoolean("sw", true))
                if (o.has("gr")) e.putBoolean(K_GARLAND, o.optBoolean("gr", false))
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun reset(context: Context) {
        val keepId = getInstallId(context)
        val keepNick = getChatNick(context)
        val keepAdmin = getAdminKey(context)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply()
        update(context) {
            it.putString(K_INSTALL_ID, keepId)
            if (keepNick.isNotBlank()) it.putString(K_CHAT_NICK, keepNick)
            if (keepAdmin.isNotBlank()) it.putString(K_ADMIN_KEY, keepAdmin)
        }
        deleteFile(context, FILE_WIDGET_BG)
        deleteFile(context, FILE_APP_BG)
        deleteFile(context, FILE_CUSTOM_FONT)
        cachedCustomTypeface = null
        cachedFontTimestamp = -1L
    }

    fun parseColorSafe(hex: String, fallback: Int = Color.parseColor("#38BDF8")): Int {
        val clean = hex.trim().let { if (it.startsWith("#")) it else "#$it" }
        return try {
            Color.parseColor(clean)
        } catch (_: Exception) {
            fallback
        }
    }

    fun colorsFor(config: UiConfig): ThemeColors {
        val rawAccent = parseColorSafe(config.accentHex)
        val isLightTheme = config.theme == AppThemeId.PAPER ||
            config.theme == AppThemeId.WINTER_FROST ||
            config.theme == AppThemeId.MATCHA
        val accent = if (isLightTheme && config.accentHex.equals("#F4F4F5", ignoreCase = true)) {
            Color.parseColor("#18181B")
        } else {
            rawAccent
        }

        return when (config.theme) {
            AppThemeId.OBSIDIAN -> ThemeColors(
                isLight = false,
                bg = Color.parseColor("#0B0B0E"),
                card = Color.parseColor("#15151A"),
                cardAlt = Color.parseColor("#1E1E26"),
                border = Color.parseColor("#2B2B35"),
                textPrimary = Color.parseColor("#F5F5F7"),
                textSecondary = Color.parseColor("#A1A1AA"),
                textMuted = Color.parseColor("#6B6B76"),
                accent = accent,
                success = Color.parseColor("#22C55E"),
                warning = Color.parseColor("#F59E0B")
            )
            AppThemeId.AMOLED -> ThemeColors(
                isLight = false,
                bg = Color.parseColor("#000000"),
                card = Color.parseColor("#0A0A0D"),
                cardAlt = Color.parseColor("#14141A"),
                border = Color.parseColor("#22222B"),
                textPrimary = Color.WHITE,
                textSecondary = Color.parseColor("#A1A1B0"),
                textMuted = Color.parseColor("#5F5F6D"),
                accent = accent,
                success = Color.parseColor("#22C55E"),
                warning = Color.parseColor("#FBBF24")
            )
            AppThemeId.PAPER -> ThemeColors(
                isLight = true,
                bg = Color.parseColor("#F4F2EC"),
                card = Color.parseColor("#FFFFFF"),
                cardAlt = Color.parseColor("#EAE7DF"),
                border = Color.parseColor("#DAD6CB"),
                textPrimary = Color.parseColor("#141416"),
                textSecondary = Color.parseColor("#575762"),
                textMuted = Color.parseColor("#8A8A95"),
                accent = accent,
                success = Color.parseColor("#16A34A"),
                warning = Color.parseColor("#D97706")
            )
            AppThemeId.WINTER_FROST -> ThemeColors(
                isLight = true,
                bg = Color.parseColor("#E8F3FC"),
                card = Color.parseColor("#F7FBFF"),
                cardAlt = Color.parseColor("#DCEBF8"),
                border = Color.parseColor("#BFD8EE"),
                textPrimary = Color.parseColor("#0F1E2E"),
                textSecondary = Color.parseColor("#47627A"),
                textMuted = Color.parseColor("#7794AE"),
                accent = accent,
                success = Color.parseColor("#0D9488"),
                warning = Color.parseColor("#D97706")
            )
            AppThemeId.NEW_YEAR -> ThemeColors(
                isLight = false,
                bg = Color.parseColor("#07120E"),
                card = Color.parseColor("#0F2019"),
                cardAlt = Color.parseColor("#172F25"),
                border = Color.parseColor("#25483A"),
                textPrimary = Color.parseColor("#F4FBF7"),
                textSecondary = Color.parseColor("#9BC2B1"),
                textMuted = Color.parseColor("#638978"),
                accent = accent,
                success = Color.parseColor("#34D399"),
                warning = Color.parseColor("#FBBF24")
            )
            AppThemeId.CYBERPUNK -> ThemeColors(
                isLight = false,
                bg = Color.parseColor("#090616"),
                card = Color.parseColor("#130E29"),
                cardAlt = Color.parseColor("#1D163C"),
                border = Color.parseColor("#332766"),
                textPrimary = Color.parseColor("#F4F2FF"),
                textSecondary = Color.parseColor("#A59CD1"),
                textMuted = Color.parseColor("#6C6399"),
                accent = accent,
                success = Color.parseColor("#2DD4BF"),
                warning = Color.parseColor("#F472B6")
            )
            AppThemeId.SUNSET -> ThemeColors(
                isLight = false,
                bg = Color.parseColor("#150910"),
                card = Color.parseColor("#22101B"),
                cardAlt = Color.parseColor("#301826"),
                border = Color.parseColor("#48253A"),
                textPrimary = Color.parseColor("#FFF2F5"),
                textSecondary = Color.parseColor("#CFA2B1"),
                textMuted = Color.parseColor("#8D6272"),
                accent = accent,
                success = Color.parseColor("#34D399"),
                warning = Color.parseColor("#FBBF24")
            )
            AppThemeId.SAKURA -> ThemeColors(
                isLight = false,
                bg = Color.parseColor("#160D14"),
                card = Color.parseColor("#241521"),
                cardAlt = Color.parseColor("#311D2D"),
                border = Color.parseColor("#492B43"),
                textPrimary = Color.parseColor("#FFF0F7"),
                textSecondary = Color.parseColor("#D6A7C2"),
                textMuted = Color.parseColor("#926881"),
                accent = accent,
                success = Color.parseColor("#34D399"),
                warning = Color.parseColor("#FCD34D")
            )
            AppThemeId.OCEAN -> ThemeColors(
                isLight = false,
                bg = Color.parseColor("#06101B"),
                card = Color.parseColor("#0C1C2E"),
                cardAlt = Color.parseColor("#132A42"),
                border = Color.parseColor("#1E3E5F"),
                textPrimary = Color.parseColor("#ECF8FF"),
                textSecondary = Color.parseColor("#8EB4D0"),
                textMuted = Color.parseColor("#577C99"),
                accent = accent,
                success = Color.parseColor("#2DD4BF"),
                warning = Color.parseColor("#FBBF24")
            )
            AppThemeId.MATCHA -> ThemeColors(
                isLight = true,
                bg = Color.parseColor("#EDF3EA"),
                card = Color.parseColor("#F9FCF7"),
                cardAlt = Color.parseColor("#DFEAD9"),
                border = Color.parseColor("#C5D6BC"),
                textPrimary = Color.parseColor("#182416"),
                textSecondary = Color.parseColor("#4D6249"),
                textMuted = Color.parseColor("#7C9178"),
                accent = accent,
                success = Color.parseColor("#16A34A"),
                warning = Color.parseColor("#D97706")
            )
            AppThemeId.MATRIX -> ThemeColors(
                isLight = false,
                bg = Color.parseColor("#030A04"),
                card = Color.parseColor("#08160A"),
                cardAlt = Color.parseColor("#0F2413"),
                border = Color.parseColor("#1B4323"),
                textPrimary = Color.parseColor("#D9FFE0"),
                textSecondary = Color.parseColor("#73BD83"),
                textMuted = Color.parseColor("#3E774B"),
                accent = accent,
                success = Color.parseColor("#4ADE80"),
                warning = Color.parseColor("#FACC15")
            )
            AppThemeId.ESPRESSO -> ThemeColors(
                isLight = false,
                bg = Color.parseColor("#130E0A"),
                card = Color.parseColor("#1F1711"),
                cardAlt = Color.parseColor("#2B2018"),
                border = Color.parseColor("#403024"),
                textPrimary = Color.parseColor("#FAF2E8"),
                textSecondary = Color.parseColor("#BDA995"),
                textMuted = Color.parseColor("#7D6B5B"),
                accent = accent,
                success = Color.parseColor("#34D399"),
                warning = Color.parseColor("#FBBF24")
            )
        }
    }

    fun hasCustomFont(context: Context): Boolean = hasFile(context, FILE_CUSTOM_FONT)

    fun resolveTypeface(context: Context, font: AppFontId, bold: Boolean): Typeface {
        val style = if (bold) Typeface.BOLD else Typeface.NORMAL
        if (font == AppFontId.CUSTOM) {
            val f = File(context.filesDir, FILE_CUSTOM_FONT)
            if (f.exists() && f.length() > 0L) {
                val ts = f.lastModified()
                if (cachedCustomTypeface == null || cachedFontTimestamp != ts) {
                    cachedCustomTypeface = runCatching { Typeface.createFromFile(f) }.getOrNull()
                    cachedFontTimestamp = ts
                }
                val base = cachedCustomTypeface
                if (base != null) {
                    return Typeface.create(base, style)
                }
            }
        }
        return when (font) {
            AppFontId.SANS -> Typeface.create(Typeface.SANS_SERIF, style)
            AppFontId.LIGHT -> Typeface.create("sans-serif-light", style)
            AppFontId.CONDENSED -> Typeface.create("sans-serif-condensed", style)
            AppFontId.MONO -> Typeface.create(Typeface.MONOSPACE, style)
            AppFontId.SERIF -> Typeface.create(Typeface.SERIF, style)
            AppFontId.CASUAL -> Typeface.create("casual", style)
            AppFontId.CURSIVE -> Typeface.create("cursive", style)
            AppFontId.CUSTOM -> Typeface.create(Typeface.SANS_SERIF, style)
        }
    }

    fun saveCustomFontFromUri(context: Context, uri: Uri): Boolean {
        return try {
            val tmpFile = File(context.filesDir, "tmp_font.ttf")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return false

            val testTf = Typeface.createFromFile(tmpFile) ?: return false
            val target = File(context.filesDir, FILE_CUSTOM_FONT)
            if (target.exists()) target.delete()
            tmpFile.renameTo(target)
            cachedCustomTypeface = testTf
            cachedFontTimestamp = target.lastModified()
            setFont(context, AppFontId.CUSTOM)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }

    fun isDarkColor(color: Int): Boolean {
        val luma = 0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)
        return luma < 145
    }

    fun hasFile(context: Context, fileName: String): Boolean {
        val f = File(context.filesDir, fileName)
        return f.exists() && f.length() > 0L
    }

    fun deleteFile(context: Context, fileName: String) {
        val f = File(context.filesDir, fileName)
        if (f.exists()) f.delete()
    }

    fun loadImageBitmap(context: Context, fileName: String, maxDim: Int = 1440): Bitmap? {
        val f = File(context.filesDir, fileName)
        if (!f.exists()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(f.absolutePath, opts)
        } catch (_: Exception) {
            null
        }
    }

    fun saveImageFromUri(context: Context, uri: Uri, fileName: String, maxDim: Int): Boolean {
        return try {
            val resolver = context.contentResolver
            val rotation = try {
                resolver.openInputStream(uri)?.use { stream ->
                    when (ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                } ?: 0f
            } catch (_: Exception) {
                0f
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

            var sample = 1
            while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
                sample *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return false

            val scale = minOf(1f, maxDim.toFloat() / maxOf(decoded.width, decoded.height))
            val matrix = Matrix().apply {
                if (scale < 1f) postScale(scale, scale)
                if (rotation != 0f) postRotate(rotation)
            }
            val finalBmp = if (scale < 1f || rotation != 0f) {
                Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                    if (it != decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val outFile = File(context.filesDir, fileName)
            FileOutputStream(outFile).use { fos ->
                finalBmp.compress(Bitmap.CompressFormat.JPEG, 88, fos)
            }
            finalBmp.recycle()
            true
        } catch (_: Exception) {
            false
        }
    }
}
