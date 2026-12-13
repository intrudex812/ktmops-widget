package com.intrudex.ktmops

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Calendar

data class LessonItem(
    val num: Int,
    val subject: String,
    val room: String,
    val note: String,
    val teacher: String = "",
    val isOverridden: Boolean = false
) {
    fun hasSubject(): Boolean {
        val s = subject.trim()
        return s.isNotEmpty() && s != "—" && s != "-" && s.lowercase() != "нет" && s.lowercase() != "отмена"
    }

    fun shortSubject(): String {
        if (!hasSubject()) return "—"
        val s = subject.trim()
        val rules = listOf(
            Regex("Основы безопасности и защиты Родины", RegexOption.IGNORE_CASE) to "ОБЗР",
            Regex("Основы проектной деятельности", RegexOption.IGNORE_CASE) to "Проект. деят.",
            Regex("Физическая культура", RegexOption.IGNORE_CASE) to "Физ-ра",
            Regex("Родная литература", RegexOption.IGNORE_CASE) to "Родн. лит-ра",
            Regex("Русский язык", RegexOption.IGNORE_CASE) to "Рус. яз.",
            Regex("Литература", RegexOption.IGNORE_CASE) to "Лит-ра",
            Regex("Информатика", RegexOption.IGNORE_CASE) to "Информ.",
            Regex("Математика", RegexOption.IGNORE_CASE) to "Матем.",
            Regex("Биология", RegexOption.IGNORE_CASE) to "Биология",
            Regex("История", RegexOption.IGNORE_CASE) to "История",
            Regex("Физика", RegexOption.IGNORE_CASE) to "Физика",
            Regex("Химия", RegexOption.IGNORE_CASE) to "Химия",
            Regex("Краеведение", RegexOption.IGNORE_CASE) to "Краевед.",
            Regex("Экология", RegexOption.IGNORE_CASE) to "Экология",
            Regex("Обществознание", RegexOption.IGNORE_CASE) to "Обществ.",
            Regex("География", RegexOption.IGNORE_CASE) to "Географ.",
            Regex("Иностранный язык|Английский язык", RegexOption.IGNORE_CASE) to "Англ. яз.",
            Regex("Индивидуальный проект", RegexOption.IGNORE_CASE) to "Инд. проект"
        )
        for ((rx, short) in rules) {
            if (rx.containsMatchIn(s)) return short
        }
        return if (s.length > 15) s.take(14) + "…" else s
    }

    fun shortNote(): String {
        if (note.isBlank()) return ""
        val n = note.lowercase()
        return when {
            "семестр" in n -> "сем"
            "диф" in n -> "диф"
            "зач" in n -> "зач"
            "экз" in n -> "экз"
            "контр" in n -> "к/р"
            "практ" in n -> "п/р"
            "консульт" in n -> "конс"
            "дистант" in n -> "дист"
            "замен" in n -> "зам"
            else -> note.take(4)
        }
    }
}

data class WeekArchiveEntry(
    val weekKey: String,
    val period: String,
    val days: Map<String, List<LessonItem>>,
    val changes: List<String> = emptyList()
)

data class HomeworkItem(
    val text: String,
    val done: Boolean = false
)

data class ScheduleData(
    val period: String = "",
    val days: Map<String, List<LessonItem>> = emptyMap(),
    val activeWeek: String = "",
    val updatedAt: String = "",
    val changes: List<String> = emptyList(),
    val weeks: Map<String, WeekArchiveEntry> = emptyMap()
) {
    fun forWeek(weekKey: String?): ScheduleData {
        if (weekKey.isNullOrBlank() || weekKey == activeWeek) return this
        val entry = weeks[weekKey] ?: return this
        return copy(period = entry.period, days = entry.days, changes = entry.changes)
    }
}

data class BellSlot(
    val pair: Int,
    val half: Int,
    val startMin: Int,
    val endMin: Int,
    val startStr: String,
    val endStr: String
)

data class BellDisplayRow(
    val title: String,
    val time: String,
    val subNote: String,
    val isBreak: Boolean,
    val isLunch: Boolean = false
)

data class WidgetUiState(
    val mode: String,
    val statusTag: String,
    val heroHeaderLabel: String,
    val period: String,
    val displayDayKey: String,
    val dayLabel: String,
    val badgeText: String,
    val subText: String,
    val roomText: String,
    val teacherText: String,
    val timeWindowText: String,
    val mainTitle: String,
    val noteText: String,
    val ringText: String,
    val ringUnit: String,
    val ringRatio: Float?,
    val nextLabel: String,
    val nextSubj: String,
    val items: List<LessonItem>,
    val activePair: Int?,
    val nextPair: Int?,
    val pastPairs: Set<Int>,
    val isOnline: Boolean,
    val hasLocalOverrides: Boolean,
    val dayStartEnd: String,
    val activeLessonsCount: Int
) {
    val highlightedPair: Int?
        get() = activePair ?: nextPair
}

data class OcrParseResult(
    val success: Boolean,
    val rawText: String,
    val detectedDayKey: String?,
    val lessons: List<LessonItem>,
    val errorMessage: String = ""
)

