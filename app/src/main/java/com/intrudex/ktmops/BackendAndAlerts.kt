package com.ktmops.widget

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Calendar
import java.util.concurrent.Executors

data class ChatMessage(
    val id: String,
    val uid: String,
    val name: String,
    val platform: String,
    val text: String,
    val ts: String
)

data class AdminStats(
    val total: Int,
    val active24h: Int,
    val active7d: Int,
    val byPlatform: Map<String, Int>,
    val byTheme: Map<String, Int>,
    val byParticles: Map<String, Int>,
    val byFont: Map<String, Int>
)

object BackendClient {
    const val ANALYTICS_URL = "https://script.google.com/macros/s/AKfycbwm-eU-27KnDUXs-tPeJoiqORdKDkoUKLnUy29-OBiEPxqXOfV8-VwjF2S-b2cKYVVbHg/exec"

    private val io = Executors.newCachedThreadPool()
    private val main = Handler(Looper.getMainLooper())

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun httpGet(urlStr: String): String? {
        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
                instanceFollowRedirects = true
            }
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            conn.disconnect()
            text
        } catch (_: Exception) {
            null
        }
    }

    // === АНОНИМНЫЙ ПИНГ АНАЛИТИКИ (НЕ ЧАЩЕ 1 РАЗА В 2 ЧАСА) ===
    fun sendAnalyticsPing(context: Context, platformTag: String = "android_app") {
        val prefs = ThemePrefs(context)
        val now = System.currentTimeMillis()
        if (now - prefs.lastPingMs < 2 * 60 * 60 * 1000L) return
        prefs.lastPingMs = now

        val qs = listOf(
            "id=${enc(prefs.getInstallId())}",
            "platform=${enc(platformTag)}",
            "theme=${enc(prefs.themeId)}",
            "accent=${enc(prefs.accentHex)}",
            "bgMode=${enc(prefs.bgMode)}",
            "particles=${enc(prefs.particles)}",
            "font=${enc(prefs.fontId)}",
            "snowCaps=${prefs.snowCaps}",
            "garland=${prefs.garland}",
            "version=2.0"
        ).joinToString("&")

        io.execute { httpGet("$ANALYTICS_URL?$qs") }
    }

    // === ОБЩИЙ ЧАТ ===
    fun fetchChat(onResult: (List<ChatMessage>?) -> Unit) {
        io.execute {
            val raw = httpGet("$ANALYTICS_URL?action=chat&t=${System.currentTimeMillis()}")
            val list = try {
                val root = JSONObject(raw ?: "")
                if (!root.optBoolean("ok")) null else {
                    val arr = root.optJSONArray("messages")
                    val out = mutableListOf<ChatMessage>()
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val m = arr.optJSONObject(i) ?: continue
                            out.add(
                                ChatMessage(
                                    id = m.optString("id"),
                                    uid = m.optString("uid"),
                                    name = m.optString("name", "Аноним"),
                                    platform = m.optString("platform", "web"),
                                    text = m.optString("text", ""),
                                    ts = m.optString("ts", "")
                                )
                            )
                        }
                    }
                    out
                }
            } catch (_: Exception) {
                null
            }
            main.post { onResult(list) }
        }
    }

    fun sendChatMessage(context: Context, text: String, onDone: (Boolean) -> Unit) {
        val prefs = ThemePrefs(context)
        val nick = prefs.chatNick.ifBlank { "Аноним" }
        val qs = "action=chat_send&id=${enc(prefs.getInstallId())}&name=${enc(nick)}&platform=Android&text=${enc(text.take(400))}"
        io.execute {
            val raw = httpGet("$ANALYTICS_URL?$qs")
            val ok = try { JSONObject(raw ?: "").optBoolean("ok", false) } catch (_: Exception) { false }
            main.post { onDone(ok) }
        }
    }

    // === АДМИН-ПАНЕЛЬ СТАТИСТИКИ ===
    fun fetchAdminStats(adminKey: String, onResult: (AdminStats?) -> Unit) {
        io.execute {
            val raw = httpGet("$ANALYTICS_URL?action=stats&key=${enc(adminKey)}&t=${System.currentTimeMillis()}")
            val stats = try {
                val r = JSONObject(raw ?: "")
                if (!r.optBoolean("ok")) null else {
                    fun toMap(o: JSONObject?): Map<String, Int> {
                        val map = linkedMapOf<String, Int>()
                        if (o != null) {
                            val keys = o.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                map[k] = o.optInt(k, 0)
                            }
                        }
                        return map.entries.sortedByDescending { it.value }.associate { it.key to it.value }
                    }
                    AdminStats(
                        total = r.optInt("total"),
                        active24h = r.optInt("active24h"),
                        active7d = r.optInt("active7d"),
                        byPlatform = toMap(r.optJSONObject("byPlatform")),
                        byTheme = toMap(r.optJSONObject("byTheme")),
                        byParticles = toMap(r.optJSONObject("byParticles")),
                        byFont = toMap(r.optJSONObject("byFont"))
                    )
                }
            } catch (_: Exception) {
                null
            }
            main.post { onResult(stats) }
        }
    }

    fun clearChatAdmin(adminKey: String, onDone: (Boolean) -> Unit) {
        io.execute {
            val raw = httpGet("$ANALYTICS_URL?action=chat_clear&key=${enc(adminKey)}")
            val ok = try { JSONObject(raw ?: "").optBoolean("ok", false) } catch (_: Exception) { false }
            main.post { onDone(ok) }
        }
    }
}

