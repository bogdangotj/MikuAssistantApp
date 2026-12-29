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
    private val red = Paint().apply { color = Color.parseColor("#E23B3B"); style = Paint.Style.FILL; isAntiAlias = false }
    private val redHi = Paint().apply { color = Color.parseColor("#F25555"); style = Paint.Style.FILL; isAntiAlias = false }
    private val redDark = Paint().apply { color = Color.parseColor("#A82727"); style = Paint.Style.FILL; isAntiAlias = false }
    private val white = Paint().apply { color = Color.parseColor("#F7F7F2"); style = Paint.Style.FILL; isAntiAlias = false }
    private val whiteShade = Paint().apply { color = Color.parseColor("#D3DADD"); style = Paint.Style.FILL; isAntiAlias = false }
    private val outline = Paint().apply { color = Color.parseColor("#5A1616"); style = Paint.Style.FILL; isAntiAlias = false }

    // Пиксельная сетка шапки: 0 — пусто, 1 — красный, 2 — светлый красный, 3 — тёмный красный,
    // 4 — белый, 5 — серо-белый (тень), 6 — контур.
    private val gw = 23
    private val gh = 15
    private val grid = Array(gh) { IntArray(gw) }

    init {
        // Колпак: конус, верхушка справа, основание внизу.
        for (y in 3..10) {
            val left = 16 - 2 * (y - 3)
            val right = 20
            for (x in left..right) {
                grid[y][x] = when (x) {
                    left, right -> 6
                    left + 1 -> 2
                    right - 1 -> 3
                    else -> 1
                }
            }
        }
        // Белая опушка.
        for (y in 11..14) {
            for (x in 2..22) {
                grid[y][x] = when {
                    y == 14 || x == 2 || x == 22 -> 6
                    y == 13 -> 5
                    else -> 4
                }
            }
        }
        // Помпон.
        for (y in 0..2) for (x in 20..22) {
            grid[y][x] = if (y == 2) 5 else 4
        }
    }

    override fun draw(c: Canvas) {
        base.setBounds(bounds)
        base.draw(c)
        val b = bounds
        val w = b.width().toFloat(); val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return

        val cell = (w * 0.44f) / gw
        val ox = b.left + w * 0.29f
        val oy = b.top + h * 0.07f

        for (y in 0 until gh) for (x in 0 until gw) {
            val p = when (grid[y][x]) {
                1 -> red
                2 -> redHi
                3 -> redDark
                4 -> white
                5 -> whiteShade
                6 -> outline
                else -> null
            } ?: continue
            val l = ox + x * cell
            val t = oy + y * cell
            // +1 px перекрытие, чтобы между пикселями не было щелей.
            c.drawRect(l, t, l + cell + 1f, t + cell + 1f, p)
        }
    }

    override fun setAlpha(alpha: Int) {
        base.alpha = alpha
        red.alpha = alpha; redHi.alpha = alpha; redDark.alpha = alpha
        white.alpha = alpha; whiteShade.alpha = alpha; outline.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) { base.colorFilter = colorFilter; invalidateSelf() }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getConstantState(): ConstantState? = base.constantState

    override fun mutate(): Drawable { base.mutate(); return this }
}
