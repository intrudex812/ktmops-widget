package com.intrudex.ktmops

import android.animation.ValueAnimator
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity(), Choreographer.FrameCallback {

    private lateinit var auroraView: Aurora60FpsView
    private lateinit var statusText: TextView
    private lateinit var currentCardTitle: TextView
    private lateinit var currentCardMeta: TextView
    private lateinit var scheduleContainer: LinearLayout

    private var currentPrimary: Int = Color.parseColor("#38BDF8")
    private var currentSecondary: Int = Color.parseColor("#818CF8")
    private var colorAnimator: ValueAnimator? = null
    private var isRunning60Fps = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this)
        auroraView = Aurora60FpsView(this)
        root.addView(auroraView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val scroll = ScrollView(this).apply {
            setPadding(42, 64, 42, 48)
            clipToPadding = false
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleTv = TextView(this).apply {
            text = "РУ-1 / ТЭ-1 · 60 FPS"
            textSize = 22f
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val syncBtn = Button(this).apply {
            text = "Обновить"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(55, 255, 255, 255))
            setOnClickListener {
                statusText.text = "Синхронизация..."
                syncNow()
            }
        }

        headerRow.addView(titleTv)
        headerRow.addView(syncBtn)
        col.addView(headerRow)

        statusText = TextView(this).apply {
            text = "Загрузка кэша..."
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
            setPadding(0, 12, 0, 20)
        }
        col.addView(statusText)

        val heroBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 32, 36, 32)
            setBackgroundColor(Color.argb(42, 255, 255, 255))
        }
        currentCardMeta = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#7DD3FC"))
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        currentCardTitle = TextView(this).apply {
            textSize = 28f
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(0, 8, 0, 0)
        }
        heroBox.addView(currentCardMeta)
        heroBox.addView(currentCardTitle)
        col.addView(heroBox)

        scheduleContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 24, 0, 0)
        }
        col.addView(scheduleContainer)

        scroll.addView(col)
        root.addView(scroll)
        setContentView(root)

        refreshUiFromCache()
        syncNow()
    }

    override fun onResume() {
        super.onResume()
        isRunning60Fps = true
        Choreographer.getInstance().postFrameCallback(this)
        refreshUiFromCache()
    }

    override fun onPause() {
        super.onPause()
        isRunning60Fps = false
        Choreographer.getInstance().removeFrameCallback(this)
        colorAnimator?.cancel()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!isRunning60Fps) return
        auroraView.tickFrame(frameTimeNanos)
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun animatePalette(targetPrimary: Int, targetSecondary: Int) {
        if (targetPrimary == currentPrimary && targetSecondary == currentSecondary) return
        colorAnimator?.cancel()
        val startP = currentPrimary
        val startS = currentSecondary
        colorAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900L
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                currentPrimary = blendColor(startP, targetPrimary, f)
                currentSecondary = blendColor(startS, targetSecondary, f)
                auroraView.setColors(currentPrimary, currentSecondary)
                currentCardMeta.setTextColor(currentPrimary)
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

    private fun refreshUiFromCache() {
        val prefs = getSharedPreferences("ktmops_widget_prefs", Context.MODE_PRIVATE)
        val rawJson = prefs.getString("cached_schedule_json", null)
        val isOnline = prefs.getBoolean("last_online", false)
        val daysMap = ScheduleEngine.parseSchedule(rawJson)
        val ui = ScheduleEngine.computeState(daysMap, isOnline)

        animatePalette(ui.palette.primary, ui.palette.secondary)
        statusText.text = "${ui.dayLabel} · ${if (isOnline) "онлайн" else "кэш"} · ${ui.nextLabel} ${ui.nextSubj}"
        currentCardMeta.text = "${ui.badgeText} ${ui.subText}".trim()
        val noteSuffix = if (ui.noteText.isNotBlank()) " [${ui.noteText}]" else ""
        currentCardTitle.text = "${ui.mainTitle}$noteSuffix"

        scheduleContainer.removeAllViews()
        for (item in ui.items) {
            val row = TextView(this).apply {
                val roomStr = if (item.room.isNotBlank()) " · каб. ${item.room}" else ""
                val noteStr = if (item.note.isNotBlank()) " · ⚡ ${item.note}" else ""
                text = "${item.num}. ${item.shortSubject()}$roomStr$noteStr"
                textSize = 16f
                setTextColor(if (item.hasSubject()) Color.WHITE else Color.parseColor("#64748B"))
                setPadding(24, 18, 24, 18)
                setBackgroundColor(Color.argb(24, 255, 255, 255))
            }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 10
            }
            scheduleContainer.addView(row, lp)
        }
    }

    private fun syncNow() {
        thread {
            try {
                val conn = (URL("${ScheduleEngine.JSON_URL}?t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    if (body.contains("\"days\"")) {
                        getSharedPreferences("ktmops_widget_prefs", Context.MODE_PRIVATE).edit()
                            .putString("cached_schedule_json", body)
                            .putBoolean("last_online", true)
                            .apply()
                    }
                }
                conn.disconnect()
            } catch (_: Exception) {
                getSharedPreferences("ktmops_widget_prefs", Context.MODE_PRIVATE).edit()
                    .putBoolean("last_online", false)
                    .apply()
            }

            val mgr = AppWidgetManager.getInstance(this)
            val ids = mgr.getAppWidgetIds(ComponentName(this, ScheduleWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                ScheduleWidgetProvider.renderAll(this, mgr, ids)
            }
            ScheduleWidgetProvider.scheduleNextMinuteTick(this)

            runOnUiThread {
                refreshUiFromCache()
            }
        }
    }

    private class Aurora60FpsView(context: Context) : View(context) {
        private var primaryColor = Color.parseColor("#38BDF8")
        private var secondaryColor = Color.parseColor("#818CF8")
        private var phase = 0f

        private val paint1 = Paint(Paint.ANTI_ALIAS_FLAG)
        private val paint2 = Paint(Paint.ANTI_ALIAS_FLAG)

        fun setColors(p: Int, s: Int) {
            primaryColor = p
            secondaryColor = s
        }

        fun tickFrame(frameTimeNanos: Long) {
            phase = ((frameTimeNanos / 1_000_000_000.0) * 0.65).toFloat()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat().coerceAtLeast(1f)
            val h = height.toFloat().coerceAtLeast(1f)

            canvas.drawColor(Color.parseColor("#07090E"))

            val cx1 = w * (0.25f + 0.22f * kotlin.math.cos(phase))
            val cy1 = h * (0.22f + 0.16f * kotlin.math.sin(phase * 0.8f))
            paint1.shader = RadialGradient(
                cx1, cy1, w * 0.72f,
                Color.argb(125, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, paint1)

            val cx2 = w * (0.78f + 0.20f * kotlin.math.sin(phase * 0.7f))
            val cy2 = h * (0.72f + 0.18f * kotlin.math.cos(phase * 0.9f))
            paint2.shader = RadialGradient(
                cx2, cy2, w * 0.68f,
                Color.argb(115, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)),
                Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, paint2)
        }
    }
}