object ScheduleOverrides {
    private const val PREFS_NAME = "ktmops_schedule_overrides_v1"
    private const val KEY_DAY_OVERRIDES = "day_overrides_json"
    private const val KEY_TEACHER_MAP = "subject_teachers_json"
    private const val KEY_HOMEWORK = "homework_map_json"

    fun loadDayOverrides(context: Context): MutableMap<String, MutableMap<Int, LessonItem>> {
        val result = mutableMapOf<String, MutableMap<Int, LessonItem>>()
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_DAY_OVERRIDES, null) ?: return result
        try {
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val dayKey = keys.next()
                val arr = root.optJSONArray(dayKey) ?: continue
                val map = mutableMapOf<Int, LessonItem>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val num = o.optInt("num", i + 1)
                    map[num] = LessonItem(
                        num = num,
                        subject = o.optString("subject", "—"),
                        room = o.optString("room", ""),
                        note = o.optString("note", ""),
                        teacher = o.optString("teacher", ""),
                        isOverridden = true
                    )
                }
                if (map.isNotEmpty()) result[dayKey] = map
            }
        } catch (_: Exception) {
        }
        return result
    }

    private fun saveDayOverrides(context: Context, map: Map<String, Map<Int, LessonItem>>) {
        val root = JSONObject()
        for ((dayKey, lessonsMap) in map) {
            val arr = JSONArray()
            for (item in lessonsMap.values.sortedBy { it.num }) {
                arr.put(JSONObject().apply {
                    put("num", item.num)
                    put("subject", item.subject)
                    put("room", item.room)
                    put("note", item.note)
                    put("teacher", item.teacher)
                })
            }
            if (arr.length() > 0) root.put(dayKey, arr)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_DAY_OVERRIDES, root.toString())
            .apply()
    }

    fun setLessonOverride(context: Context, dayKey: String, item: LessonItem) {
        val all = loadDayOverrides(context)
        val dayMap = all.getOrPut(dayKey) { mutableMapOf() }
        dayMap[item.num] = item.copy(isOverridden = true)
        saveDayOverrides(context, all)
        if (item.hasSubject() && item.teacher.isNotBlank()) {
            saveTeacherForSubject(context, item.subject, item.teacher)
        }
    }

    fun setDayLessons(context: Context, dayKey: String, lessons: List<LessonItem>) {
        val all = loadDayOverrides(context)
        val dayMap = all.getOrPut(dayKey) { mutableMapOf() }
        for (item in lessons) {
            dayMap[item.num] = item.copy(isOverridden = true)
            if (item.hasSubject() && item.teacher.isNotBlank()) {
                saveTeacherForSubject(context, item.subject, item.teacher)
            }
        }
        saveDayOverrides(context, all)
    }

    fun clearLessonOverride(context: Context, dayKey: String, pairNum: Int) {
        val all = loadDayOverrides(context)
        all[dayKey]?.remove(pairNum)
        if (all[dayKey]?.isEmpty() == true) all.remove(dayKey)
        saveDayOverrides(context, all)
    }

    fun clearDayOverrides(context: Context, dayKey: String) {
        val all = loadDayOverrides(context)
        all.remove(dayKey)
        saveDayOverrides(context, all)
    }

    fun clearAllOverrides(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .remove(KEY_DAY_OVERRIDES)
            .apply()
    }

    fun hasAnyOverrides(context: Context): Boolean = loadDayOverrides(context).isNotEmpty()

    fun hasOverridesForDay(context: Context, dayKey: String): Boolean {
        return loadDayOverrides(context)[dayKey]?.isNotEmpty() == true
    }

    fun loadTeacherMap(context: Context): MutableMap<String, String> {
        val result = mutableMapOf<String, String>()
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_TEACHER_MAP, null) ?: return result
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k, "").trim()
                if (v.isNotEmpty()) result[k] = v
            }
        } catch (_: Exception) {
        }
        return result
    }

    fun saveTeacherForSubject(context: Context, subject: String, teacher: String) {
        val key = normalizeSubjectKey(subject)
        if (key.isEmpty()) return
        val map = loadTeacherMap(context)
        val cleanTeacher = teacher.trim()
        if (cleanTeacher.isEmpty()) {
            map.remove(key)
        } else {
            map[key] = cleanTeacher
        }
        val obj = JSONObject()
        for ((k, v) in map) obj.put(k, v)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_TEACHER_MAP, obj.toString())
            .apply()
    }

    fun findTeacherForSubject(teacherMap: Map<String, String>, subject: String): String {
        val key = normalizeSubjectKey(subject)
        if (key.isEmpty()) return ""
        teacherMap[key]?.let { return it }
        for ((k, v) in teacherMap) {
            if (k.contains(key) || key.contains(k)) return v
        }
        return ""
    }

    private fun hwKey(weekKey: String, dayKey: String, pairNum: Int): String {
        val wk = weekKey.ifBlank { "cur" }
        return "${wk}_${dayKey}_${pairNum}"
    }

    fun getHomework(context: Context, weekKey: String, dayKey: String, pairNum: Int): HomeworkItem? {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_HOMEWORK, null) ?: return null
        return try {
            val obj = JSONObject(raw).optJSONObject(hwKey(weekKey, dayKey, pairNum)) ?: return null
            val txt = obj.optString("text", "").trim()
            if (txt.isEmpty()) null else HomeworkItem(txt, obj.optBoolean("done", false))
        } catch (_: Exception) {
            null
        }
    }

    fun saveHomework(context: Context, weekKey: String, dayKey: String, pairNum: Int, item: HomeworkItem?) {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val root = try { JSONObject(sp.getString(KEY_HOMEWORK, "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        val k = hwKey(weekKey, dayKey, pairNum)
        if (item == null || item.text.isBlank()) {
            root.remove(k)
        } else {
            root.put(k, JSONObject().put("text", item.text.trim()).put("done", item.done))
        }
        sp.edit().putString(KEY_HOMEWORK, root.toString()).apply()
    }

    private fun normalizeSubjectKey(subject: String): String {
        return subject.trim().lowercase().replace(Regex("[^а-яёa-z0-9]+"), " ").trim()
    }
}

object ScheduleEngine {
    const val DEFAULT_JSON_URL = "https://raw.githubusercontent.com/intrudex812/raspisanie/main/schedule.json"
    const val FALLBACK_JSON_URL = "https://intrudex812.github.io/raspisanie/schedule.json"

    val bellSlots = listOf(
        BellSlot(1, 1, 9 * 60, 9 * 60 + 40, "09:00", "09:40"),
        BellSlot(1, 2, 9 * 60 + 45, 10 * 60 + 25, "09:45", "10:25"),
        BellSlot(2, 1, 10 * 60 + 35, 11 * 60 + 15, "10:35", "11:15"),
        BellSlot(2, 2, 11 * 60 + 20, 12 * 60, "11:20", "12:00"),
        BellSlot(3, 1, 12 * 60 + 30, 13 * 60 + 10, "12:30", "13:10"),
        BellSlot(3, 2, 13 * 60 + 15, 13 * 60 + 55, "13:15", "13:55"),
        BellSlot(4, 1, 14 * 60 + 5, 14 * 60 + 45, "14:05", "14:45"),
        BellSlot(4, 2, 14 * 60 + 50, 15 * 60 + 30, "14:50", "15:30"),
        BellSlot(5, 0, 15 * 60 + 40, 17 * 60, "15:40", "17:00"),
        BellSlot(6, 0, 17 * 60 + 5, 18 * 60 + 25, "17:05", "18:25"),
        BellSlot(7, 0, 18 * 60 + 30, 19 * 60 + 50, "18:30", "19:50")
    )

    val fullBellDisplayRows = listOf(
        BellDisplayRow("1 пара", "09:00–09:40  /  09:45–10:25", "5 мин внутри пары", isBreak = false),
        BellDisplayRow("Перемена", "10:25–10:35", "10 мин", isBreak = true),
        BellDisplayRow("2 пара", "10:35–11:15  /  11:20–12:00", "5 мин внутри пары", isBreak = false),
        BellDisplayRow("Большая перемена (обед)", "12:00–12:30", "30 мин", isBreak = true, isLunch = true),
        BellDisplayRow("3 пара", "12:30–13:10  /  13:15–13:55", "5 мин внутри пары", isBreak = false),
        BellDisplayRow("Перемена", "13:55–14:05", "10 мин", isBreak = true),
        BellDisplayRow("4 пара", "14:05–14:45  /  14:50–15:30", "5 мин внутри пары", isBreak = false),
        BellDisplayRow("Перемена", "15:30–15:40", "10 мин", isBreak = true),
        BellDisplayRow("5 пара", "15:40–17:00", "без деления", isBreak = false),
        BellDisplayRow("Перемена", "17:00–17:05", "5 мин", isBreak = true),
        BellDisplayRow("6 пара", "17:05–18:25", "без деления", isBreak = false),
        BellDisplayRow("Перемена", "18:25–18:30", "5 мин", isBreak = true),
        BellDisplayRow("7 пара", "18:30–19:50", "без деления", isBreak = false)
    )

    val weekDays = listOf(
        "mon" to "ПН",
        "tue" to "ВТ",
        "wed" to "СР",
        "thu" to "ЧТ",
        "fri" to "ПТ",
        "sat" to "СБ"
    )

    val fullDayNames = mapOf(
        "sun" to "ВОСКРЕСЕНЬЕ",
        "mon" to "ПОНЕДЕЛЬНИК",
        "tue" to "ВТОРНИК",
        "wed" to "СРЕДА",
        "thu" to "ЧЕТВЕРГ",
        "fri" to "ПЯТНИЦА",
        "sat" to "СУББОТА"
    )

    private val dayKeys = arrayOf("sun", "mon", "tue", "wed", "thu", "fri", "sat")

    fun todayKey(now: Calendar = Calendar.getInstance()): String {
        val idx = (now.get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)
        return dayKeys[idx]
    }

    fun pairStartStr(pair: Int): String = bellSlots.firstOrNull { it.pair == pair }?.startStr ?: ""
    fun pairEndStr(pair: Int): String = bellSlots.lastOrNull { it.pair == pair }?.endStr ?: ""

    fun pairTimeRange(pair: Int): String {
        val slots = bellSlots.filter { it.pair == pair }
        if (slots.isEmpty()) return ""
        return "${slots.first().startStr}–${slots.last().endStr}"
    }

    fun pairDetailedTime(pair: Int): String {
        val slots = bellSlots.filter { it.pair == pair }
        if (slots.isEmpty()) return ""
        return if (slots.size == 2) {
            "1-я пол.: ${slots[0].startStr}–${slots[0].endStr}\nПеремена: ${slots[0].endStr}–${slots[1].startStr} (5 мин)\n2-я пол.: ${slots[1].startStr}–${slots[1].endStr}"
        } else {
            "Время пары: ${slots[0].startStr}–${slots[0].endStr}"
        }
    }

    private fun parseDaysObject(daysObj: JSONObject?): Map<String, List<LessonItem>> {
        val result = mutableMapOf<String, List<LessonItem>>()
        if (daysObj == null) return result
        for (key in dayKeys) {
            val arr = daysObj.optJSONArray(key) ?: continue
            val list = mutableListOf<LessonItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(
                    LessonItem(
                        num = obj.optInt("num", i + 1),
                        subject = obj.optString("subject", "—"),
                        room = obj.optString("room", ""),
                        note = obj.optString("note", ""),
                        teacher = obj.optString("teacher", ""),
                        isOverridden = false
                    )
                )
            }
            result[key] = list.sortedBy { it.num }
        }
        return result
    }

    private fun parseStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
    }

    fun parseSchedule(rawJson: String?): ScheduleData {
        if (rawJson.isNullOrBlank()) return ScheduleData()
        return try {
            val root = JSONObject(rawJson)
            val period = root.optString("period", "")
            val activeWeek = root.optString("active_week", "")
            val updatedAt = root.optString("updated_at", "")
            val changes = parseStringArray(root.optJSONArray("changes"))
            val days = parseDaysObject(root.optJSONObject("days"))

            val weeksMap = linkedMapOf<String, WeekArchiveEntry>()
            val weeksObj = root.optJSONObject("weeks")
            if (weeksObj != null) {
                val sortedKeys = weeksObj.keys().asSequence().toList().sorted()
                for (k in sortedKeys) {
                    val wObj = weeksObj.optJSONObject(k) ?: continue
                    weeksMap[k] = WeekArchiveEntry(
                        weekKey = k,
                        period = wObj.optString("period", k),
                        days = parseDaysObject(wObj.optJSONObject("days")),
                        changes = parseStringArray(wObj.optJSONArray("changes"))
                    )
                }
            }
            ScheduleData(
                period = period,
                days = days,
                activeWeek = activeWeek,
                updatedAt = updatedAt,
                changes = changes,
                weeks = weeksMap
            )
        } catch (_: Exception) {
            ScheduleData()
        }
    }

    fun mergeWithOverrides(context: Context, base: ScheduleData): ScheduleData {
        val overrides = ScheduleOverrides.loadDayOverrides(context)
        val teacherMap = ScheduleOverrides.loadTeacherMap(context)
        val mergedDays = mutableMapOf<String, List<LessonItem>>()

        for (key in dayKeys) {
            val baseList = base.days[key].orEmpty()
            val dayOv = overrides[key].orEmpty()
            if (baseList.isEmpty() && dayOv.isEmpty()) continue

            val byNum = baseList.associateBy { it.num }.toMutableMap()
            for ((num, ovItem) in dayOv) {
                byNum[num] = ovItem
            }

            val enriched = byNum.values.sortedBy { it.num }.map { item ->
                if (item.hasSubject() && item.teacher.isBlank()) {
                    val found = ScheduleOverrides.findTeacherForSubject(teacherMap, item.subject)
                    if (found.isNotBlank()) item.copy(teacher = found) else item
                } else {
                    item
                }
            }
            mergedDays[key] = enriched
        }
        return base.copy(days = mergedDays)
    }

    fun dayItemsForKey(daysMap: Map<String, List<LessonItem>>, dayKey: String): List<LessonItem> {
        val raw = daysMap[dayKey].orEmpty()
        val byNum = raw.associateBy { it.num }
        val maxActive = raw.filter { it.hasSubject() }.maxOfOrNull { it.num } ?: 4
        val maxP = maxOf(4, minOf(7, maxActive))
        return (1..maxP).map { p -> byNum[p] ?: LessonItem(p, "—", "", "") }
    }

    private fun pairApproachPhrase(pair: Int): String {
        return if (pair == 2) "Ко 2-й паре" else "К $pair-й паре"
    }

    fun computeState(
        data: ScheduleData,
        isOnline: Boolean,
        hasLocalOverrides: Boolean = false,
        now: Calendar = Calendar.getInstance()
    ): WidgetUiState {
        val daysMap = data.days
        val dow = (now.get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)
        val nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)

        fun activeSlotsFor(items: List<LessonItem>): List<BellSlot> {
            val activePairs = items.filter { it.hasSubject() }.map { it.num }.toSet()
            return bellSlots.filter { it.pair in activePairs }
        }

        val todayItems = dayItemsForKey(daysMap, dayKeys[dow])
        val todaySlots = activeSlotsFor(todayItems)

        var mode = "done"
        var currentSlot: BellSlot? = null
        var nextSlot: BellSlot? = null
        var prevSlot: BellSlot? = null

        if (dow == 0 || todaySlots.isEmpty()) {
            mode = "weekend"
        } else {
            val firstStart = todaySlots.first().startMin
            val lastEnd = todaySlots.last().endMin
            if (nowMin < firstStart) {
                mode = "before"
                nextSlot = todaySlots.first()
            } else if (nowMin >= lastEnd) {
                mode = "done"
            } else {
                for (i in todaySlots.indices) {
                    val s = todaySlots[i]
                    if (nowMin in s.startMin until s.endMin) {
                        mode = "lesson"
                        currentSlot = s
                        nextSlot = todaySlots.getOrNull(i + 1)
                        break
                    }
                    val nxt = todaySlots.getOrNull(i + 1)
                    if (nxt != null && nowMin in s.endMin until nxt.startMin) {
                        mode = "break"
                        prevSlot = s
                        nextSlot = nxt
                        break
                    }
                }
            }
        }

        var displayDow = dow
        var displayItems = todayItems
        var dayOffset = 0

        if (mode == "done" || mode == "weekend") {
            for (offset in 1..7) {
                val candDow = (dow + offset) % 7
                val candItems = dayItemsForKey(daysMap, dayKeys[candDow])
                val candSlots = activeSlotsFor(candItems)
                if (candSlots.isNotEmpty()) {
                    mode = "nextday"
                    displayDow = candDow
                    displayItems = candItems
                    dayOffset = offset
                    nextSlot = candSlots.first()
                    break
                }
            }
        }

        val displayKey = dayKeys[displayDow]
        val displayDayName = fullDayNames[displayKey] ?: ""
        val byNum = displayItems.associateBy { it.num }
        val displayActiveSlots = activeSlotsFor(displayItems)
        val activeLessonsCount = displayItems.count { it.hasSubject() }
        val dayStartEnd = if (displayActiveSlots.isNotEmpty()) {
            "${displayActiveSlots.first().startStr}–${displayActiveSlots.last().endStr}"
        } else {
            "Свободный день"
        }

        val dayLabel = if (mode == "nextday" && dayOffset == 1) {
            "ЗАВТРА · $displayDayName"
        } else {
            displayDayName
        }

        val pastSet = mutableSetOf<Int>()
        if (mode != "nextday") {
            for (it in displayItems) {
                if (!it.hasSubject()) continue
                val isAct = mode == "lesson" && currentSlot?.pair == it.num
                val isNxt = (mode == "break" || mode == "before") && nextSlot?.pair == it.num
                if (!isAct && !isNxt) {
                    if (mode == "done") pastSet.add(it.num)
                    else if (mode == "lesson" && currentSlot != null && it.num < currentSlot.pair) pastSet.add(it.num)
                    else if (mode == "break" && nextSlot != null && it.num < nextSlot.pair) pastSet.add(it.num)
                }
            }
        }

        return when (mode) {
            "nextday" -> {
                val targetPair = nextSlot!!.pair
                val item = byNum[targetPair]!!
                val statusTag = if (dayOffset == 1) "ЗАВТРА" else "БЛИЖАЙШАЯ"
                WidgetUiState(
                    mode = mode,
                    statusTag = statusTag,
                    heroHeaderLabel = "$statusTag · $displayDayName",
                    period = data.period,
                    displayDayKey = displayKey,
                    dayLabel = dayLabel,
                    badgeText = "ПАРА $targetPair",
                    subText = if (item.room.isNotBlank()) "· каб. ${item.room}" else "",
                    roomText = item.room,
                    teacherText = item.teacher,
                    timeWindowText = pairTimeRange(targetPair),
                    mainTitle = item.shortSubject(),
                    noteText = item.note,
                    ringText = nextSlot.startStr,
                    ringUnit = "СТАРТ",
                    ringRatio = 1f,
                    nextLabel = "Старт в ${nextSlot.startStr}",
                    nextSubj = pairApproachPhrase(targetPair),
                    items = displayItems,
                    activePair = null,
                    nextPair = targetPair,
                    pastPairs = emptySet(),
                    isOnline = isOnline,
                    hasLocalOverrides = hasLocalOverrides,
                    dayStartEnd = dayStartEnd,
                    activeLessonsCount = activeLessonsCount
                )
            }
            "before" -> {
                val targetPair = nextSlot!!.pair
                val item = byNum[targetPair]!!
                val diff = (nextSlot.startMin - nowMin).coerceAtLeast(1)
                val showClock = diff > 99
                WidgetUiState(
                    mode = mode,
                    statusTag = "СКОРО СТАРТ",
                    heroHeaderLabel = "СКОРО СТАРТ · $displayDayName",
                    period = data.period,
                    displayDayKey = displayKey,
                    dayLabel = dayLabel,
                    badgeText = "ПАРА $targetPair",
                    subText = if (item.room.isNotBlank()) "· каб. ${item.room} · в ${nextSlot.startStr}" else "· в ${nextSlot.startStr}",
                    roomText = item.room,
                    teacherText = item.teacher,
                    timeWindowText = pairTimeRange(targetPair),
                    mainTitle = item.shortSubject(),
                    noteText = item.note,
                    ringText = if (showClock) nextSlot.startStr else diff.toString(),
                    ringUnit = if (showClock) "СТАРТ" else "МИН",
                    ringRatio = if (showClock) 1f else (diff / maxOf(diff, 30).toFloat()).coerceIn(0f, 1f),
                    nextLabel = "${pairApproachPhrase(targetPair)}:",
                    nextSubj = "через $diff мин",
                    items = displayItems,
                    activePair = null,
                    nextPair = targetPair,
                    pastPairs = pastSet,
                    isOnline = isOnline,
                    hasLocalOverrides = hasLocalOverrides,
                    dayStartEnd = dayStartEnd,
                    activeLessonsCount = activeLessonsCount
                )
            }
            "lesson" -> {
                val cur = currentSlot!!
                val item = byNum[cur.pair]!!
                val remain = (cur.endMin - nowMin).coerceAtLeast(0)
                val total = (cur.endMin - cur.startMin).coerceAtLeast(1)
                val halfStr = if (cur.half > 0) " (${cur.half}/2)" else ""
                val nextText = when {
                    nextSlot == null -> "Домой"
                    nextSlot.pair == cur.pair -> "2-я пол. (${nextSlot.startStr})"
                    else -> {
                        val nItem = byNum[nextSlot.pair]
                        val nName = nItem?.shortSubject() ?: "—"
                        if (!nItem?.room.isNullOrBlank()) "$nName (${nItem!!.room})" else nName
                    }
                }
                WidgetUiState(
                    mode = mode,
                    statusTag = "ИДЁТ ПАРА",
                    heroHeaderLabel = "ИДЁТ ПАРА · $displayDayName",
                    period = data.period,
                    displayDayKey = displayKey,
                    dayLabel = dayLabel,
                    badgeText = "ПАРА ${cur.pair}$halfStr",
                    subText = if (item.room.isNotBlank()) "· каб. ${item.room} · до ${cur.endStr}" else "· до ${cur.endStr}",
                    roomText = item.room,
                    teacherText = item.teacher,
                    timeWindowText = "${cur.startStr}–${cur.endStr}",
                    mainTitle = item.shortSubject(),
                    noteText = item.note,
                    ringText = remain.toString(),
                    ringUnit = "МИН",
                    ringRatio = (remain / total.toFloat()).coerceIn(0f, 1f),
                    nextLabel = if (nextSlot?.pair == cur.pair) "Перерыв 5 мин:" else "Далее:",
                    nextSubj = nextText,
                    items = displayItems,
                    activePair = cur.pair,
                    nextPair = null,
                    pastPairs = pastSet,
                    isOnline = isOnline,
                    hasLocalOverrides = hasLocalOverrides,
                    dayStartEnd = dayStartEnd,
                    activeLessonsCount = activeLessonsCount
                )
            }
            "break" -> {
                val prev = prevSlot!!
                val nxt = nextSlot!!
                val remain = (nxt.startMin - nowMin).coerceAtLeast(0)
                val total = (nxt.startMin - prev.endMin).coerceAtLeast(1)
                val nItem = byNum[nxt.pair]!!
                val nextText = if (prev.pair == nxt.pair) {
                    "${nItem.shortSubject()} (2/2)"
                } else {
                    if (nItem.room.isNotBlank()) "${nItem.shortSubject()} (${nItem.room})" else nItem.shortSubject()
                }
                val tag = if (total <= 5) "5-МИНУТКА" else "ПЕРЕМЕНА"
                WidgetUiState(
                    mode = mode,
                    statusTag = tag,
                    heroHeaderLabel = "$tag · $displayDayName",
                    period = data.period,
                    displayDayKey = displayKey,
                    dayLabel = dayLabel,
                    badgeText = tag,
                    subText = if (nItem.room.isNotBlank()) "· каб. ${nItem.room} · в ${nxt.startStr}" else "· звонок в ${nxt.startStr}",
                    roomText = nItem.room,
                    teacherText = nItem.teacher,
                    timeWindowText = "${prev.endStr}–${nxt.startStr}",
                    mainTitle = "Перемена",
                    noteText = if (nItem.note.isNotBlank()) "Далее: ${nItem.note}" else "",
                    ringText = remain.toString(),
                    ringUnit = "МИН",
                    ringRatio = (remain / total.toFloat()).coerceIn(0f, 1f),
                    nextLabel = if (prev.pair == nxt.pair) "Продолжение:" else "Далее:",
                    nextSubj = nextText,
                    items = displayItems,
                    activePair = null,
                    nextPair = nxt.pair,
                    pastPairs = pastSet,
                    isOnline = isOnline,
                    hasLocalOverrides = hasLocalOverrides,
                    dayStartEnd = dayStartEnd,
                    activeLessonsCount = activeLessonsCount
                )
            }
            else -> {
                WidgetUiState(
                    mode = mode,
                    statusTag = "ВЫХОДНОЙ",
                    heroHeaderLabel = "ВЫХОДНОЙ · $displayDayName",
                    period = data.period,
                    displayDayKey = displayKey,
                    dayLabel = dayLabel,
                    badgeText = "ВЫХОДНОЙ",
                    subText = "",
                    roomText = "",
                    teacherText = "",
                    timeWindowText = "",
                    mainTitle = "Пар нет",
                    noteText = "",
                    ringText = "—",
                    ringUnit = "",
                    ringRatio = 0f,
                    nextLabel = "Отдых",
                    nextSubj = "Свободный день",
                    items = displayItems,
                    activePair = null,
                    nextPair = null,
                    pastPairs = emptySet(),
                    isOnline = isOnline,
                    hasLocalOverrides = hasLocalOverrides,
                    dayStartEnd = dayStartEnd,
                    activeLessonsCount = activeLessonsCount
                )
            }
        }
    }
}

