package com.miku.assistant

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Нижняя панель вкладок: «Главная» и «Модули», выбранная иконка в бирюзовой капсуле. */
class TabBar(ctx: Context, private val tabs: List<Pair<Ic, String>>, private val accent: Int, private val accent2: Int, private val dark: Int, private val onSelect: (Int) -> Unit) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD; textSize = 11.5f * d }
    private var sel = 0
    private var pos = 0f
    private val iconCache = HashMap<Int, Bitmap>()

    /** Иконка рисуется в программный растр и там перекрашивается: SRC_IN на аппаратном холсте заливает весь квадрат. */
    private fun iconBitmap(ic: Ic, on: Boolean): Bitmap {
        val key = ic.ordinal * 2 + if (on) 1 else 0
        iconCache[key]?.let { if (!it.isRecycled) return it }
        val s = (32 * d).toInt().coerceAtLeast(1)
        val raw = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val rc = Canvas(raw)
        rc.save(); rc.translate(s / 2f, s / 2f); val k = 9.5f * d; rc.scale(k, k)
        IconArt.draw(rc, ic, 0f, 0f); rc.restore()
        val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val cp = Paint(Paint.ANTI_ALIAS_FLAG).apply { colorFilter = PorterDuffColorFilter(if (on) accent else Color.parseColor("#8A9694"), PorterDuff.Mode.SRC_IN) }
        Canvas(out).drawBitmap(raw, 0f, 0f, cp)
        raw.recycle()
        iconCache[key] = out
        return out
    }

    init {
        layoutParams = LinearLayout.LayoutParams(-1, (68 * d).toInt())
        setBackgroundColor(Color.parseColor("#121716"))
    }

    fun select(i: Int, notify: Boolean = true) {
        if (i == sel) return
        sel = i; performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        animate().cancel()
        android.animation.ValueAnimator.ofFloat(pos, i.toFloat()).apply {
            duration = 260; interpolator = OvershootInterpolator(1.4f)
            addUpdateListener { pos = it.animatedValue as Float; invalidate() }
        }.start()
        if (notify) onSelect(i)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) select((e.x / (width / tabs.size.toFloat())).toInt().coerceIn(0, tabs.size - 1))
        return true
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        // тонкая линия сверху
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#242B2A")
        c.drawRect(0f, 0f, w, 1.2f * d, p)
        val tw = w / tabs.size
        tabs.forEachIndexed { i, (ic, label) ->
            val on = i == sel
            val cx = tw * (i + 0.5f)
            val cy = h * 0.36f
            if (on) {
                p.color = Color.parseColor("#1E3B37")
                c.drawRoundRect(RectF(cx - 26 * d, cy - 16 * d, cx + 26 * d, cy + 16 * d), 16 * d, 16 * d, p)
            }
            val layer = c.saveLayer(cx - 16 * d, cy - 16 * d, cx + 16 * d, cy + 16 * d, null)
            val ib = iconBitmap(ic, on)
            c.drawBitmap(ib, cx - ib.width / 2f, cy - ib.height / 2f, null)
            c.restoreToLayer(layer)
            tp.color = if (on) accent else Color.parseColor("#8A9694")
            c.drawText(label, cx, h * 0.82f, tp)
        }
    }

    private fun Canvas.restoreToLayer(layer: Int) { restoreToCount(layer) }
}

object ModulesUi {
    fun build(ctx: Context, th: Theme.C, prefs: PrefsManager, importFile: () -> Unit, rebuild: () -> Unit): View {
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18f), dp(28f), dp(18f), dp(120f)) }
        col.addView(Style.tv(ctx, "Модули", 28f, Pal.text, true))
        col.addView(Style.tv(ctx, "Движки и навыки, которые Мику вызывает сама.", 14f, Pal.muted).apply { setPadding(0, dp(6f), 0, 0) })

        fun moduleCard(m: Modules.M, installed: Boolean, on: Boolean, onAdd: () -> Unit, onRemove: () -> Unit, onToggle: () -> Unit): View {
            val card = Style.card(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12f), dp(14f), dp(12f), dp(14f))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) }
            }
            card.addView(IconBadge(ctx, m.ic), LinearLayout.LayoutParams(dp(46f), dp(46f)))
            val txt = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14f), 0, dp(10f), 0) }
            txt.addView(Style.tv(ctx, m.title + if (m.custom) " · свой" else "", 15.5f, Pal.text, true).apply { maxLines = 2 })
            txt.addView(Style.tv(ctx, m.desc, 13f, Pal.muted).apply { setPadding(0, dp(4f), 0, 0); maxLines = 4 })
            card.addView(txt, LinearLayout.LayoutParams(0, -2, 1f))
            if (!installed) {
                val add = TextView(ctx).apply {
                    text = "Добавить"; textSize = 12.5f; setTextColor(Pal.text); typeface = Typeface.DEFAULT_BOLD
                    background = Style.shape(Pal.card, Pal.cardStroke, 100f, 1.2f, ctx)
                    setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
                    setOnClickListener { onAdd() }
                }
                card.addView(add)
            } else {
                val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
                box.addView(Style.pill(ctx, if (on) "Выкл" else "Вкл", if (on) Pal.amber else Pal.accent, if (on) Pal.amberBg else Pal.badgeBg).apply {
                    setOnClickListener { onToggle() }
                })
                box.addView(Style.tv(ctx, "Убрать", 11.5f, Pal.muted).apply {
                    setPadding(dp(6f), dp(8f), dp(6f), 0)
                    setOnClickListener { onRemove() }
                })
                card.addView(box)
            }
            return card
        }

        val listBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        fun refresh() {
            listBox.removeAllViews()
            val all = Modules.all(prefs)
            val notInstalled = all.filter { !Modules.isInstalled(prefs, it.id) }
            val installed = all.filter { Modules.isInstalled(prefs, it.id) }

            listBox.addView(Style.section(ctx, if (notInstalled.isEmpty()) "Доступны" else "Доступны"))
            if (notInstalled.isEmpty()) listBox.addView(Style.tv(ctx, "Все модули уже добавлены.", 13.5f, Pal.muted).apply { setPadding(dp(4f), dp(2f), 0, dp(6f)) })
            for (m in notInstalled) {
                listBox.addView(moduleCard(m, false, false, onAdd = {
                    Modules.setOn(prefs, m.id, true)
                    android.widget.Toast.makeText(ctx, "Добавлен: ${m.title}", android.widget.Toast.LENGTH_SHORT).show()
                    refresh()
                }, onRemove = {}, onToggle = {}))
            }

            listBox.addView(Style.row(ctx, "Добавить из файла (.json)", Ic.FOLDER) { importFile() })

            if (installed.isNotEmpty()) {
                listBox.addView(Style.section(ctx, "Установлены"))
                for (m in installed) {
                    val on = Modules.isOn(prefs, m.id)
                    listBox.addView(moduleCard(m, true, on,
                        onAdd = {},
                        onRemove = {
                            Modules.uninstall(prefs, m.id)
                            android.widget.Toast.makeText(ctx, "Убран: ${m.title}", android.widget.Toast.LENGTH_SHORT).show()
                            refresh()
                        },
                        onToggle = {
                            Modules.setEnabled(prefs, m.id, !on)
                            refresh()
                        }))
                }
            }
        }
        refresh()

        col.addView(listBox)
        return ScrollView(ctx).apply { addView(col); isVerticalScrollBarEnabled = false }
    }
}
