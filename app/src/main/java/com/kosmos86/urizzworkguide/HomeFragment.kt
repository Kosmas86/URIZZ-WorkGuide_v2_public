package com.kosmos86.urizzworkguide

// ИМПОРТЫ (сокращены для краткости).
import android.app.DatePickerDialog
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import android.content.Intent
import android.widget.ProgressBar

// CLASS HomeFragment
// Зачем: главный экран, показывающий статистику (доход, переработки, топ работ).
class HomeFragment : Fragment() {

    private lateinit var db: DbHelper

    // Ссылки на элементы интерфейса.
    private lateinit var textIncome: TextView      // Главная сумма дохода.
    private lateinit var textRange: TextView       // Период ("01.12.2026 - 07.12.2026").
    private lateinit var textResult: TextView      // Итоговый результат (+/-).
    private lateinit var textOvertime: TextView    // Переработка в часах.
    private lateinit var textDaysCount: TextView   // Количество дней.
    private lateinit var layoutCustom: LinearLayout // Контейнер для выбора произвольного периода.
    private lateinit var textFrom: TextView        // Дата "С".
    private lateinit var textTo: TextView          // Дата "По".
    private lateinit var textToday: TextView       // Статус на сегодня.
    private lateinit var textTodaySub: TextView    // Расшифровка статуса.
    private lateinit var textCompare: TextView     // Сравнение с прошлым месяцем.
    private lateinit var textProgress: TextView    // Текст прогресса смен.
    private lateinit var progressShifts: ProgressBar // Полоска прогресса.
    private lateinit var textTopWorks: TextView    // Топ работ.
    private lateinit var containerRecent: LinearLayout // Лента последних дней.

