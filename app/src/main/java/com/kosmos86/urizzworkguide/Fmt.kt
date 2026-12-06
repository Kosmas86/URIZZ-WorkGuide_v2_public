package com.kosmos86.urizzworkguide

import java.util.Locale

// Общие форматтеры для списков, деталей дня и отчётов.
// Раньше функции formatQty копировались в WorkAdapter, EntryFragment и DayDetailActivity.
object Fmt {
    private val loc: Locale get() = Locale.forLanguageTag("ru")

    // Количество: целые — без дробной части («3»), дробные — с одним знаком («3,5»)
    fun qty(value: Double): String =
        if (value % 1.0 == 0.0) value.toInt().toString()
        else String.format(loc, "%.1f", value)

    // Часы: целые — без дробной части, дробные — с двумя знаками
    fun hours(value: Double): String =
        if (value % 1.0 == 0.0) value.toInt().toString()
        else String.format(loc, "%.2f", value)
}
