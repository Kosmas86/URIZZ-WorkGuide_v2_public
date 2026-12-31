package com.kosmos86.urizzworkguide

import android.content.SharedPreferences
import java.time.LocalDate


data class Operand(
    val name: String,
    val percent: Double,
    val base: Int,
    val enabled: Boolean = true
)

object PayCalc {
    data class Params(
        val salary: Double,
        val shiftsPerMonth: Double,
        val ndfl: Double,
        val shiftHours: Double,
        val operands: List<Operand>
    )

    fun paramsFor(db: DbHelper, prefs: SharedPreferences, year: Int, month: Int): Params {
        val base = fromPrefs(prefs)
        val shifts = db.workDaysInMonth(year, month)
        return if (shifts > 0) base.copy(shiftsPerMonth = shifts.toDouble()) else base
    }

    /**
     * Параметры дня по настройкам, действовавшим НА ЕГО ДАТУ (таблица settings_history).
     * Настройки меняются только текущей датой и применяются к текущим и будущим дням.
     * Смены берутся из календаря месяца этого дня.
     */
    fun paramsForDate(db: DbHelper, prefs: SharedPreferences, date: LocalDate): Params {
        val snap = db.settingsForDate(date)
        val base = Params(
            salary = snap.salary,
            shiftsPerMonth = snap.shiftsPerMonth,
            ndfl = snap.ndfl,
            shiftHours = snap.shiftHours,
            operands = snap.operands
        )
        val shifts = db.workDaysInMonth(date.year, date.monthValue)
        return if (shifts > 0) base.copy(shiftsPerMonth = shifts.toDouble()) else base
    }


    fun fromPrefs(prefs: SharedPreferences): Params {
        return Params(
            salary = PreferencesHelper.getSalary(prefs),
            shiftsPerMonth = PreferencesHelper.getShiftsPerMonth(prefs),
            ndfl = PreferencesHelper.getNdfl(prefs),
            shiftHours = PreferencesHelper.getShiftHours(prefs),
            operands = PreferencesHelper.readOperands(prefs)
        )
    }

    fun defaultOperands(): List<Operand> = listOf(
        Operand("Премия", 35.0, 0),
        Operand("Районный коэффициент", 70.0, 1),
        Operand("Северная надбавка", 50.0, 1)
    )

    fun baseName(base: Int): String = when (base) {
        0 -> "Оклад"
        1 -> "Оклад + премия + переработка"
        else -> "Переработка"
    }

    private fun sumOf(p: Params, base: Int): Double =
        p.operands.filter { it.enabled && it.base == base }.sumOf { it.percent / 100.0 }

    fun dayOklad(p: Params): Double =
        if (p.shiftsPerMonth > 0) p.salary / p.shiftsPerMonth else 0.0

    fun okladHour(p: Params): Double =
        if (p.shiftHours > 0) dayOklad(p) / p.shiftHours else 0.0

    fun normHour(p: Params): Double = okladHour(p) * (1 + sumOf(p, 0)) * (1 + sumOf(p, 1))
    fun overHour(p: Params): Double = okladHour(p) * (1 + sumOf(p, 1) + sumOf(p, 2))

    fun dayGross(p: Params, hours: Double): Double {
        val inNorm = minOf(hours, p.shiftHours)
        val over = (hours - p.shiftHours).coerceAtLeast(0.0)
        return inNorm * normHour(p) + over * overHour(p)
    }

    fun monthGross(p: Params): Double = p.salary * (1 + sumOf(p, 0)) * (1 + sumOf(p, 1))
    fun net(p: Params, gross: Double): Double = gross * (1 - p.ndfl)

    /**
     * Сумма для отображения на экранах.
     * Учитывает переключатель «начислено / на руки» из настроек:
     * при «на руки» из начисления вычитается НДФЛ, округление — то же, что и в базе.
     * Экспорты и бэкап вызывают её НЕ вызывают — там всегда начисление.
     */
    fun displayAmount(prefs: SharedPreferences, gross: Double): Double =
        if (PreferencesHelper.isShowNet(prefs))
            Fmt.round2(gross * (1 - PreferencesHelper.getNdfl(prefs)))
        else gross

}