    // Форматтеры дат.
    private val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US) // Для базы.
    private val ru = SimpleDateFormat("dd.MM.yyyy", Locale.forLanguageTag("ru")) // Для UI.

    // Режим периода: 0 - текущий месяц, 1 - прошлый, 2 - произвольный.
    private var mode = 0

    // Переменные для произвольного периода.
    private var customFrom = iso.format(Calendar.getInstance().time)
    private var customTo = customFrom

    // Вспомогательные функции для получения цветов из ресурсов.
    private fun cPrimary() = ContextCompat.getColor(requireContext(), R.color.text_primary)
    private fun cSecondary() = ContextCompat.getColor(requireContext(), R.color.text_secondary)
    private fun cAccent() = ContextCompat.getColor(requireContext(), R.color.accent)
    private fun cDanger() = ContextCompat.getColor(requireContext(), R.color.danger)

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_home, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = DbHelper(requireContext())

        // Инициализация элементов.
        textIncome = view.findViewById(R.id.text_income)
        textRange = view.findViewById(R.id.text_range)
        textResult = view.findViewById(R.id.text_result)
        textOvertime = view.findViewById(R.id.text_overtime)
        textDaysCount = view.findViewById(R.id.text_days_count)
        layoutCustom = view.findViewById(R.id.layout_custom)
        textFrom = view.findViewById(R.id.text_from)
        textTo = view.findViewById(R.id.text_to)
        textToday = view.findViewById(R.id.text_today)
        textTodaySub = view.findViewById(R.id.text_today_sub)
        textCompare = view.findViewById(R.id.text_compare)
        textProgress = view.findViewById(R.id.text_progress)
        progressShifts = view.findViewById(R.id.progress_shifts)
        textTopWorks = view.findViewById(R.id.text_top_works)
        containerRecent = view.findViewById(R.id.container_recent)

        // Настройка спиннера периода.
        val spinner = view.findViewById<Spinner>(R.id.spinner_period)
        val periodAdapter = ArrayAdapter(
            requireContext(), R.layout.item_spinner,
            listOf("Текущий месяц", "Прошлый месяц", "Период с .. по ..")
        )
        periodAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        spinner.adapter = periodAdapter

        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                mode = pos
                // Если выбран произвольный период — показываем выбор дат.
                if (mode == 2) {
                    val cal = Calendar.getInstance()
                    customTo = iso.format(cal.time)
                    cal.set(Calendar.DAY_OF_MONTH, 1)
                    customFrom = iso.format(cal.time)
                    updateCustomLabels()
                }
                layoutCustom.visibility = if (mode == 2) View.VISIBLE else View.GONE
                render()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        textFrom.setOnClickListener { pickDate(true) }
        textTo.setOnClickListener { pickDate(false) }
        view.findViewById<Button>(R.id.button_show_period).setOnClickListener { render() }
    }

    override fun onResume() {
        super.onResume()
        render() // Обновляем экран каждый раз, когда возвращаемся на него.
    }

    // FUN pickDate
    // Зачем: показать выбор даты для "С" или "По".
    private fun pickDate(isFrom: Boolean) {
        val current = iso.parse(if (isFrom) customFrom else customTo)
        val cal = Calendar.getInstance()
        if (current != null) cal.time = current
        DatePickerDialog(requireContext(), { _, y, m, d ->
            cal.set(y, m, d)
            if (isFrom) customFrom = iso.format(cal.time) else customTo = iso.format(cal.time)
            updateCustomLabels()
            render()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
    }

    // FUN updateCustomLabels
    // Зачем: обновить текст на кнопках "С" и "По".
    private fun updateCustomLabels() {
        textFrom.text = ru.format(iso.parse(customFrom)!!)
        textTo.text = ru.format(iso.parse(customTo)!!)
    }

    // FUN rangeFor
    // Зачем: вернуть начальную и конечную дату для выбранного режима.
    private fun rangeFor(mode: Int): Pair<String, String> {
        val cal = Calendar.getInstance()
        return when (mode) {
            1 -> { // Прошлый месяц.
                cal.add(Calendar.MONTH, -1)
                val lastDay = cal.clone() as Calendar
                lastDay.set(Calendar.DAY_OF_MONTH, lastDay.getActualMaximum(Calendar.DAY_OF_MONTH))
                Pair(iso.format(cal.time).substring(0, 8) + "01", iso.format(lastDay.time))
            }
            2 -> Pair(customFrom, customTo) // Произвольный.
            else -> { // Текущий месяц.
                val from = iso.format(cal.time).substring(0, 8) + "01"
                val to = iso.format(cal.time)
                Pair(from, to)
            }
        }
    }

    private fun settingsPrefs() = requireActivity().getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)

    private fun pay(): PayCalc.Params = PayCalc.fromPrefs(settingsPrefs())

    // FUN render
    // Зачем: главная функция отрисовки статистики.
    private fun render() {
        val loc = Locale.forLanguageTag("ru")
        val (from, to) = rangeFor(mode)

        val p = pay()
        val days = db.getDaysBetween(from, to) // Загружаем дни из базы.
        textRange.text = "${ru.format(iso.parse(from)!!)} — ${ru.format(iso.parse(to)!!)}"

        // Если дней нет — показываем нули.
        if (days.isEmpty()) {
            textIncome.text = "0 ₽"
            textResult.text = "+0 ₽"
            textResult.setTextColor(cSecondary())
            textOvertime.text = "0 ч"
            textDaysCount.text = "0"
            renderExtras(emptyList(), p)
            return
        }

        // Считаем статистику.
        val income = days.sumOf { it.earnings }
        val overtime = days.sumOf { (it.totalHours - p.shiftHours).coerceAtLeast(0.0) }
        val deficit = days.sumOf { (p.shiftHours - it.totalHours).coerceAtLeast(0.0) }
        val loss = deficit * PayCalc.normHour(p)
        val result = income - days.size * p.shiftHours * PayCalc.normHour(p)

        // Обновляем UI.
        textIncome.text = String.format(loc, "%,.0f ₽", income)
        textResult.text = String.format(loc, "%s%,.0f ₽", if (result >= 0) "+" else "−", kotlin.math.abs(result))
        textResult.setTextColor(
            when {
                result > 0 -> cAccent()
                result < 0 -> cDanger()
                else -> cSecondary()
            }
        )
        textOvertime.text = String.format(loc, "%.2f ч", overtime)
        textDaysCount.text = days.size.toString()
        renderExtras(days, p) // Отрисовываем остальные блоки.
    }

    // FUN renderExtras
    // Зачем: отрисовать дополнительные блоки (Сегодня, Прогресс, Топ работ, Лента).
    private fun renderExtras(days: List<DayRecord>, p: PayCalc.Params) {
        val loc = Locale.forLanguageTag("ru")
        val today = iso.format(Calendar.getInstance().time)

        // Блок "Сегодня".
        val todayDay = db.getDay(today)
        textToday.text = when {
            todayDay != null -> "Сегодня день внесён"
            db.getDayKind(today) == 1 -> "Сегодня больничный — ЗП не минусуется"
            db.isWorkDay(today) -> "Сегодня рабочий день"
            else -> "Сегодня смены нет"
        }

        textTodaySub.text = when {
            todayDay != null -> String.format(loc, "Часы: %.2f · Начислено: %,.0f ₽", todayDay.totalHours, todayDay.earnings)
            db.isWorkDay(today) -> "Смена: ${formatHours(p.shiftHours)} ч — день ещё не внесён"
            else -> "Можно отдохнуть — или внести день заранее"
        }

        // Прогресс смен (только для текущего месяца).
        if (mode == 0) {
            val cal = Calendar.getInstance()
            val planned = db.workDaysInMonth(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
            if (planned > 0) {
                progressShifts.max = planned
                progressShifts.progress = days.size
                textProgress.text = String.format(loc, "Смен отработано: %d из %d", days.size, planned)
                progressShifts.visibility = View.VISIBLE
                textProgress.visibility = View.VISIBLE
            } else {
                progressShifts.visibility = View.GONE
                textProgress.visibility = View.GONE
            }
        } else {
            progressShifts.visibility = View.GONE
            textProgress.visibility = View.GONE
        }

        // Сравнение с прошлым месяцем.
        if (mode == 0) {
            val prev = Calendar.getInstance().apply { add(Calendar.MONTH, -1) }
            val prefix = String.format(Locale.US, "%04d-%02d", prev.get(Calendar.YEAR), prev.get(Calendar.MONTH) + 1)
            val prevDays = db.getAllDays().filter { it.date.startsWith(prefix) }
            if (prevDays.isNotEmpty()) {
                val cur = days.sumOf { it.earnings }
                val old = prevDays.sumOf { it.earnings }
                val diff = cur - old
                val pct = if (old > 0) diff / old * 100 else 0.0
                textCompare.text = String.format(loc, "%s%,.0f ₽ · %s%.0f%% к прошлому месяцу", if (diff >= 0) "+" else "−", kotlin.math.abs(diff), if (pct >= 0) "+" else "−", kotlin.math.abs(pct))
                textCompare.setTextColor(if (diff >= 0) cAccent() else cDanger())
                textCompare.visibility = View.VISIBLE
            } else {
                textCompare.visibility = View.GONE
            }
        } else {
            textCompare.visibility = View.GONE
        }

        // Топ работ (считаем суммы по всем дням).
        val totals = mutableMapOf<Long, Double>()
        days.forEach { d ->
            db.getDayWorks(d.id).forEach { line ->
                totals[line.work.id] = (totals[line.work.id] ?: 0.0) + line.qty
            }
        }
        val top = totals.entries.sortedByDescending { it.value }.take(5)
        textTopWorks.text = if (top.isEmpty()) "В периоде ещё нет работ"
        else top.joinToString("\n") { (id, qty) ->
            val w = db.getWorkById(id)
            String.format(loc, "%s  %s   ×%s", w?.code ?: "?", w?.name ?: "", formatQty(qty))
        }

        // Лента последних 3 дней.
        containerRecent.removeAllViews()
        val recentDays = db.getAllDays().take(3)
        recentDays.forEach { day ->
            val row = TextView(requireContext()).apply {
                text = String.format(loc, "%s   %.2f ч   %,.0f ₽", day.date, day.totalHours, day.earnings)
                textSize = 15f
                setTextColor(cPrimary())
                setPadding(0, 14, 0, 14)
                setOnClickListener {
                    val i = Intent(requireContext(), DayDetailActivity::class.java)
                    i.putExtra(DayDetailActivity.EXTRA_DATE, day.date)
                    startActivity(i)
                }
            }
            containerRecent.addView(row)
        }
        if (recentDays.isEmpty()) {
            containerRecent.addView(TextView(requireContext()).apply {
                text = "Дней пока нет"
                textSize = 14f
                setTextColor(cSecondary())
                setPadding(0, 14, 0, 14)
            })
        }
    }

    // Вспомогательные функции форматирования.
    private fun formatHours(value: Double): String {
        val loc = Locale.forLanguageTag("ru")
        return if (value % 1.0 == 0.0) value.toInt().toString()
        else String.format(loc, "%.2f", value)
    }

    private fun formatQty(value: Double): String {
        val loc = Locale.forLanguageTag("ru")
        return if (value % 1.0 == 0.0) value.toInt().toString()
        else String.format(loc, "%.1f", value)
    }
}