object SchedulePhotoOcr {
    private val knownSubjects = listOf(
        "Основы безопасности и защиты Родины",
        "Основы проектной деятельности",
        "Физическая культура",
        "Родная литература",
        "Русский язык",
        "Литература",
        "Информатика",
        "Математика",
        "Биология",
        "История",
        "Физика",
        "Химия",
        "Краеведение",
        "Экология",
        "Обществознание",
        "География",
        "Английский язык",
        "Иностранный язык",
        "Индивидуальный проект"
    )

    private val noteKeywords = listOf(
        Regex("диф(?:ференцированный|\\.)?\\s*зач[её]т", RegexOption.IGNORE_CASE) to "диф. зачёт",
        Regex("семестров(?:ая|ой|ое)", RegexOption.IGNORE_CASE) to "семестровая",
        Regex("экзамен", RegexOption.IGNORE_CASE) to "экзамен",
        Regex("зач[её]т", RegexOption.IGNORE_CASE) to "зачёт",
        Regex("контрольн(?:ая|ой)", RegexOption.IGNORE_CASE) to "контрольная",
        Regex("практическ(?:ая|ой)", RegexOption.IGNORE_CASE) to "практическая",
        Regex("консультац(?:ия|ии)", RegexOption.IGNORE_CASE) to "консультация",
        Regex("дистант|онлайн", RegexOption.IGNORE_CASE) to "дистант",
        Regex("замен[аы]", RegexOption.IGNORE_CASE) to "замена"
    )

