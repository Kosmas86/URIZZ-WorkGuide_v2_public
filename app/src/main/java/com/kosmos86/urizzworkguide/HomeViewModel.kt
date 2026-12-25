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
            val p = PayCalc.fromPrefs(prefs)

            val data = withContext(Dispatchers.IO) {
                val days = db.getDaysBetween(from, to)
                val income = days.sumOf { it.earnings }

                // Переработка, её заработок и нормо-часы — по параметрам месяца каждого дня,
                // как в истории: смены берём из базы, а не из настроек.
                // Нормо-часы дня = первые shiftHours смены (если смена короче — все её часы)
                val paramsCache = mutableMapOf<Pair<Int, Int>, PayCalc.Params>()
                var over = 0.0
                var overEarnSum = 0.0
                var normEarnSum = 0.0
                var normHours = 0.0
                days.forEach { d ->
                    val date = Fmt.parse(d.date) ?: return@forEach
                    val pd = paramsCache.getOrPut(date.year to date.monthValue) {
                        PayCalc.paramsFor(db, prefs, date.year, date.monthValue)
                    }
                    val nh = d.totalHours.coerceAtMost(pd.shiftHours)
                    val o = (d.totalHours - pd.shiftHours).coerceAtLeast(0.0)
                    normHours += nh
                    over += o
                    overEarnSum += o * PayCalc.overHour(pd)
                    normEarnSum += nh * PayCalc.normHour(pd)
                }

                // Прогресс смен (только в режиме «Текущий месяц»)
                var planned = 0
                if (isCurrentMonth) {
                    val now = LocalDate.now()
                    planned = db.workDaysInMonth(now.year, now.monthValue)
                }

                // Сравнение с прошлым месяцем
                var prevDiff: Double? = null
                var prevPct = 0.0
                if (isCurrentMonth) {
                    val prev = LocalDate.now().minusMonths(1)
                    val prefix = String.format(Locale.US, "%04d-%02d", prev.year, prev.monthValue)
                    val prevDays = db.getAllDays().filter { it.date.startsWith(prefix) }
                    if (prevDays.isNotEmpty()) {
                        val old = prevDays.sumOf { it.earnings }
                        prevDiff = income - old
                        prevPct = if (old > 0) prevDiff / old * 100 else 0.0
                    }
                }

                // Топ работ периода
                val totals = mutableMapOf<Long, Double>()
                days.forEach { d ->
                    db.getDayWorks(d.id).forEach { line ->
                        totals[line.work.id] = (totals[line.work.id] ?: 0.0) + line.qty
                    }
                }
                val loc = Locale.forLanguageTag("ru")
                val top = totals.entries.sortedByDescending { it.value }.take(5).map { (id, qty) ->
                    val w = db.getWorkById(id)
                    String.format(loc, "%s  %s   ×%s", w?.code ?: "?", w?.name ?: "", Fmt.qty(qty))
                }

                Data(
                    daysInPeriod = days.size,
                    income = income,
                    normHours = normHours,
                    normEarn = normEarnSum,
                    overtime = over,
                    overtimeEarn = overEarnSum,
                    planned = planned,
                    prevDiff = prevDiff,
                    prevPct = prevPct,
                    top = top,
                    recentDays = db.getAllDays().take(3)
                )
            }
            val showNet = PreferencesHelper.isShowNet(prefs)


            _state.value = HomeState(
                incomeNet = Fmt.money(if (showNet) PayCalc.net(p, data.income) else data.income) + " ₽",
                incomeGross = if (showNet)
                    "До вычета НДФЛ: ${Fmt.money(data.income)} ₽"
                else
                    "На руки (без НДФЛ): ${Fmt.money(PayCalc.net(p, data.income))} ₽",
                totalHours = "${Fmt.hours(data.normHours)} ч",
                result = Fmt.money(if (showNet) PayCalc.net(p, data.normEarn) else data.normEarn) + " ₽",
                overtime = "${Fmt.hours(data.overtime)} ч",
                overtimeEarn = Fmt.money(if (showNet) PayCalc.net(p, data.overtimeEarn) else data.overtimeEarn) + " ₽",
                daysInPeriod = data.daysInPeriod,
                planned = data.planned,
                prevDiff = data.prevDiff?.let { if (showNet) Fmt.round2(it * (1 - p.ndfl)) else it },
                prevPct = data.prevPct,
                top = data.top,
                recentDays = data.recentDays
            )

        }
    }


    // Носитель сырых данных из фона — до форматирования в строки
    private data class Data(
        val daysInPeriod: Int,
        val income: Double,
        val normHours: Double,
        val normEarn: Double,
        val overtime: Double,
        val overtimeEarn: Double,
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