object AlertsManager {
    private const val CH_CHANGES = "ktmops_changes"
    private const val CH_BELLS = "ktmops_bells"

    private fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CH_CHANGES, "Замены в расписании", NotificationManager.IMPORTANCE_HIGH)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_BELLS, "Звонки и начало пар", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    private fun canNotify(context: Context): Boolean {
        return Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    fun checkAndNotifyChanges(context: Context, bundle: ScheduleBundle) {
        val prefs = ThemePrefs(context)
        if (!prefs.notifyChanges || bundle.changes.isEmpty() || !canNotify(context)) return

        val hash = "${bundle.activeWeek}|${bundle.changes.joinToString(";")}"
        if (hash == prefs.lastNotifiedChangesHash) return
        prefs.lastNotifiedChangesHash = hash

        ensureChannels(context)
        val preview = bundle.changes.take(3).joinToString("\n")
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val pi = PendingIntent.getActivity(
            context, 101, launchIntent ?: Intent(),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, CH_CHANGES)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Изменения в расписании (${bundle.changes.size})")
            .setContentText(bundle.changes.first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(preview))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(2001, notif)
    }

    // Вызывается при фоновом обновлении виджета: предупреждает за 10-15 мин до первой пары или за 3 мин до конца перемены
    fun checkBellReminder(context: Context, state: DayState) {
        val prefs = ThemePrefs(context)
        if (!prefs.notifyBeforeLesson || !canNotify(context)) return
        val sp = context.getSharedPreferences("ktmops_bell_alerts", Context.MODE_PRIVATE)
        val cal = Calendar.getInstance()
        val dayStamp = "${cal.get(Calendar.YEAR)}_${cal.get(Calendar.DAY_OF_YEAR)}"

        val (alertKey, title, body) = when {
            state.mode == "before" && state.remainText.endsWith("мин") -> {
                val mins = state.remainText.filter { it.isDigit() }.toIntOrNull() ?: 99
                if (mins in 5..15) {
                    val room = if (state.roomText.isNotBlank()) " · каб. ${state.roomText}" else ""
                    Triple("${dayStamp}_first", "Скоро 1-я пара (${state.remainText})", "${state.mainTitle}$room")
                } else return
            }
            state.mode == "break" && state.remainText.endsWith("мин") -> {
                val mins = state.remainText.filter { it.isDigit() }.toIntOrNull() ?: 99
                if (mins in 1..3) {
                    Triple("${dayStamp}_brk_${state.highlightPair}", "Перемена заканчивается ($mins мин)", state.nextText)
                } else return
            }
            else -> return
        }

        if (sp.getString("last_bell_key", "") == alertKey) return
        sp.edit().putString("last_bell_key", alertKey).apply()

        ensureChannels(context)
        val notif = NotificationCompat.Builder(context, CH_BELLS)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .build()

        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(2002, notif)
    }
}
