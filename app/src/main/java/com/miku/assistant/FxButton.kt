package com.miku.assistant

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Строка-кнопка в новом тёмном стиле: карточка, иконка в бирюзовом бейдже слева,
 * жирный заголовок, справа стрелка «›» или янтарная пилюля (если задать [pill]).
 */
class FxButton(ctx: Context, private val accent: Int, private val fill: Int, private val compact: Boolean = false) : LinearLayout(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Float) = (v * d).toInt()
    private val badge = IconBadge(ctx, Ic.SPARK, Pal.accent)
    private val label = TextView(ctx)
    private val arrow = TextView(ctx)
    private val pillView = TextView(ctx)

    var text: String = ""
        set(v) { field = v; applyText(v) }

    /** Текст янтарной пилюли справа (вместо стрелки). */
    var pill: String? = null
        set(v) { field = v; applyPill() }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true
        setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
        minimumHeight = dp(62f)
        background = Style.shape(Pal.card, Pal.cardStroke, 20f, 1f, ctx)
        addView(badge, LayoutParams(dp(44f), dp(44f)))
        label.apply {
            setTextColor(Pal.text); textSize = 15f; typeface = Typeface.DEFAULT_BOLD
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(12f) })
        arrow.apply { this.text = "›"; setTextColor(Pal.muted); textSize = 21f; typeface = Typeface.DEFAULT_BOLD }
        addView(arrow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8f) })
        pillView.apply {
            textSize = 12f; setTextColor(Pal.amber); typeface = Typeface.DEFAULT_BOLD
            background = Style.shape(Pal.amberBg, Pal.amberBg, 100f, 0f, ctx)
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            visibility = GONE
        }
        addView(pillView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8f) })
        setOnTouchListener { v, ev ->
            when (ev.action) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    v.animate().scaleX(0.98f).scaleY(0.98f).setDuration(80).start()
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
            }
            false
        }
    }

    override fun setOnClickListener(l: OnClickListener?) {
        super.setOnClickListener { v -> playFx(); l?.onClick(v) }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val mask = Style.shape(Color.WHITE, Color.WHITE, 20f, 0f, context)
        background = RippleDrawable(ColorStateList.valueOf(Theme.alpha(Pal.accent, 0x40)), Style.shape(Pal.card, Pal.cardStroke, 20f, 1f, context), mask)
    }

    private fun applyPill() {
        val p = pill
        if (p.isNullOrBlank()) { pillView.visibility = GONE; arrow.visibility = VISIBLE }
        else { pillView.text = p; pillView.visibility = VISIBLE; arrow.visibility = GONE }
    }

    private fun applyText(v: String) {
        val t = v.trim()
        var icon = ""; var body = t
        val sp = t.indexOf(' ')
        if (sp > 0) {
            val first = t.substring(0, sp)
            if (first.length <= 3 && first.endsWith(".") && first.dropLast(1).all { it.isDigit() }) { icon = first.dropLast(1); body = t.substring(sp + 1).trim() }
            else if (first.none { it.isLetterOrDigit() }) { icon = first; body = t.substring(sp + 1).trim() }
        }
        badge.set(icFor(icon, body), Pal.accent)
        label.text = body
    }

    /** Короткая «пружинка» значка при нажатии. */
    fun playFx() {
        badge.animate().cancel()
        badge.scaleX = 1f; badge.scaleY = 1f
        badge.animate().scaleX(0.8f).scaleY(0.8f).setDuration(90).withEndAction {
            badge.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
        }.start()
    }

    /** Плавное появление. */
    fun appear(delayMs: Long) {
        alpha = 0f; translationY = dp(14f).toFloat()
        animate().alpha(1f).translationY(0f).setStartDelay(delayMs).setDuration(300).setInterpolator(DecelerateInterpolator()).start()
    }

    companion object {
        private var seq = 0
        fun make(ctx: Context, text: String, accent: Int, fill: Int, compact: Boolean = false, animate: Boolean = true, onClick: (FxButton) -> Unit): FxButton =
            FxButton(ctx, accent, fill, compact).also { b ->
                b.text = text
                b.setOnClickListener { onClick(b) }
                if (animate) anim(b)
            }
        private fun anim(b: FxButton) {
            b.alpha = 0f
            b.animate().alpha(1f).setDuration(260).setStartDelay(minOf((seq++ % 6) * 30L, 240L)).start()
        }
    }
}

/** Эмодзи → нарисованная иконка. */
fun icFor(symbol: String, label: String = ""): Ic {
    val byEmoji = mapOf(
        "👤" to Ic.USER, "🪪" to Ic.USER, "💬" to Ic.NOTE, "🎭" to Ic.MASK, "🧠" to Ic.SPARK, "🔄" to Ic.HISTORY,
        "🤖" to Ic.PLUG, "🔑" to Ic.KEY, "💖" to Ic.HEART, "🎮" to Ic.PLAY, "🧰" to Ic.GEAR, "🎨" to Ic.MASK,
        "☁" to Ic.SAVE, "🎙" to Ic.MIC, "🔐" to Ic.KEY, "⚙" to Ic.GEAR, "📖" to Ic.NOTE, "📚" to Ic.SAVE,
        "📥" to Ic.FOLDER, "📤" to Ic.FOLDER, "📋" to Ic.COPY, "💾" to Ic.SAVE, "♻" to Ic.SWAP, "🗑" to Ic.TRASH,
        "🎬" to Ic.FILM, "⬇" to Ic.SAVE, "✨" to Ic.SPARK, "🌙" to Ic.MOON, "🔌" to Ic.PLUG, "➕" to Ic.SPARK,
        "✅" to Ic.CHECK, "⚠" to Ic.WARN, "▶" to Ic.PLAY, "🏛" to Ic.USER, "📅" to Ic.TIMER, "🔔" to Ic.BELL,
        "📷" to Ic.CAMERA, "🎤" to Ic.MIC, "🪟" to Ic.FOLDER, "📱" to Ic.NOTE, "🧩" to Ic.PLUG
    )
    if (symbol.isNotEmpty()) {
        val direct = byEmoji[symbol] ?: byEmoji[symbol.trim { it != '\uFE0F' && it != '\u200D' }]
        if (direct != null) return direct
        val first = symbol.codePoints().toArray().firstOrNull()?.let { String(Character.toChars(it)) }
        if (first != null && byEmoji[first] != null) return byEmoji[first]!!
    }
    val l = label.lowercase()
    return when {
        l.startsWith("профиль") -> Ic.USER
        l.contains("календар") || l.contains("праздник") -> Ic.TIMER
        l.startsWith("режим") -> Ic.SWAP
        l.contains("энерго") -> Ic.BULB
        l.contains("api") || l.contains("ключ") -> Ic.KEY
        l.contains("голос") || l.contains("микрофон") -> Ic.MIC
        l.contains("камер") -> Ic.CAMERA
        l.contains("уведомлен") -> Ic.BELL
        l.contains("поверх окон") -> Ic.PLUG
        l.contains("спец") -> Ic.SCAN
        l.contains("обновлен") -> Ic.HISTORY
        l.contains("модел") -> Ic.SAVE
        l.contains("характер") || l.contains("память") -> Ic.HEART
        l.contains("чат") -> Ic.NOTE
        l.contains("вызвать") -> Ic.SPARK
        l.contains("убрать") -> Ic.MOON
        else -> Ic.SPARK
    }
}

/** Пустая вьюха-распорка для LinearLayout. */
fun spacer(ctx: Context, hDp: Float): View = View(ctx).apply {
    layoutParams = LinearLayout.LayoutParams(1, (hDp * ctx.resources.displayMetrics.density).toInt())
}
