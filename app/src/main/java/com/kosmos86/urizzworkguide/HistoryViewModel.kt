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
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// Состояние истории: дни периода + суммы по дням + итог с зачётом
data class HistoryUiState(
    val days: List<DayRecord> = emptyList(),
    val overEarnings: Map<Long, Double> = emptyMap(),      // живой месяц: +переработка / −недобор
    val dayInfo: Map<Long, DayCardInfo> = emptyMap(),      // карточки дней (зачёт закрытых месяцев)
    val finalGross: Double? = null,                        // итог закрытых месяцев после зачёта
    val uncoveredMoney: Double = 0.0,                      // непокрытый недобор (суммарно)
    val missingWorkDays: Int = 0                           // рабочих дней без записей (справочно)
)



class HistoryViewModel(app: Application) : AndroidViewModel(app) {

    private val db = DbHelper.get(app)
    private val prefs = app.getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(HistoryUiState())
    val state: StateFlow<HistoryUiState> = _state

    // ---- Загрузка периода (расчёт — единый Settlement) ----
    fun load(from: String, to: String) {
        viewModelScope.launch {
            val state = withContext(Dispatchers.IO) {
                val res = Settlement.build(db, prefs, from, to)

                // overEarnings — в GROSS: фрагмент сам прогоняет через displayAmount
                val over = res.rows.associate { r ->
                    r.record.id to (if (r.closedMonth) (r.adjustedEarnings ?: r.record.earnings) else (r.deltaEarnings ?: 0.0))
                }
                // dayInfo — в режиме отображения («на руки»), адаптер показывает как есть
                val info = res.rows.associate { r ->
                    r.record.id to DayCardInfo(
                        closedMonth = r.closedMonth,
                        adjustedEarnings = r.adjustedEarnings?.let { PayCalc.displayAmount(prefs, it) },
                        coveredHours = r.coveredHours,
                        uncoveredHours = r.uncoveredHours,
                        strippedHours = r.strippedHours
                    )
                }

                HistoryUiState(
                    days = res.rows.map { it.record },
                    overEarnings = over,
                    dayInfo = info,
                    // Плашка — в том же режиме, что карточки
                    finalGross = res.finalGross?.let { PayCalc.displayAmount(prefs, it) },
                    uncoveredMoney = PayCalc.displayAmount(prefs, res.uncoveredMoney),
                    missingWorkDays = res.missingWorkDays
                )
            }
            _state.value = state
        }
    }


    // ---- Excel: единый расчёт Settlement; возвращает число дней или 0 ----
    suspend fun exportExcel(fio: String, tabNum: String, from: String?, to: String?): Int =
        withContext(Dispatchers.IO) {
            val all = if (from == null || to == null) db.getAllDays() else db.getDaysBetween(from, to)
            if (all.isEmpty()) return@withContext 0

            // Для «весь период» границы берём по фактическим записям
            val f = from ?: all.minOf { it.date }
            val t = to ?: all.maxOf { it.date }

            val settlement = Settlement.build(db, prefs, f, t)
            val userId = PreferencesHelper.getUserId(prefs)
            ExcelExporter.export(getApplication(), prefs, fio, tabNum, userId, settlement, db)
            settlement.rows.size
        }


    // ---- Тело CSV целиком на IO; null — если за период пусто ----
    suspend fun buildCsvBody(fio: String, tabNum: String, from: String?, to: String?): String? =
        withContext(Dispatchers.IO) {
            val days = if (from == null || to == null) db.getAllDays() else db.getDaysBetween(from, to)
            if (days.isEmpty()) return@withContext null

            val loc = Locale.forLanguageTag("ru")
            val sb = StringBuilder()
            sb.append("\uFEFF")
            sb.append("Отчёт URIZZ-WorkGuide\r\n\r\n")
            sb.append("Тип;ФИО;Таб№;Дата;Часы;Переработка ч;Заработок;Примечание;Код;Наименование;Коэффициент;Количество;Комментарий\r\n")
            days.forEach { day ->
                sb.append("ДЕНЬ;$fio;$tabNum;")
                sb.append("${Fmt.dateRu(day.date)};")
                sb.append(String.format(loc, "%.2f;%.2f;%.2f;", day.totalHours, day.overtimeHours, day.earnings))
                sb.append(day.note.replace(";", ","))
                sb.append("\r\n")
                db.getDayWorks(day.id).forEach { line ->
                    sb.append("РАБОТА;$fio;$tabNum;${Fmt.dateRu(day.date)};;;;;")
                    sb.append("${line.work.code};")
                    sb.append("${line.work.name.replace(";", ",")};")
                    sb.append(String.format(loc, "%.2f", line.work.hours))
                    sb.append(";")
                    sb.append(line.qty.toInt())
                    sb.append(";")
                    sb.append(line.comment.replace(";", ",").replace("\n", " "))
                    sb.append("\r\n")
                }
                sb.append("\r\n")
            }
            sb.toString()
        }

    suspend fun buildBackup(): org.json.JSONObject = withContext(Dispatchers.IO) {
        BackupCodec.build(db, prefs)
    }

    suspend fun restoreBackup(root: org.json.JSONObject, replaceAll: Boolean): BackupCodec.Report =
        withContext(Dispatchers.IO) {
            BackupCodec.restore(db, prefs, root, replaceAll)
        }

}
