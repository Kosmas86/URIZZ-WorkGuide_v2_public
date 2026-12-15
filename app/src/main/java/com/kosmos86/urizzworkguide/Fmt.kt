package com.kosmos86.urizzworkguide

import java.text.SimpleDateFormat
import java.util.Locale

// Общие форматтеры для списков, деталей дня и отчётов.
object Fmt {
    private val loc: Locale get() = Locale.forLanguageTag("ru")

    // Форматтеры дат: ISO для внутренних операций, ru — для отображения пользователю
    private val isoFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val ruFormat = SimpleDateFormat("dd.MM.yyyy", Locale.forLanguageTag("ru"))

    // Количество: целые — без дробной части («3»), дробные — с одним знаком («3,5»)
    fun qty(value: Double): String =
        if (value % 1.0 == 0.0) value.toInt().toString()
        else String.format(loc, "%.1f", value)

    // Часы: целые — без дробной части, дробные — с двумя знаками
    fun hours(value: Double): String =
        if (value % 1.0 == 0.0) value.toInt().toString()
        else String.format(loc, "%.2f", value)

    // Дата: "2026-12-13" → "13.12.2026"
    // Если дата в другом формате (не ISO) — вернёт исходную строку без падения
    fun dateRu(isoDate: String): String {
        return try {
            ruFormat.format(isoFormat.parse(isoDate)!!)
        } catch (e: Exception) {
            isoDate
        }
    }
}