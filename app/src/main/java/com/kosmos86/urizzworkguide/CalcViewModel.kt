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
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

// Состояние экрана настроек/калькулятора — фрагмент только отрисовывает его
data class CalcUiState(
    val monthTitle: String = "",
    val cells: List<CalendarCell> = emptyList(),
    val textShifts: String = "",
    val textRates: String = "",
    val textMonthTotal: String = "",
    val rateInfo: String = "",
    val operands: List<Operand> = emptyList(),
    val showNet: Boolean = false
)

class CalcViewModel(app: Application) : AndroidViewModel(app) {

    private val db = DbHelper.get(app)
    private val prefs = app.getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(CalcUiState())
    val state: StateFlow<CalcUiState> = _state

    private val holidays = setOf(
        "01-01", "01-02", "01-03", "01-04", "01-05", "01-06", "01-07", "01-08",
        "02-23", "03-08", "05-01", "05-09", "06-12", "11-04"
    )
    private val monthNames = listOf(
        "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
        "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь"
    )

    private var year = LocalDate.now().year
    private var month = LocalDate.now().monthValue
    private var monthCalendar: Map<String, Pair<Boolean, Int>> = emptyMap()

    init {
        viewModelScope.launch {
            val hasDays = withContext(Dispatchers.IO) { db.hasCalendarDaysInMonth(year, month) }
            if (year == LocalDate.now().year && month == LocalDate.now().monthValue && !hasDays) {
                fillMonth()
            } else {
                rebuild()
            }
        }
    }

    // ---- Навигация по месяцам ----
    fun shiftMonth(delta: Int) {
        val d = LocalDate.of(year, month, 1).plusMonths(delta.toLong())
        year = d.year; month = d.monthValue
        rebuild()
    }

