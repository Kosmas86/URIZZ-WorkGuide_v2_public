package com.kosmos86.urizzworkguide

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.Locale

/**
 * ViewModel главного экрана: расчёт дохода за период, топ работ,
 * прогресс смен и сравнение с прошлым месяцем.
 * Все деньги — по единому расчёту Settlement (за facets, Excel, CSV и история).
 * Фрагмент только собирает диапазон и показывает данные из state.
 */
class HomeViewModel(app: Application) : AndroidViewModel(app) {

    private val db = DbHelper.get(app)
    // Контекст приложения: prefs нужны только на чтение — жить здесь им безопасно
    private val prefs = app.getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableLiveData<HomeState>()
    val state: LiveData<HomeState> = _state

    fun load(from: String, to: String, isCurrentMonth: Boolean) {
        viewModelScope.launch {
            val data = withContext(Dispatchers.IO) {
                val res = Settlement.build(db, prefs, from, to)

                // Крупная сумма: закрытый месяц — итог с зачётом,
                // живой — сырая база дней плюс дельты
                val grossTotal = res.finalGross ?: Fmt.round2(
                    res.rows.sumOf { it.record.earnings + (it.deltaEarnings ?: 0.0) }
                )

                // Разложение на нормо-часы и переработку — по снимкам настроек месяца,
                // тем же ставкам, что использовал Settlement при расчёте итога
                var normHours = 0.0
                var overHours = 0.0
                var overEarn = 0.0
                res.rows.forEach { r ->
                    val date = runCatching { LocalDate.parse(r.record.date) }.getOrNull()
                        ?: return@forEach
                    val p = PayCalc.paramsForDate(db, prefs, date)
                    val base = r.record.totalHours.coerceAtMost(p.shiftHours)
                    val over = ((r.record.totalHours - p.shiftHours).coerceAtLeast(0.0) -
                            (r.strippedHours ?: 0.0)).coerceAtLeast(0.0)
                    normHours += base + (r.coveredHours ?: 0.0)
                    overHours += over
                    overEarn += over * PayCalc.overHour(p)
                }
                normHours = Fmt.round2(normHours)
                overHours = Fmt.round2(overHours)
                overEarn = Fmt.round2(overEarn)
                val normEarn = Fmt.round2(grossTotal - overEarn)

                // Прогресс смен (только в режиме «Текущий месяц»)
                var planned = 0
                if (isCurrentMonth) {
                    val now = LocalDate.now()
                    planned = db.workDaysInMonth(now.year, now.monthValue)
                }

                // Сравнение с прошлым месяцем — тоже по Settlement
                var prevDiff: Double? = null
                var prevPct = 0.0
                if (isCurrentMonth) {
                    val prev = LocalDate.now().minusMonths(1)
                    val pf = String.format(Locale.US, "%04d-%02d-01", prev.year, prev.monthValue)
                    val pl = String.format(Locale.US, "%04d-%02d-%02d",
                        prev.year, prev.monthValue, prev.lengthOfMonth())
                    val prevRes = Settlement.build(db, prefs, pf, pl)
                    val prevGross = prevRes.finalGross ?: Fmt.round2(
                        prevRes.rows.sumOf { it.record.earnings + (it.deltaEarnings ?: 0.0) }
                    )
                    if (prevGross > 0.0) {
                        prevDiff = Fmt.round2(grossTotal - prevGross)
                        prevPct = prevDiff / prevGross * 100
                    }
                }

                // Топ работ периода
                val totals = mutableMapOf<Long, Double>()
                res.rows.forEach { r ->
                    db.getDayWorks(r.record.id).forEach { line ->
                        totals[line.work.id] = (totals[line.work.id] ?: 0.0) + line.qty
                    }
                }
                val loc = Locale.forLanguageTag("ru")
                val top = totals.entries.sortedByDescending { it.value }.take(5).map { (id, qty) ->
                    val w = db.getWorkById(id)
                    String.format(loc, "%s  %s   ×%s", w?.code ?: "?", w?.name ?: "", Fmt.qty(qty))
                }

                // Последние дни: суммы после зачёта, в GROSS —
                // фрагмент сам приводит их к режиму отображения
                val recent = res.rows.sortedByDescending { it.record.date }.take(3).map { r ->
                    val amount = r.adjustedEarnings
                        ?: (r.record.earnings + (r.deltaEarnings ?: 0.0))
                    r.record.copy(earnings = Fmt.round2(amount))
                }

                Data(
                    grossTotal = grossTotal,
                    normHours = normHours,
                    normEarn = normEarn,
                    overHours = overHours,
                    overEarn = overEarn,
                    daysInPeriod = res.rows.size,
                    planned = planned,
                    prevDiff = prevDiff,
                    prevPct = prevPct,
                    top = top,
                    recentDays = recent
                )
            }

            // Главный экран всегда показывает ОБА режима сразу:
            // большая цифра и блок 2×2 — «на руки», строка под ней — gross.
            // Настройка «показывать с вычетом НДФЛ» здесь не применяется.
            // getNdfl возвращает долю (0.13), а не проценты — как в PayCalc.net/displayAmount.
            val ndflRate = PreferencesHelper.getNdfl(prefs)
            val netOf: (Double) -> Double = { Fmt.round2(it * (1 - ndflRate)) }

            _state.value = HomeState(
                incomeNet = Fmt.money(netOf(data.grossTotal)) + " ₽",
                incomeGross = "До вычета НДФЛ: ${Fmt.money(data.grossTotal)} ₽",
                totalHours = "${Fmt.hours(data.normHours)} ч",
                result = Fmt.money(netOf(data.normEarn)) + " ₽",
                overtime = "${Fmt.hours(data.overHours)} ч",
                overtimeEarn = Fmt.money(netOf(data.overEarn)) + " ₽",
                daysInPeriod = data.daysInPeriod,
                planned = data.planned,
                prevDiff = data.prevDiff?.let { netOf(it) },
                prevPct = data.prevPct,
                top = data.top,
                recentDays = data.recentDays
            )
        }
    }


    // Носитель сырых данных из фона — до форматирования в строки
    private data class Data(
        val grossTotal: Double,
        val normHours: Double,
        val normEarn: Double,
        val overHours: Double,
        val overEarn: Double,
        val daysInPeriod: Int,
        val planned: Int,
        val prevDiff: Double?,
        val prevPct: Double,
        val top: List<String>,
        val recentDays: List<DayRecord>
    )
}

data class HomeState(
    val incomeNet: String,
    val incomeGross: String,
    val totalHours: String,
    val result: String,
    val overtime: String,
    val overtimeEarn: String,
    val daysInPeriod: Int,
    val planned: Int,
    val prevDiff: Double?,
    val prevPct: Double,
    val top: List<String>,
    val recentDays: List<DayRecord>
)
