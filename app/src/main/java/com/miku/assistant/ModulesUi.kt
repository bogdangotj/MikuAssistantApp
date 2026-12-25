package com.miku.assistant

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.*

/** Нижняя плавающая панель вкладок: «капля» плавно скользит, иконка выбранной вкладки оживает. */
class TabBar(ctx: Context, private val tabs: List<Pair<Ic, String>>, private val accent: Int, private val accent2: Int, private val dark: Int, private val onSelect: (Int) -> Unit) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD; textSize = 11f * d }
    private var pos = 0f; private var sel = 0; private var pulse = 0f
    private val t0 = System.nanoTime()

    fun select(i: Int, notify: Boolean = true) {
        if (i == sel && pos == i.toFloat()) return
        sel = i; performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        ValueAnimator.ofFloat(pos, i.toFloat()).apply { duration = 380; interpolator = OvershootInterpolator(1.2f); addUpdateListener { pos = it.animatedValue as Float; invalidate() }; start() }
        ValueAnimator.ofFloat(0f, 1f).apply { duration = 700; addUpdateListener { pulse = it.animatedValue as Float }; start() }
        if (notify) onSelect(i)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) select((e.x / (width / tabs.size)).toInt().coerceIn(0, tabs.size - 1))
        return true
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val r = h / 2f - 2 * d
        val rect = RectF(2 * d, 2 * d, w - 2 * d, h - 2 * d)
        p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, 0f, 0f, h, Theme.alpha(Ui.lighten(dark, 0.12f), 0xF4), Theme.alpha(dark, 0xF4), Shader.TileMode.CLAMP); c.drawRoundRect(rect, r, r, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * d; p.color = Theme.alpha(accent, 0x90); c.drawRoundRect(rect, r, r, p)
        val tw = w / tabs.size; val cx = tw * (pos + 0.5f)
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, h / 2, tw * 0.62f, intArrayOf(Theme.alpha(accent, 0x70), 0), null, Shader.TileMode.CLAMP); c.drawCircle(cx, h / 2, tw * 0.62f, p)
        p.shader = LinearGradient(cx - tw / 2, 0f, cx + tw / 2, h, accent, accent2, Shader.TileMode.CLAMP)
        c.drawRoundRect(cx - tw * 0.44f, 6 * d, cx + tw * 0.44f, h - 6 * d, r, r, p); p.shader = null
        val t = (System.nanoTime() - t0) / 1e9f
        tabs.forEachIndexed { i, (ic, label) ->
            val on = i == sel; val x = tw * (i + 0.5f)
            c.save(); c.translate(x, h * 0.40f); val k = 9.5f * d; c.scale(k, k)
            IconArt.draw(c, ic, if (on) pulse else 0f, if (on) t else 0f); c.restore()
            tp.color = if (on) Color.WHITE else Theme.alpha(Color.WHITE, 150); c.drawText(label, x, h * 0.82f, tp)
        }
        if (isShown) postInvalidateDelayed(40)
    }
}

object ModulesUi {
    fun build(ctx: Context, th: Theme.C, prefs: PrefsManager, importFile: () -> Unit, rebuild: () -> Unit): View {
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14f), dp(22f), dp(14f), dp(120f)) }
        col.addView(TextView(ctx).apply { text = "🧩 Модули"; textSize = 26f; setTextColor(th.inkDark); typeface = Typeface.DEFAULT_BOLD })
        col.addView(TextView(ctx).apply { text = "Модули — это реальные движки: Мику вызывает их сама и делает ход по их расчёту."
            textSize = 13f; setTextColor(th.inkMid); setPadding(0, dp(4f), 0, dp(14f)) })

        val installedBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        fun refreshInstalled() {
            installedBox.removeAllViews()
            val installed = Modules.all(prefs).filter { Modules.isInstalled(prefs, it.id) }
            if (installed.isEmpty()) {
                installedBox.addView(TextView(ctx).apply {
                    text = "Пока нет установленных модулей. Нажми «➕ Установить модуль»."
                    textSize = 13f; setTextColor(th.inkMid); setPadding(dp(2f), dp(4f), 0, dp(4f))
                })
            }
            for (m in installed) {
                val on = Modules.isOn(prefs, m.id)
                val card = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    background = Ui.shape(th.cardFill, th.stroke, 32f, 3)
                    setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) }
                }
                card.addView(TextView(ctx).apply {
                    text = (if (on) "✅ " else "⏸ ") + m.title + (if (m.custom) " · свой" else "")
                    textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
                })
                card.addView(TextView(ctx).apply {
                    text = m.desc
                    textSize = 12.5f; setTextColor(Theme.alpha(Color.WHITE, 0xD8)); setPadding(0, dp(4f), 0, dp(8f))
                })
                val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                row.addView(FxButton.make(ctx, if (on) "⏸ Выключить" else "▶ Включить", th.accent, Ui.tint(th.accent, false), false, false) {
                    Modules.setEnabled(prefs, m.id, !on)
                    android.widget.Toast.makeText(ctx, if (on) "Выключен: ${m.title}" else "Включён: ${m.title}", android.widget.Toast.LENGTH_SHORT).show()
                    refreshInstalled()
                }, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(FxButton.make(ctx, "🗑 Удалить", th.accent2, Ui.tint(th.accent2, true), false, false) {
                    Modules.uninstall(prefs, m.id)
                    android.widget.Toast.makeText(ctx, "Удалён: ${m.title}", android.widget.Toast.LENGTH_SHORT).show()
                    refreshInstalled()
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8f) })
                card.addView(row)
                installedBox.addView(card)
            }
        }
        fun showInstaller() {
            val list = Modules.all(prefs)
            val labels = list.map { (if (Modules.isOn(prefs, it.id)) "✓ " else "⬇ ") + it.title + "\n" + it.desc } + "📄 Из файла (.json)…"
            android.app.AlertDialog.Builder(ctx).setTitle("Установить модуль")
                .setItems(labels.toTypedArray()) { _, i ->
                    if (i == list.size) { importFile(); return@setItems }
                    val m = list[i]
                    if (Modules.isOn(prefs, m.id)) {
                        if (m.custom) Modules.removeCustom(prefs, m.id) else Modules.setOn(prefs, m.id, false)
                        android.widget.Toast.makeText(ctx, "Удалён: ${m.title}", android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        Modules.setOn(prefs, m.id, true)
                        val warn = if (m.id == "chess" && !Engines.hasStockfish(ctx)) "\n⚠ В этой сборке нет файла Stockfish — собери APK через GitHub Actions (см. README_ENGINE.md)." else ""
                        android.widget.Toast.makeText(ctx, "Установлен: ${m.title}$warn", android.widget.Toast.LENGTH_LONG).show()
                    }
                }.setOnDismissListener { refreshInstalled() }
                .setNegativeButton("Закрыть", null).show()
        }

        col.addView(TextView(ctx).apply {
            text = "✅ Установленные модули"
            textSize = 16f; typeface = Typeface.DEFAULT_BOLD; setTextColor(th.inkDark)
            setPadding(0, dp(6f), 0, dp(8f))
        })
        col.addView(installedBox)
        refreshInstalled()

        col.addView(FxButton.make(ctx, "➕ Установить модуль", th.accent2, Ui.tint(th.accent2, false), false, true) { showInstaller() }
            .apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8f) } })
        return ScrollView(ctx).apply { addView(col); isVerticalScrollBarEnabled = false }
    }
}
