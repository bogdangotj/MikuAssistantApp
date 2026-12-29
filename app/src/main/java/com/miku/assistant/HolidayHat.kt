package com.miku.assistant

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable

/** Праздничная шапка (Новый год) поверх Мику. Включается переключателем «Праздничные шапки». */
object HolidayHat {
    fun on(ctx: Context): Boolean = try { PrefsManager(ctx).holidayHeaders } catch (_: Throwable) { false }

    /** Обернуть картинку Мику шапкой, если переключатель включён. */
    fun wrap(ctx: Context, base: Drawable?): Drawable? {
        if (base == null || !on(ctx)) return base
        return if (base is HatDrawable) base else HatDrawable(base)
    }
}

class HatDrawable(private val base: Drawable) : Drawable() {
    private val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D93A3A"); style = Paint.Style.FILL }
    private val redDark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#A82727"); style = Paint.Style.FILL }
    private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F6F7F7"); style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7A1F1F"); style = Paint.Style.STROKE; strokeWidth = 2f
    }

    override fun draw(c: Canvas) {
        base.setBounds(bounds)
        base.draw(c)
        val b = bounds
        val w = b.width().toFloat(); val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        fun x(f: Float) = b.left + f * w
        fun y(f: Float) = b.top + f * h

        // Колпак: красный конус, загнутый к правому верхнему углу головы
        val cap = Path().apply {
            moveTo(x(0.35f), y(0.32f))
            cubicTo(x(0.36f), y(0.18f), x(0.48f), y(0.10f), x(0.64f), y(0.11f))
            cubicTo(x(0.61f), y(0.18f), x(0.62f), y(0.26f), x(0.67f), y(0.32f))
            close()
        }
        c.drawPath(cap, red)
        // Тень у основания
        val shade = Path().apply {
            moveTo(x(0.37f), y(0.30f)); lineTo(x(0.65f), y(0.30f)); lineTo(x(0.67f), y(0.32f))
            cubicTo(x(0.62f), y(0.26f), x(0.61f), y(0.18f), x(0.64f), y(0.11f))
            cubicTo(x(0.55f), y(0.10f), x(0.48f), y(0.13f), x(0.43f), y(0.18f))
            close()
        }
        c.drawPath(shade, redDark)
        c.drawPath(cap, line)

        // Белая опушка
        val brL = x(0.31f); val brR = x(0.71f); val brT = y(0.29f); val brB = y(0.36f)
        c.drawRoundRect(RectF(brL, brT, brR, brB), (brB - brT) * 0.5f, (brB - brT) * 0.5f, white)
        c.drawRoundRect(RectF(brL, brT, brR, brB), (brB - brT) * 0.5f, (brB - brT) * 0.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#7A1F1F"); style = Paint.Style.STROKE; strokeWidth = 2f
        })

        // Помпон
        val px = x(0.655f); val py = y(0.105f); val pr = h * 0.048f
        c.drawCircle(px, py, pr, white)
        c.drawCircle(px, py, pr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#7A1F1F"); style = Paint.Style.STROKE; strokeWidth = 2f
        })
    }

    override fun setAlpha(alpha: Int) {
        base.alpha = alpha
        red.alpha = alpha; redDark.alpha = alpha; white.alpha = alpha; line.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) { base.colorFilter = colorFilter; invalidateSelf() }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getConstantState(): ConstantState? = base.constantState

    override fun mutate(): Drawable { base.mutate(); return this }
}
