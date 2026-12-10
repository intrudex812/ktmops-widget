package com.intrudex.ktmops

import android.graphics.Color
import org.json.JSONObject
import java.util.Calendar

data class LessonItem(
    val num: Int,
    val subject: String,
    val room: String,
    val note: String
) {
    fun hasSubject(): Boolean {
        val s = subject.trim()
        return s.isNotEmpty() && s != "—" && s != "-" && s.lowercase() != "нет"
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
            Regex("Экология", RegexOption.IGNORE_CASE) to "Экология"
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
            else -> note.take(4)
        }
    }
}

data class ScheduleData(
    val period: String = "",
    val days: Map<String, List<LessonItem>> = emptyMap()
)

data class BellSlot(
    val pair: Int,
    val half: Int,
    val startMin: Int,
    val endMin: Int,
    val startStr: String,
    val endStr: String
)

data class WidgetPalette(
    val primary: Int,
    val secondary: Int,
    val tertiary: Int,
    val titleColor: Int
)

data class WidgetUiState(
    val mode: String,
    val statusTag: String,
    val period: String,
    val displayDayKey: String,
    val dayLabel: String,
    val badgeText: String,
    val subText: String,
    val roomText: String,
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
    val palette: WidgetPalette,
    val isOnline: Boolean,
    val dayStartEnd: String,
    val activeLessonsCount: Int
) {
    // Гарантирует подсветку строго ОДНОЙ пары в любой момент времени
    val highlightedPair: Int?
        get() = activePair ?: nextPair
}

object ScheduleEngine {
    const val JSON_URL = "https://intrudex812.github.io/raspisanie/schedule.json"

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

    fun pairStartStr(pair: Int): String {
        return bellSlots.firstOrNull { it.pair == pair }?.startStr ?: ""
    }

    fun pairEndStr(pair: Int): String {
        return bellSlots.lastOrNull { it.pair == pair }?.endStr ?: ""
    }

    fun pairTimeRange(pair: Int): String {
        val slots = bellSlots.filter { it.pair == pair }
        if (slots.isEmpty()) return ""
        return "${slots.first().startStr} – ${slots.last().endStr}"
    }

    fun paletteForMode(mode: String): WidgetPalette {
        return when (mode) {
            "break", "before" -> WidgetPalette(
                primary = Color.parseColor("#34D399"),
                secondary = Color.parseColor("#06B6D4"),
                tertiary = Color.parseColor("#10B981"),
                titleColor = if (mode == "break") Color.parseColor("#A7F3D0") else Color.WHITE
            )
            "nextday" -> WidgetPalette(
                primary = Color.parseColor("#818CF8"),
                secondary = Color.parseColor("#38BDF8"),
                tertiary = Color.parseColor("#C084FC"),
                titleColor = Color.WHITE
            )
            "lesson" -> WidgetPalette(
                primary = Color.parseColor("#22D3EE"),
                secondary = Color.parseColor("#6366F1"),
                tertiary = Color.parseColor("#A855F7"),
                titleColor = Color.WHITE
            )
            else -> WidgetPalette(
                primary = Color.parseColor("#A78BFA"),
                secondary = Color.parseColor("#3B82F6"),
                tertiary = Color.parseColor("#EC4899"),
                titleColor = Color.WHITE
            )
        }
    }