    // ---- Заполнение календаря ----
    fun fillMonth() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val first = LocalDate.of(year, month, 1)
                for (d in 1..first.lengthOfMonth()) {
                    val date = first.withDayOfMonth(d)
                    val weekend = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
                    val holiday = holidays.contains(String.format(Locale.US, "%02d-%02d", month, d))
                    db.setWorkDay(date.toString(), !(weekend || holiday))
                }
                db.recalculateAllDays(prefs)
            }
            rebuild()
        }
    }

    // Сброс месяца: все дни становятся нерабочими
    fun clearMonth() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val first = LocalDate.of(year, month, 1)
                for (d in 1..first.lengthOfMonth()) {
                    val key = first.withDayOfMonth(d).toString()
                    db.setWorkDay(key, false)
                    db.setDayKind(key, 0)
                }
                db.recalculateAllDays(prefs)
            }
            rebuild()
        }
    }


    fun autoFillYear() {
        val currentYear = LocalDate.now().year
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                db.autoFillYear(currentYear, holidays)
                db.recalculateAllDays(prefs)
            }
            rebuild()
        }
    }

    // ---- Отметка дня: больничный/отпуск/рабочий ----
    fun dayHasEntries(key: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val has = withContext(Dispatchers.IO) { db.getDay(key) != null }
            onResult(has)
        }
    }

    fun applyDayMark(key: String, state: Int) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                when (state) {
                    0 -> { db.setWorkDay(key, true);  db.setDayKind(key, 0) }   // нерабочий → рабочий
                    1 -> { db.setWorkDay(key, true);  db.setDayKind(key, 1); db.deleteDay(key) } // → больничный/отпуск
                    else -> { db.setWorkDay(key, false); db.setDayKind(key, 0) } // → нерабочий
                }
                db.recalculateAllDays(prefs)
            }
            rebuild()
        }
    }

    // ---- Настройки: оклад, часы, НДФЛ, ФИО, табельный ----
    // Настройки действуют с сегодняшнего дня: пишем снимок в settings_history,
    // прошлое не пересчитывается (recalculateAllDays считает каждый день по его дате).
    fun saveSettings(salary: String, hours: String, ndfl: String, fio: String, tabNum: String, onDone: () -> Unit) {
        PreferencesHelper.setSalary(prefs, salary)
        PreferencesHelper.setShiftHours(prefs, hours)
        PreferencesHelper.setNdfl(prefs, ndfl)
        PreferencesHelper.setUserFio(prefs, fio)
        PreferencesHelper.setUserTableNum(prefs, tabNum)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                db.saveSettingsSnapshot(LocalDate.now().toString(), prefs)
                db.recalculateAllDays(prefs)
            }
            rebuild()
            onDone()
        }
    }


    // ---- Формула заработка ----
    fun saveOperand(op: Operand, index: Int) {
        val current = PreferencesHelper.readOperands(prefs).toMutableList()
        if (index >= 0) current[index] = op else current.add(op)
        PreferencesHelper.writeOperands(prefs, current)
        rebuild()
    }

    fun removeOperandAt(index: Int) {
        val current = PreferencesHelper.readOperands(prefs).toMutableList()
        current.removeAt(index)
        PreferencesHelper.writeOperands(prefs, current)
        rebuild()
    }

    fun resetFormula() {
        PreferencesHelper.writeOperands(prefs, PayCalc.defaultOperands())
        rebuild()
    }

    // ---- Построение состояния ----
    fun rebuild() {
        viewModelScope.launch {
            val cells = withContext(Dispatchers.IO) {
                monthCalendar = db.getMonthCalendar(year, month)
                val first = LocalDate.of(year, month, 1)
                val list = mutableListOf<CalendarCell>()
                repeat(first.dayOfWeek.value - 1) { list.add(CalendarCell.Empty) }
                for (d in 1..first.lengthOfMonth()) {
                    val date = first.withDayOfMonth(d)
                    list.add(CalendarCell.Day(date, dayState(date.toString())))
                }
                list
            }
            val params = withContext(Dispatchers.IO) { PayCalc.paramsFor(db, prefs, year, month) }
            val shifts = withContext(Dispatchers.IO) { db.workDaysInMonth(year, month) }

            val loc = Locale.forLanguageTag("ru")
            val textShifts = if (shifts > 0)
                String.format(
                    loc, "Смен в месяце: %d\nсмена: %,.2f ₽",
                    shifts, PayCalc.displayAmount(prefs, PayCalc.dayOklad(params))
                )
            else
                String.format(loc, "Месяц не заполнен — используется %.0f смен по умолчанию", params.shiftsPerMonth)

            val textRates = String.format(
                loc, "Час нормы: %,.2f ₽/ч\nчас переработки: %,.2f ₽/ч",
                PayCalc.normHour(params), PayCalc.overHour(params)
            )
            val gross = PayCalc.monthGross(params)
            val textTotal = String.format(
                loc, "Месяц без переработок: %,.2f ₽\nна руки: %,.2f ₽",
                gross, PayCalc.net(params, gross)
            )
            val showNet = PreferencesHelper.isShowNet(prefs)


            _state.value = CalcUiState(
                monthTitle = "${monthNames[month - 1]} $year",
                cells = cells,
                textShifts = textShifts,
                textRates = textRates,
                textMonthTotal = textTotal,
                rateInfo = buildRateInfo(),
                operands = PreferencesHelper.readOperands(prefs),
                showNet = showNet
            )

        }
    }

    private fun dayState(key: String): Int = when {
        (monthCalendar[key]?.second ?: 0) != 0 -> 2   // больничный/отпуск
        monthCalendar[key]?.first == true -> 1        // рабочий
        else -> 0                                     // нерабочий/праздничный
    }

    private fun params(): PayCalc.Params = PayCalc.Params(
        salary = PreferencesHelper.getSalaryString(prefs).replace(',', '.').trim().toDoubleOrNull() ?: 28060.0,
        shiftsPerMonth = PreferencesHelper.getShiftsPerMonth(prefs),
        ndfl = (PreferencesHelper.getNdflString(prefs).replace(',', '.').trim().toDoubleOrNull() ?: 13.0) / 100.0,
        shiftHours = PreferencesHelper.getShiftHoursString(prefs).replace(',', '.').trim().toDoubleOrNull() ?: 8.0,
        operands = PreferencesHelper.readOperands(prefs)
    )

    private fun buildRateInfo(): String {
        val loc = Locale.forLanguageTag("ru")
        val p = params()
        val monthGross = PayCalc.monthGross(p)
        val info = StringBuilder()
        info.append("РАСЧЁТ\n")
        p.operands.filter { it.enabled }.forEach { op ->
            info.append(String.format(loc, "%s: %.0f%% от %s\n", op.name, op.percent, PayCalc.baseName(op.base)))
        }
        info.append(String.format(loc, "Оклад за смену: %,.2f ₽\n", PayCalc.dayOklad(p)))
        info.append(String.format(loc, "Час оклада: %,.2f ₽/ч\n", PayCalc.okladHour(p)))
        info.append(String.format(loc, "Час нормы: %,.2f ₽/ч\n", PayCalc.normHour(p)))
        info.append(String.format(loc, "Час переработки: %,.2f ₽/ч\n", PayCalc.overHour(p)))
        info.append(String.format(loc, "Месяц без отклонений: %,.2f ₽ начислено\n", monthGross))
        info.append(String.format(loc, "На руки (−%.0f%%): %,.2f ₽\n", p.ndfl * 100, PayCalc.net(p, monthGross)))
        return info.toString()
    }
}
