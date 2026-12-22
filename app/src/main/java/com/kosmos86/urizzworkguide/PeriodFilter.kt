package com.kosmos86.urizzworkguide

import android.app.DatePickerDialog
import android.content.Context
import android.widget.TextView
import java.time.LocalDate

// Общий фильтр периода для HomeFragment и HistoryFragment.
// mode: 0 — текущий месяц, 1 — прошлый месяц, 2 — произвольный интервал.
// Вынесен из фрагментов, чтобы логика периода не дублировалась.
class PeriodFilter(private val context: Context) {

    var mode = 0

    private var customFrom = LocalDate.now().toString()
    private var customTo = customFrom

    // Переключение на «произвольный период»: интервал — от начала месяца до сегодня
    fun resetCustomToCurrentMonth() {
        val now = LocalDate.now()
        customTo = now.toString()
        customFrom = now.withDayOfMonth(1).toString()
    }

    // Подписи полей дат в ISO-формате — на экране в виде 19.12.2026
    fun updateLabels(textFrom: TextView, textTo: TextView) {
        textFrom.text = Fmt.dateRu(customFrom)
        textTo.text = Fmt.dateRu(customTo)
    }

    // Выбор даты начала или конца произвольного периода.
    // После выбора обновляет подписи и вызывает onChange() (load/render во фрагментах)
    fun pickDate(isFrom: Boolean, textFrom: TextView, textTo: TextView, onChange: () -> Unit) {
        val current = Fmt.parse(if (isFrom) customFrom else customTo) ?: LocalDate.now()
        DatePickerDialog(context, { _, y, m, d ->
            val picked = LocalDate.of(y, m + 1, d)
            if (isFrom) customFrom = picked.toString() else customTo = picked.toString()
            updateLabels(textFrom, textTo)
            onChange()
        }, current.year, current.monthValue - 1, current.dayOfMonth).show()
    }

    // Текущий интервал в ISO: (от, до)
    fun rangeFor(): Pair<String, String> = when (mode) {
        1 -> {
            val prev = LocalDate.now().minusMonths(1)
            prev.withDayOfMonth(1).toString() to prev.withDayOfMonth(prev.lengthOfMonth()).toString()
        }
        2 -> customFrom to customTo
        else -> {
            val now = LocalDate.now()
            now.withDayOfMonth(1).toString() to now.toString()
        }
    }
}