    fun parseSchedule(rawJson: String?): ScheduleData {
        if (rawJson.isNullOrBlank()) return ScheduleData()
        val result = mutableMapOf<String, List<LessonItem>>()
        var period = ""
        try {
            val root = JSONObject(rawJson)
            period = root.optString("period", "")
            val daysObj = root.optJSONObject("days") ?: return ScheduleData(period, result)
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
                            note = obj.optString("note", "")
                        )
                    )
                }
                result[key] = list.sortedBy { it.num }
            }
        } catch (_: Exception) {
        }
        return ScheduleData(period = period, days = result)
    }

    fun dayItemsForKey(daysMap: Map<String, List<LessonItem>>, dayKey: String): List<LessonItem> {
        val raw = daysMap[dayKey].orEmpty()
        val byNum = raw.associateBy { it.num }
        val maxP = maxOf(4, raw.maxOfOrNull { it.num } ?: 4)
        return (1..maxP).map { p -> byNum[p] ?: LessonItem(p, "—", "", "") }
    }

    private fun pairApproachPhrase(pair: Int): String {
        return if (pair == 2) "Ко 2-й паре" else "К $pair-й паре"
    }

    fun computeState(
        data: ScheduleData,
        isOnline: Boolean,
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
            "${displayActiveSlots.first().startStr} – ${displayActiveSlots.last().endStr}"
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

        val palette = paletteForMode(mode)

        return when (mode) {
            "nextday" -> {
                val targetPair = nextSlot!!.pair
                val item = byNum[targetPair]!!
                WidgetUiState(
                    mode = mode,
                    statusTag = if (dayOffset == 1) "ЗАВТРА" else "БЛИЖАЙШАЯ",
                    period = data.period,
                    displayDayKey = displayKey,
                    dayLabel = dayLabel,
                    badgeText = "ПАРА $targetPair",
                    subText = if (item.room.isNotBlank()) "· каб. ${item.room}" else "",
                    roomText = item.room,
                    timeWindowText = pairTimeRange(targetPair),
                    mainTitle = item.shortSubject(),
                    noteText = item.note,
                    ringText = nextSlot.startStr,
                    ringUnit = "СТАРТ",
                    ringRatio = 1f,
                    nextLabel = "Начало в ${nextSlot.startStr}",
                    nextSubj = pairApproachPhrase(targetPair),
                    items = displayItems,
                    activePair = null,
                    nextPair = targetPair,
                    pastPairs = emptySet(),
                    palette = palette,
                    isOnline = isOnline,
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
                    period = data.period,
                    displayDayKey = displayKey,
                    dayLabel = dayLabel,
                    badgeText = "ПАРА $targetPair",
                    subText = if (item.room.isNotBlank()) "· каб. ${item.room} · в ${nextSlot.startStr}" else "· старт в ${nextSlot.startStr}",
                    roomText = item.room,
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
                    palette = palette,
                    isOnline = isOnline,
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
                    period = data.period,
                    displayDayKey = displayKey,
                    dayLabel = dayLabel,
                    badgeText = "ПАРА ${cur.pair}$halfStr",
                    subText = if (item.room.isNotBlank()) "· каб. ${item.room} · до ${cur.endStr}" else "· до ${cur.endStr}",
                    roomText = item.room,
                    timeWindowText = "${cur.startStr} – ${cur.endStr}",
                    mainTitle = item.shortSubject(),
                    noteText = item.note,
                    ringText = remain.toString(),
                    ringUnit = "МИН",
                    ringRatio = (remain / total.toFloat()).coerceIn(0f, 1f),
                    nextLabel = if (nextSlot?.pair == cur.pair) "Далее (5 мин пер.):" else "Далее:",
                    nextSubj = nextText,
                    items = displayItems,
                    activePair = cur.pair,
                    nextPair = null,
                    pastPairs = pastSet,
                    palette = palette,
                    isOnline = isOnline,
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
                WidgetUiState(
                    mode = mode,
                    statusTag = if (total <= 5) "5-МИНУТКА" else "ПЕРЕМЕНА",
                    period = data.period,
                    displayDayKey = displayKey,
                    dayLabel = dayLabel,
                    badgeText = if (total <= 5) "5-МИНУТКА" else "ПЕРЕМЕНА",
                    subText = if (nItem.room.isNotBlank()) "· каб. ${nItem.room} · в ${nxt.startStr}" else "· звонок в ${nxt.startStr}",
                    roomText = nItem.room,
                    timeWindowText = "${prev.endStr} – ${nxt.startStr}",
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
                    palette = palette,
                    isOnline = isOnline,
                    dayStartEnd = dayStartEnd,
                    activeLessonsCount = activeLessonsCount
                )
            }
            else -> {
                WidgetUiState(
                    mode = mode,
                    statusTag = "ВЫХОДНОЙ",
                    period = data.period,
                    displayDayKey = displayKey,
                    dayLabel = dayLabel,
                    badgeText = "ВЫХОДНОЙ",
                    subText = "",
                    roomText = "",
                    timeWindowText = "",
                    mainTitle = "Пар нет",
                    noteText = "",
                    ringText = "—",
                    ringUnit = "",
                    ringRatio = 0f,
                    nextLabel = "Отдыхай",
                    nextSubj = "Свободен",
                    items = displayItems,
                    activePair = null,
                    nextPair = null,
                    pastPairs = emptySet(),
                    palette = palette,
                    isOnline = isOnline,
                    dayStartEnd = dayStartEnd,
                    activeLessonsCount = activeLessonsCount
                )
            }
        }
    }
}
