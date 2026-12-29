package com.miku.assistant

import android.app.Activity
import android.app.DatePickerDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Calendar
import java.util.Locale

/** Экран «Календарь и праздники» в новом тёмном стиле. */
class CalendarActivity : Activity() {
    private lateinit var prefs: PrefsManager
    private val now: Calendar = Calendar.getInstance()
    private var viewYear = now.get(Calendar.YEAR)
    private var viewMonth = now.get(Calendar.MONTH) + 1
    private var selYear = now.get(Calendar.YEAR)
    private var selMonth = now.get(Calendar.MONTH) + 1
    private var selDay = now.get(Calendar.DAY_OF_MONTH)
    private lateinit var monthTitle: TextView
    private lateinit var grid: LinearLayout
    private lateinit var detailHost: LinearLayout
    private lateinit var soonHost: LinearLayout
    private var heroPic: ImageView? = null

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = PrefsManager(this)
        val scroll = ScrollView(this).apply { background = Style.bg(this@CalendarActivity); isVerticalScrollBarEnabled = false }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18f), dp(28f), dp(18f), dp(40f)) }
        scroll.addView(root)

        // Шапка: ‹ Календарь
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Style.tv(this, "‹", 30f, Pal.text).apply {
            setPadding(dp(8f), 0, dp(14f), dp(4f))
            setOnClickListener { finish() }
        })
        head.addView(Style.tv(this, "Календарь", 22f, Pal.text, true))
        root.addView(head)

        root.addView(spacer(this, 14f))
        root.addView(heroCard())
        root.addView(spacer(this, 14f))
        root.addView(monthCard())
        root.addView(spacer(this, 14f))
        detailHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(detailHost)
        root.addView(spacer(this, 14f))
        soonHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(soonHost)
        root.addView(spacer(this, 14f))
        root.addView(toggleCard())

        setContentView(scroll)
        refreshAll()
    }

    private fun heroCard(): View {
        val card = Style.card(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14f), dp(14f), dp(16f), dp(14f)) }
        val pic = ImageView(this).apply {
            setImageDrawable(HolidayHat.wrap(this@CalendarActivity, getDrawable(R.drawable.miku_idle)))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        heroPic = pic
        card.addView(pic, LinearLayout.LayoutParams(dp(92f), dp(92f)))
        val today = Cal.today(prefs)
        val msg = when {
            today.isEmpty() -> "Сегодня обычный день. Но можно сделать его особенным."
            today.size == 1 -> "Сегодня ${today[0].title}. Отличный повод улыбнуться!"
            else -> "Сегодня ${today.joinToString(", ") { it.title }}."
        }
        card.addView(Style.tv(this, msg, 14.5f, Pal.muted).apply { setLineSpacing(dp(3f).toFloat(), 1f) }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(14f) })
        return card
    }

    private fun monthCard(): View {
        val card = Style.card(this).apply { setPadding(dp(10f), dp(12f), dp(10f), dp(16f)) }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(Style.tv(this, "‹", 28f, Pal.muted).apply {
            gravity = Gravity.CENTER; setPadding(dp(14f), 0, dp(14f), dp(2f))
            setOnClickListener { shiftMonth(-1) }
        })
        monthTitle = Style.tv(this, "", 18f, Pal.text, true).apply { gravity = Gravity.CENTER }
        top.addView(monthTitle, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(Style.tv(this, "›", 28f, Pal.muted).apply {
            gravity = Gravity.CENTER; setPadding(dp(14f), 0, dp(14f), dp(2f))
            setOnClickListener { shiftMonth(1) }
        })
        card.addView(top)
        val wd = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10f), 0, dp(6f)) }
        for (n in arrayOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс"))
            wd.addView(Style.tv(this, n, 11.5f, Pal.muted, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(wd)
        grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(grid)
        return card
    }

    private fun shiftMonth(delta: Int) {
        viewMonth += delta
        if (viewMonth < 1) { viewMonth = 12; viewYear-- }
        if (viewMonth > 12) { viewMonth = 1; viewYear++ }
        refreshAll()
    }

    private fun drawGrid() {
        grid.removeAllViews()
        monthTitle.text = "${Cal.MONTHS[viewMonth - 1]} $viewYear"
        val first = Calendar.getInstance().apply { set(viewYear, viewMonth - 1, 1, 12, 0, 0); set(Calendar.MILLISECOND, 0) }
        val shift = first.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY
        val offset = if (shift < 0) 6 else shift
        val start = (first.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -offset) }
        val today = Calendar.getInstance()
        for (w in 0 until 6) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until 7) {
                val cal = (start.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, w * 7 + c) }
                val y = cal.get(Calendar.YEAR); val m = cal.get(Calendar.MONTH) + 1; val d = cal.get(Calendar.DAY_OF_MONTH)
                val inMonth = m == viewMonth
                val isSel = y == selYear && m == selMonth && d == selDay
                val isToday = y == today.get(Calendar.YEAR) && m == today.get(Calendar.MONTH) + 1 && d == today.get(Calendar.DAY_OF_MONTH)
                val hasEv = Cal.on(prefs, y, m, d).isNotEmpty()
                val cell = android.widget.FrameLayout(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, dp(46f), 1f)
                    if (isSel) background = Style.shape(Pal.accent, Pal.accent, 14f, 0f, this@CalendarActivity)
                }
                val numColor = when { isSel -> Pal.accentDeep; !inMonth -> Color.parseColor("#4A5352"); isToday -> Pal.accent; else -> Pal.text }
                val num = Style.tv(this, d.toString(), 15.5f, numColor, isSel || isToday || inMonth).apply {
                    gravity = Gravity.CENTER; includeFontPadding = false
                }
                cell.addView(num, android.widget.FrameLayout.LayoutParams(-1, -1))
                val dot = View(this).apply {
                    background = Style.shape(if (isSel) Pal.accentDeep else Pal.accent, if (isSel) Pal.accentDeep else Pal.accent, 100f, 0f, this@CalendarActivity)
                    visibility = if (hasEv) View.VISIBLE else View.INVISIBLE
                }
                cell.addView(dot, android.widget.FrameLayout.LayoutParams(dp(4f), dp(4f), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(5f) })
                cell.setOnClickListener {
                    selYear = y; selMonth = m; selDay = d
                    if (!inMonth) { viewYear = y; viewMonth = m }
                    refreshAll()
                }
                row.addView(cell)
            }
            grid.addView(row)
        }
    }

    private fun drawDetail() {
        detailHost.removeAllViews()
        val card = Style.card(this).apply { setPadding(dp(18f), dp(16f), dp(18f), dp(16f)) }
        card.addView(Style.tv(this, "$selDay ${Cal.MONTHS_GEN[selMonth - 1]}", 19f, Pal.text, true))
        val cal = Calendar.getInstance().apply { set(selYear, selMonth - 1, selDay, 12, 0, 0) }
        val wd = Cal.WEEKDAYS[cal.get(Calendar.DAY_OF_WEEK) - 1]
        val isToday = cal.get(Calendar.YEAR) == now.get(Calendar.YEAR) && selMonth == now.get(Calendar.MONTH) + 1 && selDay == now.get(Calendar.DAY_OF_MONTH)
        card.addView(Style.tv(this, "$wd" + (if (isToday) " · сегодня" else ""), 12.5f, Pal.accent, true).apply { setPadding(0, dp(3f), 0, dp(3f)) })
        val evs = Cal.on(prefs, selYear, selMonth, selDay)
        if (evs.isEmpty()) {
            card.addView(Style.tv(this, "Здесь пока пусто", 14f, Pal.muted).apply { setPadding(0, dp(10f), 0, dp(4f)) })
        } else {
            for (e in evs) {
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8f), 0, 0) }
                row.addView(View(this).apply { background = Style.shape(Pal.accent, Pal.accent, 100f, 0f, this@CalendarActivity) }, LinearLayout.LayoutParams(dp(6f), dp(6f)).apply { rightMargin = dp(10f) })
                row.addView(Style.tv(this, e.title + if (e.custom && e.year != 0) " (${e.year})" else "", 14.5f, Pal.text).apply { }, LinearLayout.LayoutParams(0, -2, 1f))
                if (e.custom) row.addView(Style.tv(this, "Удалить", 12.5f, Pal.muted).apply {
                    setPadding(dp(8f), dp(2f), dp(2f), dp(2f))
                    setOnClickListener {
                        MikuDialog.Builder(this@CalendarActivity).setTitle("Удалить «${e.title}»?")
                            .setPositiveButton("Удалить") { _, _ -> Cal.remove(prefs, e); refreshAll() }
                            .setNegativeButton("Отмена", null).show()
                    }
                })
                card.addView(row)
            }
        }
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12f), 0, 0) }
        btnRow.addView(chip("Мой день рождения") { pickDate("Мой день рождения", "") })
        btnRow.addView(chip("Чей-то день рождения") { askNameThenDate() }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8f) })
        card.addView(btnRow)
        val btnRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8f), 0, 0) }
        btnRow2.addView(chip("Событие") { askEvent() })
        card.addView(btnRow2)
        detailHost.addView(card)
    }

    private fun chip(t: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = t; textSize = 13f; setTextColor(Pal.text); typeface = Typeface.DEFAULT_BOLD
        background = Style.shape(Pal.card, Pal.cardStroke, 100f, 1.2f, this@CalendarActivity)
        setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
        layoutParams = LinearLayout.LayoutParams(-2, -2)
        setOnClickListener { onClick() }
    }

    private fun drawSoon() {
        soonHost.removeAllViews()
        val card = Style.card(this).apply { setPadding(dp(18f), dp(16f), dp(18f), dp(14f)) }
        card.addView(Style.tv(this, "Скоро", 17f, Pal.text, true).apply { setPadding(0, 0, 0, dp(6f)) })
        val up = Cal.upcoming(prefs)
        if (up.isEmpty()) card.addView(Style.tv(this, "Впереди тихо и спокойно", 13.5f, Pal.muted))
        for ((e, days) in up) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10f), 0, dp(2f)) }
            row.addView(View(this).apply { background = Style.shape(Pal.accent, Pal.accent, 100f, 0f, this@CalendarActivity) }, LinearLayout.LayoutParams(dp(7f), dp(7f)).apply { rightMargin = dp(12f) })
            row.addView(Style.tv(this, e.title, 14.5f, Pal.text), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Style.tv(this, if (days == 0) "сегодня" else Cal.pluralDays(days), 12.5f, Pal.muted))
            card.addView(row)
        }
        soonHost.addView(card)
    }

    private fun toggleCard(): View {
        val card = Style.card(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16f), dp(14f), dp(14f), dp(14f)) }
        card.addView(Style.tv(this, "Праздничные шапки (Новый год, дни рождения)", 14f, Pal.text).apply { }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(Style.switch(this, prefs.holidayHeaders) {
            prefs.holidayHeaders = it
            heroPic?.setImageDrawable(HolidayHat.wrap(this@CalendarActivity, getDrawable(R.drawable.miku_idle)))
        }.apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(10f) } })
        return card
    }

    private fun refreshAll() { drawGrid(); drawDetail(); drawSoon() }

    private fun pickDate(title: String, fixedTitle: String) {
        val d = DatePickerDialog(this, { _, y, m, day ->
            val t = fixedTitle.ifBlank { title }
            val ev = Cal.Ev(t, day, m + 1, 0, false, true)
            if (Cal.custom(prefs).any { it.title == ev.title && it.day == ev.day && it.month == ev.month }) {
                Toast.makeText(this, "Такая дата уже есть", Toast.LENGTH_SHORT).show()
            } else {
                Cal.add(prefs, ev)
                Toast.makeText(this, "Добавлено: $t", Toast.LENGTH_SHORT).show()
                viewYear = selYear; viewMonth = m + 1; selDay = day
                refreshAll()
            }
        }, 2000, selMonth - 1, selDay)
        d.setTitle(title)
        d.show()
    }

    private fun askNameThenDate() {
        val input = Style.input(this, "Имя (напр. «Мама»)", "")
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20f), dp(4f), dp(20f), 0); addView(input) }
        MikuDialog.Builder(this).setTitle("Чей-то день рождения").setView(box)
            .setPositiveButton("Далее") { _, _ ->
                val name = input.text.toString().trim().ifBlank { "Чей-то день рождения" }
                pickDate("День рождения: $name", "$name — день рождения")
            }.setNegativeButton("Отмена", null).show()
    }

    private fun askEvent() {
        val input = Style.input(this, "Название события", "")
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20f), dp(4f), dp(20f), 0); addView(input) }
        MikuDialog.Builder(this).setTitle("Событие").setView(box)
            .setPositiveButton("Далее") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank()) { Toast.makeText(this, "Впиши название", Toast.LENGTH_SHORT).show(); return@setPositiveButton }
                pickDate(name, name)
            }.setNegativeButton("Отмена", null).show()
    }
}
