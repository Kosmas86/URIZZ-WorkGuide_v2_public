package com.kosmos86.urizzworkguide

import java.time.LocalDate

// Информация для карточки дня в списке истории
data class DayCardInfo(
    val closedMonth: Boolean = false,      // месяц уже закрыт — зачёт применён
    val adjustedEarnings: Double? = null,  // начисление с учётом зачёта
    val coveredHours: Double? = null,      // сколько часов добрано из переработки
    val uncoveredHours: Double? = null,     // непокрытый недобор,
    val strippedHours: Double? = null
)

// Итог месячного зачёта: переработка покрывает недобор только внутри одного месяца
data class MonthSettlement(
    val overtimeHours: Double,             // вся переработка месяца
    val deficitHours: Double,              // весь недобор месяца
    val coveredHours: Double,              // покрыто банком переработки
    val coveredByDay: Map<Long, Double>,   // id дня → сколько часов добрано из переработки
    val strippedByDay: Map<Long, Double>,  // id дня → сколько часов переработки изъято зачётом
    val uncoveredByDay: Map<Long, Double>, // id дня → непокрытый недобор, часов
    val uncoveredMoney: Double,            // непокрытый минус в ₽ (справочно, уже не в итогах)
    val finalGross: Double,                // итог месяца после зачёта
    val adjustments: Map<Long, Double>     // id дня → начисление с учётом зачёта
)

object MonthSettle {

    /**
     * days — все дни месяца из базы (дни со статусом «рабочий»).
     * Механика:
     *  - недобор дня = (норма − часы), включая 0 часов = минус на всю норму;
     *  - covered = min(вся переработка; весь недобор) — недобор перекрывается
     *    переработкой в любом порядке по месяцу;
     *  - добранная часть недобора оплачивается как нормо-часы (полная смена),
     *    а у переработки с этих часов снимается оплата по over-ставке;
     *  - непокрытый остаток недобора уже не выплачен в дневных начислениях —
     *    он показывается справочно минусом и повторно не вычитается;
     *  - дни с датой позже today в зачёте не участвуют.
     */
    fun settle(days: List<DayRecord>, p: PayCalc.Params, today: LocalDate): MonthSettlement {
        val shift = p.shiftHours
        val norm = PayCalc.normHour(p)
        val over = PayCalc.overHour(p)

        data class Raw(val day: DayRecord, val deficit: Double, val overtime: Double)

        val raws = days.mapNotNull { d ->
            val date = Fmt.parse(d.date) ?: return@mapNotNull null
            if (date.isAfter(today)) return@mapNotNull null
            Raw(d, (shift - d.totalHours).coerceAtLeast(0.0), (d.totalHours - shift).coerceAtLeast(0.0))
        }
        val totalOT = raws.sumOf { it.overtime }
        val totalDef = raws.sumOf { it.deficit }
        val covered = minOf(totalOT, totalDef)

        // Добираем недоборы по хронологии, банк переработки тратим тоже по хронологии
        var left = covered
        val addByDay = mutableMapOf<Long, Double>()
        raws.sortedBy { it.day.date }.forEach { r ->
            if (left <= 1e-9) return@forEach
            if (r.deficit <= 0.0) return@forEach
            val c = minOf(left, r.deficit)
            addByDay[r.day.id] = c
            left -= c
        }
        var leftOver = covered
        val stripByDay = mutableMapOf<Long, Double>()
        raws.sortedBy { it.day.date }.forEach { r ->
            if (leftOver <= 1e-9) return@forEach
            if (r.overtime <= 0.0) return@forEach
            val c = minOf(leftOver, r.overtime)
            stripByDay[r.day.id] = c
            leftOver -= c
        }

        val adjustments = mutableMapOf<Long, Double>()
        val uncoveredByDay = mutableMapOf<Long, Double>()
        var final = 0.0
        raws.forEach { r ->
            val add = addByDay[r.day.id] ?: 0.0
            val strip = stripByDay[r.day.id] ?: 0.0
            val adj = when {
                r.deficit > 0.0 && add > 0.0 ->
                    if (add >= r.deficit - 1e-9) shift * norm          // день добит до полной нормы
                    else r.day.earnings + add * norm                   // частично добит
                r.overtime > 0.0 && strip > 0.0 ->
                    r.day.earnings - strip * over                      // с переработки снята оплата этих часов
                else -> r.day.earnings
            }
            adjustments[r.day.id] = Fmt.round2(adj)
            if (r.deficit > add + 1e-9) uncoveredByDay[r.day.id] = Fmt.round2(r.deficit - add)
            final += adjustments[r.day.id]!!
        }

        return MonthSettlement(
            overtimeHours = Fmt.round2(totalOT),
            deficitHours = Fmt.round2(totalDef),
            coveredHours = Fmt.round2(covered),
            coveredByDay = addByDay,
            strippedByDay = stripByDay,
            uncoveredByDay = uncoveredByDay,
            uncoveredMoney = -Fmt.round2((totalDef - covered) * norm),
            finalGross = Fmt.round2(final),
            adjustments = adjustments
        )
    }

    /** Месяц закрыт, если его последний день уже прошёл. */
    fun isClosed(year: Int, month: Int, today: LocalDate): Boolean =
        LocalDate.of(year, month, 1).plusMonths(1).minusDays(1).isBefore(today)
}
