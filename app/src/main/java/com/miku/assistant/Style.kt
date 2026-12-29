package com.miku.assistant

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** Тёмная палитра редизайна: почти чёрный фон, карточки с тонкой рамкой, бирюзовый акцент. */
object Pal {
    val bg = Color.parseColor("#101414")
    val bgTop = Color.parseColor("#14201E")
    val card = Color.parseColor("#1A1F1E")
    val cardStroke = Color.parseColor("#2B3231")
    val accent = Color.parseColor("#63DCCB")
    val accentDeep = Color.parseColor("#0C2421")
    val badgeBg = Color.parseColor("#1E3B37")
    val text = Color.parseColor("#F2F5F4")
    val muted = Color.parseColor("#9BA8A5")
    val amber = Color.parseColor("#E8B24A")
    val amberBg = Color.parseColor("#3B3220")
    val divider = Color.parseColor("#262D2C")
    val inputBg = Color.parseColor("#151A19")
}

/** Иконка, нарисованная IconArt, в цветном бейдже. */
class IconBadge(ctx: Context, private var ic: Ic, private var color: Int = Pal.accent, private val bgColor: Int = Pal.badgeBg, private val szDp: Float = 44f) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var bmp: Bitmap? = null

    fun set(ic: Ic, color: Int = Pal.accent) { this.ic = ic; this.color = color; bmp = null; invalidate() }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = (szDp * d).toInt(); setMeasuredDimension(s, s)
    }

    /** Иконка рисуется в программный растр и там перекрашивается: SRC_IN на аппаратном холсте заливает весь квадрат. */
    private fun render(): Bitmap {
        val s = (szDp * d).toInt().coerceAtLeast(1)
        val raw = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val rc = Canvas(raw)
        val k = s * 0.24f
        rc.save(); rc.translate(s / 2f, s / 2f); rc.scale(k, k)
        IconArt.draw(rc, ic, 0f, 0f)
        rc.restore()
        val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN) }
        Canvas(out).drawBitmap(raw, 0f, 0f, tp)
        raw.recycle()
        bmp = out
        return out
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        p.style = Paint.Style.FILL; p.color = bgColor
        c.drawRoundRect(RectF(0f, 0f, w, h), w * 0.32f, w * 0.32f, p)
        val b = bmp ?: render()
        c.drawBitmap(b, (w - b.width) / 2f, (h - b.height) / 2f, null)
    }
}

/** Общие строители новых экранов. */
object Style {
    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun shape(fill: Int, stroke: Int, rDp: Float, strokeDp: Float = 1f, ctx: Context? = null): GradientDrawable {
        val d = ctx?.resources?.displayMetrics?.density ?: 1f
        return GradientDrawable().apply {
            setColor(fill)
            if (strokeDp > 0f) setStroke((strokeDp * d).toInt().coerceAtLeast(1), stroke)
            cornerRadius = rDp * d
        }
    }

