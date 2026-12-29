package com.miku.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

/** Календарь и праздники: встроенные праздники + свои даты (дни рождения, события). */
object Cal {
    class Ev(val title: String, val day: Int, val month: Int, val year: Int, val holiday: Boolean = false, val custom: Boolean = false)

    val MONTHS = arrayOf("Январь", "Февраль", "Март", "Апрель", "Май", "Июнь", "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь")
    val MONTHS_GEN = arrayOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")
    val WEEKDAYS = arrayOf("понедельник", "вторник", "среда", "четверг", "пятница", "суббота", "воскресенье")

    private val HOLIDAYS = listOf(
        Ev("Новый год", 1, 1, 0, true),
        Ev("Рождество", 7, 1, 0, true),
        Ev("День защитника Отечества", 23, 2, 0, true),
        Ev("День влюблённых", 14, 2, 0, true),
        Ev("Международный женский день", 8, 3, 0, true),
        Ev("День смеха", 1, 4, 0, true),
        Ev("Праздник Весны и Труда", 1, 5, 0, true),
        Ev("День Победы", 9, 5, 0, true),
        Ev("День защиты детей", 1, 6, 0, true),
        Ev("День знаний", 1, 9, 0, true),
        Ev("День учителя", 5, 10, 0, true),
        Ev("День народного единства", 4, 11, 0, true),
        Ev("Новогодняя ночь", 31, 12, 0, true)
    )

    fun holidays(): List<Ev> = HOLIDAYS

    fun custom(p: PrefsManager): List<Ev> = try {
        val a = JSONArray(p.calendarEvents)
        (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val d = o.optInt("day", 0); val m = o.optInt("month", 0)
            if (d in 1..31 && m in 1..12) Ev(o.optString("title", "Событие"), d, m, o.optInt("year", 0), false, true) else null
        }
    } catch (_: Exception) { emptyList() }

    fun save(p: PrefsManager, list: List<Ev>) {
        val a = JSONArray()
        for (e in list.filter { it.custom }) a.put(JSONObject().put("title", e.title).put("day", e.day).put("month", e.month).put("year", e.year))
        p.calendarEvents = a.toString()
    }

    fun add(p: PrefsManager, ev: Ev) { save(p, custom(p) + ev) }

    fun remove(p: PrefsManager, ev: Ev) { save(p, custom(p).filterNot { it.title == ev.title && it.day == ev.day && it.month == ev.month }) }

    /** Все события и праздники на конкретный день. */
    fun on(p: PrefsManager, year: Int, month: Int, day: Int, withHolidays: Boolean = true): List<Ev> {
        val out = mutableListOf<Ev>()
        if (withHolidays) out.addAll(holidays().filter { it.day == day && it.month == month })
        out.addAll(custom(p).filter { it.day == day && it.month == month && (it.year == 0 || it.year == year) })
        return out
    }

    private fun dateOnly(c: Calendar): Long {
        val x = c.clone() as Calendar
        x.set(Calendar.HOUR_OF_DAY, 0); x.set(Calendar.MINUTE, 0); x.set(Calendar.SECOND, 0); x.set(Calendar.MILLISECOND, 0)
        return x.timeInMillis
    }

    /** Ближайшие события от сегодня: пары (событие, через сколько дней). */
    fun upcoming(p: PrefsManager, limit: Int = 6): List<Pair<Ev, Int>> {
        val now = Calendar.getInstance()
        val today = dateOnly(now)
        val out = mutableListOf<Pair<Ev, Int>>()
        for (add in 0..400) {
            val c = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, add) }
            val evs = (holidays() + custom(p)).filter { it.day == c.get(Calendar.DAY_OF_MONTH) && it.month == c.get(Calendar.MONTH) + 1 && (it.year == 0 || it.year == c.get(Calendar.YEAR)) }
            for (e in evs) out.add(e to add)
            if (out.size >= limit) break
        }
        return out.take(limit)
    }

    /** Сегодняшние праздники и события. */
    fun today(p: PrefsManager): List<Ev> {
        val c = Calendar.getInstance()
        return on(p, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    fun pluralDays(n: Int): String {
        val m10 = n % 10; val m100 = n % 100
        val w = if (m10 == 1 && m100 != 11) "день" else if (m10 in 2..4 && m100 !in 12..14) "дня" else "дней"
        return "через $n $w"
    }

    fun monthLabel(month: Int): String = MONTHS[month - 1].lowercase(Locale("ru"))
}
