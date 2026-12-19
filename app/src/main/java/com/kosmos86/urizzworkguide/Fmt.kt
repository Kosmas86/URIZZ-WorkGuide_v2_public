package com.kosmos86.urizzworkguide

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// Общие форматтеры для списков, деталей дня и отчётов.
object Fmt {
    private val loc: Locale get() = Locale.forLanguageTag("ru")

    // Форматтеры дат: ISO для внутренних операций (совпадает с LocalDate.toString()),
    // ru — для отображения пользователю
    private val ruDate = DateTimeFormatter.ofPattern("dd.MM.yyyy", loc)
    private val ruDateLong = DateTimeFormatter.ofPattern("d MMMM yyyy", loc)

    // Количество: всегда целое (62, никогда не 62.0)
    fun qty(value: Double): String = value.toInt().toString()

    // Часы: целые — без дробной части, дробные — с двумя знаками
    fun hours(value: Double): String =
        if (value % 1.0 == 0.0) value.toInt().toString()
        else String.format(loc, "%.2f", value)

    /** "2026-12-19" → LocalDate; null, если строка битая — без краша */
    fun parse(iso: String): LocalDate? = runCatching { LocalDate.parse(iso) }.getOrNull()

    // Дата: "2026-12-19" → "19.12.2026"
    fun dateRu(isoDate: String): String = parse(isoDate)?.format(ruDate) ?: isoDate

    // Длинная дата: "2026-12-19" → "19 декабря 2026"
    fun dateRuLong(isoDate: String): String = parse(isoDate)?.format(ruDateLong) ?: isoDate

    // Метка времени для имён файлов: "20261219_2245"
    fun stamp(): String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmm"))

    // Сегодняшняя дата в ISO — как SimpleDateFormat("yyyy-MM-dd") раньше
    fun todayIso(): String = LocalDate.now().toString()
}