    fun recognizeFromSavedPhoto(context: Context): OcrParseResult {
        val bmp = ThemePrefs.loadImageBitmap(context, ThemePrefs.FILE_SCHEDULE_PHOTO, maxDim = 1280)
            ?: return OcrParseResult(false, "", null, emptyList(), "Фото расписания не найдено")

        val cfg = ThemePrefs.load(context)
        val baos = ByteArrayOutputStream()
        var quality = 82
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        while (baos.size() > 850_000 && quality > 40) {
            baos.reset()
            quality -= 12
            bmp.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        }
        bmp.recycle()

        val b64 = "data:image/jpeg;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

        return try {
            val url = URL("https://api.ocr.space/parse/image")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 25000
                doOutput = true
                setRequestProperty("apikey", cfg.ocrApiKey)
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            }

            val postBody = buildString {
                append("language=rus")
                append("&isOverlayRequired=false")
                append("&isTable=true")
                append("&scale=true")
                append("&OCREngine=2")
                append("&base64Image=").append(URLEncoder.encode(b64, "UTF-8"))
            }

            conn.outputStream.use { it.write(postBody.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()

            if (code !in 200..299 || resp.isBlank()) {
                return OcrParseResult(false, "", null, emptyList(), "Сервер OCR вернул код $code")
            }

            val root = JSONObject(resp)
            if (root.optBoolean("IsErroredOnProcessing", false)) {
                val msgArr = root.optJSONArray("ErrorMessage")
                val err = msgArr?.optString(0)?.takeIf { it.isNotBlank() } ?: "Ошибка распознавания фото"
                return OcrParseResult(false, "", null, emptyList(), err)
            }

            val parsedArr = root.optJSONArray("ParsedResults")
            val rawText = buildString {
                if (parsedArr != null) {
                    for (i in 0 until parsedArr.length()) {
                        append(parsedArr.optJSONObject(i)?.optString("ParsedText", "").orEmpty())
                        append("\n")
                    }
                }
            }.trim()

            if (rawText.isBlank()) {
                return OcrParseResult(false, "", null, emptyList(), "Текст на фото не обнаружен")
            }

            parseRecognizedText(rawText)
        } catch (e: Exception) {
            OcrParseResult(false, "", null, emptyList(), "Нет связи с OCR: ${e.localizedMessage ?: "ошибка сети"}")
        }
    }

    fun parseRecognizedText(rawText: String): OcrParseResult {
        val lowerAll = rawText.lowercase()
        val detectedDay = when {
            "понедельник" in lowerAll -> "mon"
            "вторник" in lowerAll -> "tue"
            "сред" in lowerAll -> "wed"
            "четверг" in lowerAll -> "thu"
            "пятниц" in lowerAll -> "fri"
            "суббот" in lowerAll -> "sat"
            else -> null
        }

        val byPair = mutableMapOf<Int, LessonItem>()
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }

        var autoPairNum = 1
        for (line in lines) {
            if (line.length < 2) continue
            val low = line.lowercase()
            if (low.startsWith("расписание") || low.startsWith("изменения") || low.startsWith("группа")) continue

            var pairNum: Int? = null
            var content = line

            val numMatch = Regex("^([1-7])\\s*(?:пара|п\\.?|[.)\\-–:])\\s*(.+)$", RegexOption.IGNORE_CASE).find(line)
            if (numMatch != null) {
                pairNum = numMatch.groupValues[1].toIntOrNull()
                content = numMatch.groupValues[2].trim()
            } else {
                when {
                    Regex("0?9[:.]00").containsMatchIn(line) -> pairNum = 1
                    Regex("10[:.]35").containsMatchIn(line) -> pairNum = 2
                    Regex("12[:.]30").containsMatchIn(line) -> pairNum = 3
                    Regex("14[:.]05").containsMatchIn(line) -> pairNum = 4
                    Regex("15[:.]40").containsMatchIn(line) -> pairNum = 5
                    Regex("17[:.]05").containsMatchIn(line) -> pairNum = 6
                    Regex("18[:.]30").containsMatchIn(line) -> pairNum = 7
                }
                if (pairNum != null) {
                    content = line.replace(Regex("\\d{1,2}[:.]\\d{2}\\s*[-–]?\\s*(\\d{1,2}[:.]\\d{2})?"), "").trim()
                }
            }

            val matchedKnown = knownSubjects.firstOrNull { subj ->
                low.contains(subj.lowercase().take(6))
            }
            if (pairNum == null && matchedKnown != null && autoPairNum <= 7) {
                pairNum = autoPairNum++
            }
            if (pairNum == null || pairNum !in 1..7) continue

            if (Regex("^(—|-|нет|отмен|пусто)", RegexOption.IGNORE_CASE).containsMatchIn(content)) {
                byPair[pairNum] = LessonItem(pairNum, "—", "", "", "", isOverridden = true)
                continue
            }

            val notes = mutableListOf<String>()
            for ((rx, label) in noteKeywords) {
                if (rx.containsMatchIn(content) && label !in notes) {
                    notes.add(label)
                    content = rx.replace(content, " ")
                }
            }

            var teacher = ""
            val parenMatch = Regex("\\(([^)]{3,40})\\)").find(content)
            if (parenMatch != null) {
                teacher = parenMatch.groupValues[1].trim()
                content = content.replace(parenMatch.value, " ")
            } else {
                val fioMatch = Regex("([А-ЯЁ][а-яё]{2,}\\s+[А-ЯЁ]\\.\\s*[А-ЯЁ]\\.)").find(content)
                if (fioMatch != null) {
                    teacher = fioMatch.groupValues[1].trim()
                    content = content.replace(fioMatch.value, " ")
                }
            }

            var room = ""
            val roomExplicit = Regex("(?:каб\\.?|к\\.|ауд\\.?)\\s*(\\d{1,3}[а-яa-z]?|с\\.?з\\.?)", RegexOption.IGNORE_CASE).find(content)
            if (roomExplicit != null) {
                room = roomExplicit.groupValues[1].trim()
                content = content.replace(roomExplicit.value, " ")
            } else {
                val roomTrail = Regex("(?:\\s|^)(с\\.?з\\.?|\\d{1,3})\\s*$", RegexOption.IGNORE_CASE).find(content)
                if (roomTrail != null) {
                    room = roomTrail.groupValues[1].trim()
                    content = content.substring(0, roomTrail.range.first).trim()
                }
            }

            var subjClean = content.replace(Regex("\\s+"), " ").trim(' ', ',', '.', '-', '–', ':')
            if (matchedKnown != null && subjClean.length <= matchedKnown.length + 4) {
                subjClean = matchedKnown
            }
            if (subjClean.isBlank()) subjClean = "—"

            byPair[pairNum] = LessonItem(
                num = pairNum,
                subject = subjClean,
                room = room,
                note = notes.joinToString(", "),
                teacher = teacher,
                isOverridden = true
            )
            if (pairNum >= autoPairNum) autoPairNum = pairNum + 1
        }

        val finalLessons = byPair.values.sortedBy { it.num }
        return OcrParseResult(
            success = true,
            rawText = rawText,
            detectedDayKey = detectedDay,
            lessons = finalLessons,
            errorMessage = if (finalLessons.isEmpty()) "Текст прочитан, но пары не определились — можно поправить вручную" else ""
        )
    }
}
