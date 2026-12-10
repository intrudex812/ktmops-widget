package com.intrudex.ktmops

import android.content.Context
import android.graphics.*
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

enum class AppThemeId(val title: String) {
    OBSIDIAN("Obsidian"),
    AMOLED("AMOLED"),
    PAPER("Светлая"),
    SLATE("Графит"),
    SAND("Эспрессо"),
    FOREST("Хвоя")
}

enum class AppFontId(val title: String) {
    SANS("Sans"),
    CONDENSED("Compact"),
    MONO("Mono"),
    SERIF("Serif")
}

enum class WidgetTimerStyle(val title: String) {
    BAR("Полоса"),
    RING("Кольцо"),
    MINIMAL("Текст")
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
    val font: AppFontId,
    val fontScale: Float,
    val timerStyle: WidgetTimerStyle,
    val cornerRadiusDp: Int,
    val widgetBgAlpha: Int,
    val widgetPhotoDim: Int,
    val showBorder: Boolean,
    val showRooms: Boolean,
    val showNotes: Boolean,
    val jsonUrl: String
)

object ThemePrefs {
    private const val PREFS_NAME = "ktmops_customization_v1"

    const val FILE_SCHEDULE_PHOTO = "schedule_photo.jpg"
    const val FILE_WIDGET_BG = "widget_bg.jpg"

    private const val K_THEME = "theme"
    private const val K_ACCENT = "accent_hex"
    private const val K_FONT = "font"
    private const val K_FONT_SCALE = "font_scale"
    private const val K_TIMER_STYLE = "timer_style"
    private const val K_RADIUS = "corner_radius_dp"
    private const val K_BG_ALPHA = "widget_bg_alpha"
    private const val K_PHOTO_DIM = "widget_photo_dim"
    private const val K_BORDER = "show_border"
    private const val K_ROOMS = "show_rooms"
    private const val K_NOTES = "show_notes"
    private const val K_JSON_URL = "custom_json_url"

    val accentPresets = listOf(
        "#FF5A1F" to "Оранж",
        "#3B82F6" to "Синий",
        "#10B981" to "Изумруд",
        "#F59E0B" to "Янтарь",
        "#EF4444" to "Красный",
        "#A3E635" to "Лайм",
        "#EC4899" to "Розовый",
        "#E4E4E7" to "Моно"
    )

    fun load(context: Context): UiConfig {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val theme = runCatching {
            AppThemeId.valueOf(p.getString(K_THEME, AppThemeId.OBSIDIAN.name) ?: AppThemeId.OBSIDIAN.name)
        }.getOrDefault(AppThemeId.OBSIDIAN)

        val font = runCatching {
            AppFontId.valueOf(p.getString(K_FONT, AppFontId.SANS.name) ?: AppFontId.SANS.name)
        }.getOrDefault(AppFontId.SANS)

        val timer = runCatching {
            WidgetTimerStyle.valueOf(p.getString(K_TIMER_STYLE, WidgetTimerStyle.BAR.name) ?: WidgetTimerStyle.BAR.name)
        }.getOrDefault(WidgetTimerStyle.BAR)

        return UiConfig(
            theme = theme,
            accentHex = p.getString(K_ACCENT, "#FF5A1F") ?: "#FF5A1F",
            font = font,
            fontScale = p.getFloat(K_FONT_SCALE, 1.0f).coerceIn(0.85f, 1.20f),
            timerStyle = timer,
            cornerRadiusDp = p.getInt(K_RADIUS, 20).coerceIn(0, 32),
            widgetBgAlpha = p.getInt(K_BG_ALPHA, 100).coerceIn(0, 100),
            widgetPhotoDim = p.getInt(K_PHOTO_DIM, 58).coerceIn(0, 90),
            showBorder = p.getBoolean(K_BORDER, true),
            showRooms = p.getBoolean(K_ROOMS, true),
            showNotes = p.getBoolean(K_NOTES, true),
            jsonUrl = p.getString(K_JSON_URL, ScheduleEngine.DEFAULT_JSON_URL)
                ?.takeIf { it.startsWith("http") }
                ?: ScheduleEngine.DEFAULT_JSON_URL
        )
    }

    fun update(context: Context, block: (android.content.SharedPreferences.Editor) -> Unit) {
        val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        block(editor)
        editor.apply()
    }

    fun setTheme(context: Context, id: AppThemeId) = update(context) { it.putString(K_THEME, id.name) }
    fun setAccentHex(context: Context, hex: String) = update(context) { it.putString(K_ACCENT, hex) }
    fun setFont(context: Context, id: AppFontId) = update(context) { it.putString(K_FONT, id.name) }
    fun setFontScale(context: Context, scale: Float) = update(context) { it.putFloat(K_FONT_SCALE, scale.coerceIn(0.85f, 1.20f)) }
    fun setTimerStyle(context: Context, style: WidgetTimerStyle) = update(context) { it.putString(K_TIMER_STYLE, style.name) }
    fun setCornerRadius(context: Context, dp: Int) = update(context) { it.putInt(K_RADIUS, dp.coerceIn(0, 32)) }
    fun setWidgetBgAlpha(context: Context, pct: Int) = update(context) { it.putInt(K_BG_ALPHA, pct.coerceIn(0, 100)) }
    fun setWidgetPhotoDim(context: Context, pct: Int) = update(context) { it.putInt(K_PHOTO_DIM, pct.coerceIn(0, 90)) }
    fun setShowBorder(context: Context, show: Boolean) = update(context) { it.putBoolean(K_BORDER, show) }
    fun setShowRooms(context: Context, show: Boolean) = update(context) { it.putBoolean(K_ROOMS, show) }
    fun setShowNotes(context: Context, show: Boolean) = update(context) { it.putBoolean(K_NOTES, show) }
    fun setJsonUrl(context: Context, url: String) = update(context) { it.putString(K_JSON_URL, url.trim()) }

