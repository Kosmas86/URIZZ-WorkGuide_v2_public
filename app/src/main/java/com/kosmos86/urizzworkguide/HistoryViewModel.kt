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

// Состояние истории: дни периода + ₽ за переработку по каждому дню
data class HistoryUiState(
    val days: List<DayRecord> = emptyList(),
    val overEarnings: Map<Long, Double> = emptyMap()
)

class HistoryViewModel(app: Application) : AndroidViewModel(app) {

    private val db = DbHelper.get(app)
    private val prefs = app.getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(HistoryUiState())
    val state: StateFlow<HistoryUiState> = _state

    // ---- Загрузка периода ----
    fun load(from: String, to: String) {
        viewModelScope.launch {
            val days = withContext(Dispatchers.IO) { db.getDaysBetween(from, to) }

            // Сумма за переработку каждого дня: параметры берём за месяц конкретного дня
            val over = withContext(Dispatchers.IO) {
                val norm = PreferencesHelper.getShiftHoursString(prefs).toDoubleOrNull() ?: 8.0
                val paramsCache = mutableMapOf<Pair<Int, Int>, PayCalc.Params>()
                days.associate { day ->
                    val d = Fmt.parse(day.date) ?: LocalDate.now()
                    val p = paramsCache.getOrPut(d.year to d.monthValue) {
                        PayCalc.paramsFor(db, prefs, d.year, d.monthValue)
                    }
                    val amount = when {
                        day.overtimeHours > 0.0 -> day.overtimeHours * PayCalc.overHour(p)
                        day.totalHours < norm -> -((norm - day.totalHours) * PayCalc.normHour(p))
                        else -> 0.0
                    }
                    day.id to Fmt.round2(amount)
                }
            }
            _state.value = HistoryUiState(days, over)
        }
    }

    // ---- Excel: возвращает число дней или 0, если за период пусто ----
    suspend fun exportExcel(fio: String, tabNum: String, from: String?, to: String?): Int =
        withContext(Dispatchers.IO) {
            val days = if (from == null || to == null) db.getAllDays() else db.getDaysBetween(from, to)
            if (days.isEmpty()) return@withContext 0
            val userId = PreferencesHelper.getUserId(prefs)
            ExcelExporter.export(getApplication(), fio, tabNum, userId, days, db)
            days.size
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

    // ---- Сборка JSON бэкапа целиком на IO ----
    suspend fun buildBackup(): org.json.JSONObject = withContext(Dispatchers.IO) {
        val root = org.json.JSONObject()
        root.put("app", "URIZZ WorkGuide")
        root.put("version", 6)
        root.put("created", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")))

        val settings = org.json.JSONObject()
        settings.put("salary", PreferencesHelper.getSalaryString(prefs))
        settings.put("shifts_per_month", PreferencesHelper.getShiftsPerMonth(prefs).toString())
        settings.put("ndfl", PreferencesHelper.getNdflString(prefs))
        settings.put("shift_hours", PreferencesHelper.getShiftHoursString(prefs))
        settings.put("entry_group_filter", PreferencesHelper.getEntryGroupFilter(prefs))
        settings.put("show_net", PreferencesHelper.isShowNet(prefs))
        root.put("settings", settings)

        val worksArray = org.json.JSONArray()
        db.getAllWorks().forEach { work ->
            val w = org.json.JSONObject()
            w.put("code", work.code)
            w.put("name", work.name)
            w.put("hours", work.hours)
            w.put("is_favorite", if (work.isFavorite) 1 else 0)
            w.put("sort_order", work.sortOrder)
            w.put("instruction", db.getInstruction(work.id) ?: "")
            worksArray.put(w)
        }
        root.put("works", worksArray)

        val daysArray = org.json.JSONArray()
        db.getAllDays().forEach { day ->
            val d = org.json.JSONObject()
            d.put("date", day.date)
            d.put("note", day.note)
            d.put("total_hours", day.totalHours)
            d.put("earnings", day.earnings)
            d.put("overtime_hours", day.overtimeHours)
            val lines = org.json.JSONArray()
            db.getDayWorks(day.id).forEach { line ->
                val l = org.json.JSONObject()
                l.put("code", line.work.code)
                l.put("qty", line.qty.toInt())
                l.put("comment", line.comment)
                lines.put(l)
            }
            d.put("works", lines)
            daysArray.put(d)
        }
        root.put("days", daysArray)

        val calendarArray = org.json.JSONArray()
        db.getAllCalendarDaysWithKind().forEach { (date, info) ->
            val c = org.json.JSONObject()
            c.put("date", date)
            c.put("is_work", info.first)
            c.put("kind", info.second)
            calendarArray.put(c)
        }
        root.put("calendar", calendarArray)
        root
    }

    // ---- Восстановление: транзакция целиком на IO ----
    suspend fun restoreBackup(root: org.json.JSONObject) = withContext(Dispatchers.IO) {
        val writableDb = db.writableDatabase
        writableDb.beginTransaction()
        try {
            root.optJSONObject("settings")?.let { s ->
                PreferencesHelper.setSalary(prefs, s.optString("salary", "28060"))
                PreferencesHelper.setShiftsPerMonth(prefs, s.optString("shifts_per_month", "21"))
                PreferencesHelper.setNdfl(prefs, s.optString("ndfl", "13"))
                PreferencesHelper.setShiftHours(prefs, s.optString("shift_hours", "8"))
                PreferencesHelper.setEntryGroupFilter(prefs, s.optInt("entry_group_filter", 0))
                PreferencesHelper.setShowNet(prefs, s.optBoolean("show_net", false))

            }

            root.optJSONArray("works")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val w = arr.getJSONObject(i)
                    db.upsertWorkByCode(
                        code = w.getString("code"),
                        name = w.optString("name", "Без названия"),
                        hours = w.optDouble("hours", 0.0),
                        isFavorite = w.optInt("is_favorite", 0) == 1 || w.optBoolean("is_favorite", false),
                        sortOrder = w.optInt("sort_order", 0),
                        instruction = w.optString("instruction", "")
                    )
                }
            }

            root.optJSONArray("days")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val d = arr.getJSONObject(i)
                    val quantities = mutableMapOf<Long, Double>()
                    val comments = mutableMapOf<Long, String>()
                    d.optJSONArray("works")?.let { lines ->
                        for (j in 0 until lines.length()) {
                            val l = lines.getJSONObject(j)
                            val workId = db.workIdByCode(l.getString("code")) ?: continue
                            quantities[workId] = l.optDouble("qty", 0.0).toInt().toDouble()
                            val c = l.optString("comment", "")
                            if (c.isNotBlank()) comments[workId] = c
                        }
                    }
                    db.saveDay(
                        date = d.getString("date"),
                        status = "",
                        note = d.optString("note", ""),
                        quantities = quantities,
                        comments = comments,
                        totalHours = d.optDouble("total_hours", 0.0),
                        earnings = d.optDouble("earnings", 0.0),
                        overtimeHours = d.optDouble("overtime_hours", 0.0)
                    )
                }
            }

            root.optJSONArray("calendar")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val c = arr.getJSONObject(i)
                    val date = c.getString("date")
                    db.setWorkDay(date, c.optBoolean("is_work", false))
                    db.setDayKind(date, c.optInt("kind", 0))
                }
            }

            writableDb.setTransactionSuccessful()
        } finally {
            writableDb.endTransaction()
        }
    }
}
