package com.kosmos86.urizzworkguide

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable

/** Общие фоны в стиле «тень-подложка + плоское лицо», как у кнопок палитры. */
object CellBackgrounds {

    /**
     * Фон клетки календаря: нижний слой — тень (сдвинута вниз-вправо),
     * верхний — плоский цветной квадрат со скруглением, без рамки.
     */
    fun dayCell(context: Context, fillColor: Int, shadowColor: Int): Drawable {
        val d = context.resources.displayMetrics.density
        val radius = 14f * d
        val insetX = (2 * d).toInt()
        val insetY = (4 * d).toInt()

        val shadow = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(shadowColor)
        }
        val face = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(fillColor)
        }
        return LayerDrawable(arrayOf(shadow, face)).apply {
            setLayerInset(0, insetX, insetY, 0, 0)   // тень: вниз-вправо
            setLayerInset(1, 0, 0, insetX, insetY)   // лицо клетки
        }
    }
}
