package com.kosmos86.urizzworkguide

import android.content.SharedPreferences
import java.time.LocalDate

/**
 * Единый расчёт периода для всех потребителей: экран истории, Excel-отчёт,
 * CSV-выгрузка. Считает по снимку настроек каждого месяца (PayCalc.paramsForDate),
 * применяет зачёт закрытых месяцев (MonthSettle) и возвращает готовые строки.
 */
object Settlement {

    /** Одна строка периода — готовая к показу и к экспорту. */
    data class DayRow(
        val record: DayRecord,
        val closedMonth: Boolean,
        val adjustedEarnings: Double?,  // закрытый месяц: итоговая сумма после зачёта (или null, если не менялась)
        val deltaEarnings: Double?,     // живой месяц: дельта (+переработка / −недобор)
        val coveredHours: Double?,      // добрано переработкой
        val uncoveredHours: Double?,    // не покрытый недобор
        val strippedHours: Double?,     // снято зачётом с переработки
        val shiftHours: Double,         // ставки снимка месяца — для отчётов
        val normHour: Double,
        val overHour: Double
    )

    data class Result(
        val rows: List<DayRow>,
        val finalGross: Double?,        // итог закрытых месяцев после зачёта (null — закрытых нет)
        val uncoveredMoney: Double,     // суммарный непокрытый недобор
        val missingWorkDays: Int,       // рабочие дни периода без записей (справочно)
        val totalHours: Double,
        val totalOvertimeRaw: Double    // переработка до зачёта (для отчётов)
    )

    fun build(
        db: DbHelper,
        prefs: SharedPreferences,
        from: String,
        to: String,
        today: LocalDate = LocalDate.now()
    ): Result {
        val days = db.getDaysBetween(from, to)

        val paramsCache = mutableMapOf<Pair<Int, Int>, PayCalc.Params>()
        fun paramsFor(date: LocalDate): PayCalc.Params =
            paramsCache.getOrPut(date.year to date.monthValue) {
                PayCalc.paramsForDate(db, prefs, date)
            }

        val rows = mutableListOf<DayRow>()
        var finalGross = 0.0
        var uncoveredMoney = 0.0
        var hasClosed = false

        days.groupBy { d ->
            (Fmt.parse(d.date) ?: today).let { it.year to it.monthValue }
        }.forEach { (ym, list) ->
            if (MonthSettle.isClosed(ym.first, ym.second, today)) {
                hasClosed = true
                val p = paramsFor(LocalDate.of(ym.first, ym.second, 1))
                val s = MonthSettle.settle(list, p, today)
                finalGross += s.finalGross
                uncoveredMoney += s.uncoveredMoney
                list.forEach { d ->
                    rows += DayRow(
                        record = d,
                        closedMonth = true,
                        adjustedEarnings = s.adjustments[d.id] ?: d.earnings,
                        deltaEarnings = null,
                        coveredHours = s.coveredByDay[d.id]?.takeIf { it > 0 },
                        uncoveredHours = s.uncoveredByDay[d.id]?.takeIf { it > 0 },
                        strippedHours = s.strippedByDay[d.id]?.takeIf { it > 0 },
                        shiftHours = p.shiftHours,
                        normHour = PayCalc.normHour(p),
                        overHour = PayCalc.overHour(p)
                    )
                }
            } else {
                list.forEach { d ->
                    val date = Fmt.parse(d.date) ?: return@forEach
                    val p = paramsFor(date)
                    val amount = when {
                        d.overtimeHours > 0.0 -> d.overtimeHours * PayCalc.overHour(p)
                        d.totalHours < p.shiftHours ->
                            -((p.shiftHours - d.totalHours) * PayCalc.normHour(p))
                        else -> 0.0
                    }
                    rows += DayRow(
                        record = d,
                        closedMonth = false,
                        adjustedEarnings = null,
                        deltaEarnings = Fmt.round2(amount),
                        coveredHours = null,
                        uncoveredHours =
                            (p.shiftHours - d.totalHours).takeIf { d.totalHours in 0.0..p.shiftHours },
                        strippedHours = null,
                        shiftHours = p.shiftHours,
                        normHour = PayCalc.normHour(p),
                        overHour = PayCalc.overHour(p)
                    )
                }
            }
        }

        // Рабочие дни периода без записей: календарь «рабочий», дата наступила,
        // но записи нет
        var missing = 0
        val recordDates = days.map { it.date }.toSet()
        val start = Fmt.parse(from)
        val end = Fmt.parse(to)
        if (start != null && end != null) {
            var monthCursor = start.withDayOfMonth(1)
            while (!monthCursor.isAfter(end)) {
                db.getMonthCalendar(monthCursor.year, monthCursor.monthValue)
                    .forEach { (date, cal) ->
                        val d = Fmt.parse(date) ?: return@forEach
                        if (cal.first &&
                            !d.isBefore(start) && !d.isAfter(end) &&
                            !d.isAfter(today) &&
                            date !in recordDates
                        ) missing++
                    }
                monthCursor = monthCursor.plusMonths(1)
            }
        }

        return Result(
            rows = rows,
            finalGross = if (hasClosed) Fmt.round2(finalGross) else null,
            uncoveredMoney = uncoveredMoney,
            missingWorkDays = missing,
            totalHours = Fmt.round2(rows.sumOf { it.record.totalHours }),
            totalOvertimeRaw = Fmt.round2(rows.sumOf { it.record.overtimeHours })
        )
    }
}
