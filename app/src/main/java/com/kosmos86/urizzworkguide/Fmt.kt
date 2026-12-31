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

    // Часы: всегда два знака — 8,00; 12,04
    fun hours(value: Double): String = String.format(loc, "%.2f", value)

    // Деньги: всегда два знака — 63 170,25
    fun money(value: Double): String = String.format(loc, "%,.2f", value)

    /**
     * Единая точка округления до копеек/сотых: база, экран и ручной пересчёт
     * совпадают один в один.
     *
     * Используем «школьное» округление (round-half-up):
     *   2.345 → 2.35
     *   2.355 → 2.36
     * В отличие от kotlin.math.round(), который даёт банковское
     * (round-half-to-even): 2.345 → 2.34.
     *
     * Для денег (доход, переработка) это ожидаемое поведение.
     * Если когда-нибудь возникнут отрицательные значения — нужен
     * отдельный алгоритм (BigDecimal.setScale(2, HALF_UP) или знак-зависимый),
     * но в этом приложении деньги всегда ≥ 0.
     */
    fun round2(value: Double): Double = kotlin.math.floor(value * 100.0 + 0.5) / 100.0

    /** "2026-12-19" → LocalDate; null, если строка битая — без краша */
    fun parse(iso: String): LocalDate? = runCatching { LocalDate.parse(iso) }.getOrNull()

    // Дата: "2026-12-19" → "19.12.2026"
    fun dateRu(isoDate: String): String = parse(isoDate)?.format(ruDate) ?: isoDate

    // Длинная дата: "2026-12-19" → "19 декабря 2026"
    fun dateRuLong(isoDate: String): String = parse(isoDate)?.format(ruDateLong) ?: isoDate

    // Метка времени для имён файлов: "20261219_2245"
    fun stamp(): String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmm"))

    /** Очистка строки для имени файла: запрещённые символы → «_», обрезка, фолбэк. */
    fun safeForFileName(name: String, maxLen: Int, fallback: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\s]"), "_").take(maxLen).ifBlank { fallback }


    // Сегодняшняя дата в ISO-формате: "2026-12-22"
    fun todayIso(): String = LocalDate.now().toString()
}