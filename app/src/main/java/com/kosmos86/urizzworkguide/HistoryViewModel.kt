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

    // ---- Загрузка периода ----
    fun load(from: String, to: String) {
        viewModelScope.launch {
            val state = withContext(Dispatchers.IO) {
                val days = db.getDaysBetween(from, to)
                val today = LocalDate.now()
                val paramsCache = mutableMapOf<Pair<Int, Int>, PayCalc.Params>()
                fun paramsFor(date: LocalDate): PayCalc.Params =
                    paramsCache.getOrPut(date.year to date.monthValue) {
                        PayCalc.paramsForDate(db, prefs, date)
                    }

                val over = mutableMapOf<Long, Double>()
                val info = mutableMapOf<Long, DayCardInfo>()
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
                            over[d.id] = s.adjustments[d.id] ?: d.earnings
                            val card = DayCardInfo(
                                closedMonth = true,
                                adjustedEarnings = s.adjustments[d.id],
                                coveredHours = s.coveredByDay[d.id]?.takeIf { it > 0 },
                                uncoveredHours = s.uncoveredByDay[d.id]?.takeIf { it > 0 },
                                strippedHours = s.strippedByDay[d.id]?.takeIf { it > 0 }
                            )
                            info[d.id] = card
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
                            over[d.id] = Fmt.round2(amount)
                            if (d.totalHours in 0.0..p.shiftHours) {
                                info[d.id] = DayCardInfo(uncoveredHours = p.shiftHours - d.totalHours)
                            }
                        }
                    }
                }

                // Рабочие дни периода без записей (справочно, без денег):
                // календарь со статусом «рабочий», дата уже наступила или сегодня,
                // но записи в days за эту дату нет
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

                HistoryUiState(
                    days, over, info,
                    if (hasClosed) Fmt.round2(finalGross) else null,
                    uncoveredMoney,
                    missing
                )
            }
            _state.value = state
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