    fun bg(ctx: Context): android.graphics.drawable.Drawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Pal.bgTop, Pal.bg)).apply { gradientType = GradientDrawable.LINEAR_GRADIENT }

    fun card(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(Pal.card, Pal.cardStroke, 20f, 1f, ctx)
        setPadding(dp(ctx, 14f), dp(ctx, 12f), dp(ctx, 14f), dp(ctx, 12f))
    }

    fun tv(ctx: Context, t: String, size: Float = 14f, color: Int = Pal.text, bold: Boolean = false): TextView = TextView(ctx).apply {
        text = t; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    /** Заголовок раздела: «СТАТУС ───────» */
    fun section(ctx: Context, title: String): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(ctx, 4f), dp(ctx, 18f), 0, dp(ctx, 8f))
        addView(TextView(ctx).apply {
            text = title.uppercase(); textSize = 11.5f; setTextColor(Pal.accent); typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
        })
        addView(View(ctx).apply {
            background = GradientDrawable().apply { setColor(Pal.divider); cornerRadius = 2f }
            layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 1f), 1f).apply { leftMargin = dp(ctx, 12f) }
        })
    }

    /** Строка-карточка: иконка, заголовок, справа стрелка или янтарная пилюля. */
    fun row(ctx: Context, title: String, ic: Ic, onClick: (() -> Unit)? = null): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = shape(Pal.card, Pal.cardStroke, 20f, 1f, ctx)
            setPadding(dp(ctx, 12f), dp(ctx, 11f), dp(ctx, 12f), dp(ctx, 11f))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(ctx, 8f) }
            minimumHeight = dp(ctx, 62f)
        }
        row.addView(IconBadge(ctx, ic), LinearLayout.LayoutParams(dp(ctx, 44f), dp(ctx, 44f)))
        row.addView(tv(ctx, title, 15f, Pal.text, true).apply { maxLines = 2 }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(ctx, 12f) })
        row.addView(tv(ctx, "›", 21f, Pal.muted).apply { typeface = Typeface.DEFAULT_BOLD }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(ctx, 8f) })
        if (onClick != null) {
            row.isClickable = true
            val mask = shape(Color.WHITE, Color.WHITE, 20f, 0f, ctx)
            row.background = RippleDrawable(ColorStateList.valueOf(Theme.alpha(Pal.accent, 0x40)), shape(Pal.card, Pal.cardStroke, 20f, 1f, ctx), mask)
            row.setOnClickListener { row.animate().scaleX(0.98f).scaleY(0.98f).setDuration(70).withEndAction { row.animate().scaleX(1f).scaleY(1f).setDuration(140).start() }.start(); onClick() }
        }
        return row
    }

    /** Маленькая пилюля (напр. янтарная «Включить»). */
    fun pill(ctx: Context, t: String, fg: Int = Pal.amber, bg: Int = Pal.amberBg): TextView = TextView(ctx).apply {
        text = t; textSize = 12f; setTextColor(fg); typeface = Typeface.DEFAULT_BOLD
        background = shape(bg, bg, 100f, 0f, ctx)
        setPadding(dp(ctx, 12f), dp(ctx, 6f), dp(ctx, 12f), dp(ctx, 6f))
    }

    /** Большая бирюзовая кнопка. */
    fun primary(ctx: Context, t: String, onClick: () -> Unit): TextView = TextView(ctx).apply {
        text = t; textSize = 15.5f; setTextColor(Pal.accentDeep); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        setPadding(dp(ctx, 16f), dp(ctx, 16f), dp(ctx, 16f), dp(ctx, 16f))
        val base = shape(Pal.accent, Pal.accent, 16f, 0f, ctx)
        background = RippleDrawable(ColorStateList.valueOf(Theme.alpha(Pal.accentDeep, 0x40)), base, shape(Color.WHITE, Color.WHITE, 16f, 0f, ctx))
        setOnClickListener { animate().scaleX(0.97f).scaleY(0.97f).setDuration(80).withEndAction { animate().scaleX(1f).scaleY(1f).setDuration(160).start() }.start(); onClick() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(ctx, 6f); bottomMargin = dp(ctx, 8f) }
    }

    /** Тёмное поле ввода. */
    fun input(ctx: Context, hintText: String, value: String, password: Boolean = false): EditText = EditText(ctx).apply {
        hint = hintText; setText(value)
        setTextColor(Pal.text); setHintTextColor(Pal.muted); textSize = 15f
        background = shape(Pal.inputBg, Pal.cardStroke, 12f, 1f, ctx)
        setPadding(dp(ctx, 14f), dp(ctx, 13f), dp(ctx, 14f), dp(ctx, 13f))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(ctx, 8f) }
        if (password) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
        }
    }

    fun checkbox(ctx: Context, t: String, checked: Boolean, onChange: (Boolean) -> Unit): CheckBox = CheckBox(ctx).apply {
        text = t; textSize = 14f; setTextColor(Pal.text)
        buttonTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accent, Pal.muted))
        isChecked = checked
        setOnCheckedChangeListener { _, v -> onChange(v) }
        setPadding(dp(ctx, 2f), dp(ctx, 8f), 0, dp(ctx, 2f))
    }

    fun switch(ctx: Context, checked: Boolean, onChange: (Boolean) -> Unit): Switch = Switch(ctx).apply {
        isChecked = checked
        thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accent, Color.parseColor("#7A8482")))
        trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accentDim(), Color.parseColor("#2E3635")))
        setOnCheckedChangeListener { _, v -> onChange(v) }
    }

    private fun accentDim(): Int = Theme.alpha(Pal.accent, 0x80)

    /** Бирюзовая полоса слайдера. */
    fun tintSlider(sb: android.widget.SeekBar) {
        sb.progressTintList = ColorStateList.valueOf(Pal.accent)
        sb.thumbTintList = ColorStateList.valueOf(Pal.accent)
        sb.progressBackgroundTintList = ColorStateList.valueOf(Pal.divider)
    }
}