    fun reset(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply()
        deleteImage(context, FILE_WIDGET_BG)
    }

    fun parseColorSafe(hex: String, fallback: Int = Color.parseColor("#FF5A1F")): Int {
        val clean = hex.trim().let { if (it.startsWith("#")) it else "#$it" }
        return try {
            Color.parseColor(clean)
        } catch (_: Exception) {
            fallback
        }
    }

    fun colorsFor(config: UiConfig): ThemeColors {
        val rawAccent = parseColorSafe(config.accentHex)
        val isMonoLight = config.theme == AppThemeId.PAPER && config.accentHex.equals("#E4E4E7", ignoreCase = true)
        val accent = if (isMonoLight) Color.parseColor("#18181B") else rawAccent

        return when (config.theme) {
            AppThemeId.OBSIDIAN -> ThemeColors(
                isLight = false,
                bg = Color.parseColor("#0B0B0E"),
                card = Color.parseColor("#141418"),
                cardAlt = Color.parseColor("#1C1C22"),
                border = Color.parseColor("#27272E"),
                textPrimary = Color.parseColor("#F5F5F7"),
                textSecondary = Color.parseColor("#A1A1AA"),
                textMuted = Color.parseColor("#63636E"),
                accent = accent,
                success = Color.parseColor("#22C55E"),
                warning = Color.parseColor("#F59E0B")
            )
            AppThemeId.AMOLED -> ThemeColors(
                isLight = false,
                bg = Color.parseColor("#000000"),
                card = Color.parseColor("#0B0B0D"),
                cardAlt = Color.parseColor("#151519"),
                border = Color.parseColor("#202026"),
                textPrimary = Color.parseColor("#FFFFFF"),
                textSecondary = Color.parseColor("#9A9AA4"),
                textMuted = Color.parseColor("#575762"),
                accent = accent,
                success = Color.parseColor("#22C55E"),
                warning = Color.parseColor("#F59E0B")
            )
            AppThemeId.PAPER -> ThemeColors(
                isLight = true,
                bg = Color.parseColor("#F3F2EC"),
                card = Color.parseColor("#FFFFFF"),
                cardAlt = Color.parseColor("#EAE8E0"),
                border = Color.parseColor("#DDDAD0"),
                textPrimary = Color.parseColor("#141416"),
                textSecondary = Color.parseColor("#5C5C66"),
                textMuted = Color.parseColor("#8C8C96"),
                accent = accent,
                success = Color.parseColor("#16A34A"),
                warning = Color.parseColor("#D97706")
            )
            AppThemeId.SLATE -> ThemeColors(
                isLight = false,
                bg = Color.parseColor("#0E1218"),
                card = Color.parseColor("#161C25"),
                cardAlt = Color.parseColor("#1F2834"),
                border = Color.parseColor("#2A3544"),
                textPrimary = Color.parseColor("#F1F5F9"),
                textSecondary = Color.parseColor("#94A3B8"),
                textMuted = Color.parseColor("#64748B"),
                accent = accent,
                success = Color.parseColor("#22C55E"),
                warning = Color.parseColor("#F59E0B")
            )
            AppThemeId.SAND -> ThemeColors(
                isLight = false,
                bg = Color.parseColor("#12100E"),
                card = Color.parseColor("#1B1815"),
                cardAlt = Color.parseColor("#25211D"),
                border = Color.parseColor("#332D27"),
                textPrimary = Color.parseColor("#F5F0E8"),
                textSecondary = Color.parseColor("#ABA195"),
                textMuted = Color.parseColor("#71675C"),
                accent = accent,
                success = Color.parseColor("#34D399"),
                warning = Color.parseColor("#FBBF24")
            )
            AppThemeId.FOREST -> ThemeColors(
                isLight = false,
                bg = Color.parseColor("#0A100D"),
                card = Color.parseColor("#111B16"),
                cardAlt = Color.parseColor("#192620"),
                border = Color.parseColor("#25382F"),
                textPrimary = Color.parseColor("#EDF7F1"),
                textSecondary = Color.parseColor("#90ADA0"),
                textMuted = Color.parseColor("#5C786B"),
                accent = accent,
                success = Color.parseColor("#34D399"),
                warning = Color.parseColor("#FBBF24")
            )
        }
    }

    fun resolveTypeface(font: AppFontId, bold: Boolean): Typeface {
        val style = if (bold) Typeface.BOLD else Typeface.NORMAL
        return when (font) {
            AppFontId.SANS -> Typeface.create(Typeface.SANS_SERIF, style)
            AppFontId.CONDENSED -> Typeface.create("sans-serif-condensed", style)
            AppFontId.MONO -> Typeface.create(Typeface.MONOSPACE, style)
            AppFontId.SERIF -> Typeface.create(Typeface.SERIF, style)
        }
    }

    fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }

    fun isDarkColor(color: Int): Boolean {
        val luma = 0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)
        return luma < 145
    }

    fun hasImage(context: Context, fileName: String): Boolean {
        val f = File(context.filesDir, fileName)
        return f.exists() && f.length() > 0L
    }

    fun deleteImage(context: Context, fileName: String) {
        val f = File(context.filesDir, fileName)
        if (f.exists()) f.delete()
    }

    fun loadImageBitmap(context: Context, fileName: String, maxDim: Int = 1600): Bitmap? {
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
                finalBmp.compress(Bitmap.CompressFormat.JPEG, 90, fos)
            }
            finalBmp.recycle()
            true
        } catch (_: Exception) {
            false
        }
    }
}
