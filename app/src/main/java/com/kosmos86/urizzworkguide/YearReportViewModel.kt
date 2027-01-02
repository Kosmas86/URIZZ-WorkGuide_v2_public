package com.kosmos86.urizzworkguide

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.Locale

data class ReportRow(
    val monthNum: Int,      // 1..12, 0 — строка «Сумма за год»
    val title: String,
    val days: Int,
    val hours: Double,
    val earnings: Double
)

data class YearReportUiState(
    val year: Int = LocalDate.now().year,
    val rows: List<ReportRow> = emptyList(),
    val total: ReportRow? = null
)

class YearReportViewModel(app: Application) : AndroidViewModel(app) {

    private val db = DbHelper.get(app)
    private val prefs = app.getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(YearReportUiState())
    val state: StateFlow<YearReportUiState> = _state

    init {
        load(LocalDate.now().year)
    }
    private val monthNames = listOf(
        "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
        "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь"
    )

    fun shiftYear(delta: Int) = load(_state.value.year + delta)

    fun load(year: Int) {
        viewModelScope.launch {
            val days = withContext(Dispatchers.IO) {
                db.getDaysBetween("$year-01-01", "$year-12-31")
            }

            val rows = withContext(Dispatchers.IO) {
                // Сменой считаем день с внесёнными часами — пустые записи в таблицу не попадают
                val perMonth = days.groupBy {
                    (Fmt.parse(it.date) ?: LocalDate.now()).monthValue
                }
                (1..12).map { m ->
                    val list = perMonth[m].orEmpty()
                    ReportRow(
                        monthNum = m,
                        title = monthNames[m - 1],
                        days = list.count { it.totalHours > 0.0 },
                        hours = list.sumOf { it.totalHours },
                        earnings = list.sumOf { it.earnings }
                    )
                }
            }

            val total = ReportRow(
                monthNum = 0,
                title = "Сумма за год",
                days = rows.sumOf { it.days },
                hours = rows.sumOf { it.hours },
                earnings = rows.sumOf { it.earnings }
            )
            _state.value = YearReportUiState(year, rows, total)
        }
    }

    // ---- Подробный Excel за выбранный год (как в «Истории», период — год из шапки) ----
    suspend fun exportDetailedExcel(fio: String, tabNum: String): Int = withContext(Dispatchers.IO) {
        val y = _state.value.year
        val days = db.getDaysBetween("$y-01-01", "$y-12-31")
        if (days.isEmpty()) return@withContext 0

        // Границы периода — по фактическим записям года
        val f = days.minOf { it.date }
        val t = days.maxOf { it.date }

        val settlement = Settlement.build(db, prefs, f, t)
        val userId = PreferencesHelper.getUserId(prefs)
        ExcelExporter.export(getApplication(), prefs, fio, tabNum, userId, settlement, db)
        days.size
    }

    // ---- Сводная таблица CSV: 12 месяцев + итог; null — если за год нет смен ----
    fun buildSummaryCsv(): String? {
        val st = _state.value
        val total = st.total ?: return null
        if (total.days == 0) return null

        val loc = Locale.forLanguageTag("ru")
        val sb = StringBuilder()
        sb.append("\uFEFF")
        sb.append("Годовой отчёт URIZZ-WorkGuide — ${st.year}\r\n\r\n")
        sb.append("Месяц;Дни;Часы;Доход\r\n")
        st.rows.forEach { r ->
            sb.append(r.title).append(';')
            sb.append(if (r.days > 0) r.days.toString() else "0").append(';')
            sb.append(String.format(loc, "%.2f", r.hours)).append(';')
            sb.append(String.format(loc, "%.2f", r.earnings)).append("\r\n")
        }
        sb.append(total.title).append(';')
        sb.append(total.days).append(';')
        sb.append(String.format(loc, "%.2f", total.hours)).append(';')
        sb.append(String.format(loc, "%.2f", total.earnings)).append("\r\n")
        return sb.toString()
    }

}
