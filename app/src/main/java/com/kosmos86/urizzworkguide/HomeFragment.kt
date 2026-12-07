package com.kosmos86.urizzworkguide

import android.app.DatePickerDialog
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import android.content.Intent
import android.widget.ProgressBar


class HomeFragment : Fragment() {

    private lateinit var db: DbHelper

    private lateinit var textIncome: TextView
    private lateinit var textRange: TextView
    private lateinit var textLoss: TextView
    private lateinit var textResult: TextView
    private lateinit var textOvertime: TextView
    private lateinit var textDaysCount: TextView
    private lateinit var layoutCustom: LinearLayout
    private lateinit var textFrom: TextView
    private lateinit var textTo: TextView
    private lateinit var textToday: TextView
    private lateinit var textTodaySub: TextView
    private lateinit var textCompare: TextView
    private lateinit var textProgress: TextView
    private lateinit var progressShifts: ProgressBar
    private lateinit var textBankOt: TextView
    private lateinit var textAvg: TextView
    private lateinit var textTopWorks: TextView
    private lateinit var containerRecent: LinearLayout
    private lateinit var textRatesLine: TextView


    private val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val ru = SimpleDateFormat("dd.MM.yyyy", Locale.forLanguageTag("ru"))

    private var mode = 0 // 0 — текущий месяц, 1 — прошлый, 2 — произвольный
    private var customFrom = iso.format(Calendar.getInstance().time)
    private var customTo = customFrom

    // Цвета из токенов colors.xml
    private fun cPrimary() = ContextCompat.getColor(requireContext(), R.color.text_primary)
    private fun cSecondary() = ContextCompat.getColor(requireContext(), R.color.text_secondary)
    private fun cAccent() = ContextCompat.getColor(requireContext(), R.color.accent)
    private fun cDanger() = ContextCompat.getColor(requireContext(), R.color.danger)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_home, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = DbHelper(requireContext())

        textIncome = view.findViewById(R.id.text_income)
        textRange = view.findViewById(R.id.text_range)
        textLoss = view.findViewById(R.id.text_loss)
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
        textBankOt = view.findViewById(R.id.text_bank_ot)
        textAvg = view.findViewById(R.id.text_avg)
        textTopWorks = view.findViewById(R.id.text_top_works)
        containerRecent = view.findViewById(R.id.container_recent)
        textRatesLine = view.findViewById(R.id.text_rates_line)


        val spinner = view.findViewById<Spinner>(R.id.spinner_period)
        val periodAdapter = ArrayAdapter(
            requireContext(),
            R.layout.item_spinner,
            listOf("Текущий месяц", "Прошлый месяц", "Произвольный период")
        )
        periodAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        spinner.adapter = periodAdapter

        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                mode = pos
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
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        textFrom.setOnClickListener { pickDate(true) }
        textTo.setOnClickListener { pickDate(false) }
        view.findViewById<Button>(R.id.button_show_period).setOnClickListener { render() }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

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

    private fun updateCustomLabels() {
        textFrom.text = ru.format(iso.parse(customFrom)!!)
        textTo.text = ru.format(iso.parse(customTo)!!)
    }

    private fun rangeFor(mode: Int): Pair<String, String> {
        val cal = Calendar.getInstance()
        return when (mode) {
            1 -> {
                cal.add(Calendar.MONTH, -1)
                val lastDay = cal.clone() as Calendar
                lastDay.set(Calendar.DAY_OF_MONTH, lastDay.getActualMaximum(Calendar.DAY_OF_MONTH))
                Pair(
                    iso.format(cal.time).substring(0, 8) + "01",
                    iso.format(lastDay.time)
                )
            }
            2 -> Pair(customFrom, customTo)
            else -> {
                val from = iso.format(cal.time).substring(0, 8) + "01"
                val to = iso.format(cal.time)
                Pair(from, to)
            }
        }
    }

    private fun settingsPrefs() =
        requireActivity().getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)


    private fun pay(): PayCalc.Params =
        PayCalc.fromPrefs(settingsPrefs())


    private fun render() {
        val loc = Locale.forLanguageTag("ru")
        val (from, to) = rangeFor(mode)

        // ИСПОЛЬЗУЕМ НОВЫЙ БЫСТРЫЙ МЕТОД ИЗ БАЗЫ (вместо getAllDays().filter)
        val days = db.getDaysBetween(from, to)
        textRange.text = "${ru.format(iso.parse(from)!!)} — ${ru.format(iso.parse(to)!!)}"

        val p = pay() // Получаем параметры ДО проверки на пустоту

        if (days.isEmpty()) {
            textIncome.text = "0 ₽"
            textLoss.text = "0 ₽"
            textLoss.setTextColor(cSecondary())
            textResult.text = "+0 ₽"
            textResult.setTextColor(cSecondary())
            textOvertime.text = "0 ч"
            textDaysCount.text = "0"

            // ВАЖНО: вызываем renderExtras с пустым списком, чтобы блоки "Сегодня" и "Топ" отрисовались корректно!
            renderExtras(emptyList(), p)
            return
        }

        val income = days.sumOf { it.earnings }
        val overtime = days.sumOf { (it.totalHours - p.shiftHours).coerceAtLeast(0.0) }
        val deficit = days.sumOf { (p.shiftHours - it.totalHours).coerceAtLeast(0.0) }
        val loss = deficit * PayCalc.normHour(p)
        val result = income - days.size * p.shiftHours * PayCalc.normHour(p)

        textIncome.text = String.format(loc, "%,.0f ₽", income)
        textLoss.text = String.format(loc, "%,.0f ₽", loss)
        textLoss.setTextColor(if (loss > 0) cDanger() else cSecondary())
        textResult.text = String.format(
            loc, "%s%,.0f ₽",
            if (result >= 0) "+" else "−", kotlin.math.abs(result)
        )
        textResult.setTextColor(
            when {
                result > 0 -> cAccent()
                result < 0 -> cDanger()
                else -> cSecondary()
            }
        )
        textOvertime.text = String.format(loc, "%.2f ч", overtime)
        textDaysCount.text = days.size.toString()

        renderExtras(days, p)
    }
    // Живые блоки главной: сегодня, прогресс смен, сравнение, топ работ, лента
    private fun renderExtras(days: List<DayRecord>, p: PayCalc.Params) {
        val loc = Locale.forLanguageTag("ru")
        val today = iso.format(Calendar.getInstance().time)

        // Блок «Сегодня»
        val todayDay = db.getDay(today)
        textToday.text = when {
            todayDay != null -> "Сегодня день внесён"
            db.getDayKind(today) == 1 -> "Сегодня больничный — ЗП не минусуется"
            db.isWorkDay(today) -> "Сегодня рабочий день"
            else -> "Сегодня смены нет"
        }

        textTodaySub.text = when {
            todayDay != null -> String.format(
                loc, "Часы: %.2f · Начислено: %,.0f ₽",
                todayDay.totalHours, todayDay.earnings
            )
            db.isWorkDay(today) -> "Смена: ${formatHours(p.shiftHours)} ч — день ещё не внесён"
            else -> "Можно отдохнуть — или внести день заранее"
        }

        // Прогресс смен (только для текущего месяца)
        if (mode == 0) {
            val cal = Calendar.getInstance()
            val planned = db.workDaysInMonth(
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1
            )
            if (planned > 0) {
                progressShifts.max = planned
                progressShifts.progress = days.size
                textProgress.text = String.format(
                    loc, "Смен отработано: %d из %d", days.size, planned
                )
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

        // Сравнение с прошлым месяцем (только для текущего месяца)
        if (mode == 0) {
            val prev = Calendar.getInstance().apply { add(Calendar.MONTH, -1) }
            val prefix = String.format(
                Locale.US, "%04d-%02d",
                prev.get(Calendar.YEAR), prev.get(Calendar.MONTH) + 1
            )
            val prevDays = db.getAllDays().filter { it.date.startsWith(prefix) }
            if (prevDays.isNotEmpty()) {
                val cur = days.sumOf { it.earnings }
                val old = prevDays.sumOf { it.earnings }
                val diff = cur - old
                val pct = if (old > 0) diff / old * 100 else 0.0
                textCompare.text = String.format(
                    loc, "%s%,.0f ₽ · %s%.0f%% к прошлому месяцу",
                    if (diff >= 0) "+" else "−", kotlin.math.abs(diff),
                    if (pct >= 0) "+" else "−", kotlin.math.abs(pct)
                )
                textCompare.setTextColor(
                    if (diff >= 0) cAccent() else cDanger()
                )
                textCompare.visibility = View.VISIBLE
            } else {
                textCompare.visibility = View.GONE
            }
        } else {
            textCompare.visibility = View.GONE
        }

        // Банк переработок и средний день
        val overtime = days.sumOf {
            (it.totalHours - p.shiftHours).coerceAtLeast(0.0)
        }
        textBankOt.text = String.format(
            loc, "%.1f ч = %,.0f ₽", overtime, overtime * PayCalc.overHour(p)
        )
        if (days.isNotEmpty()) {
            val avgH = days.sumOf { it.totalHours } / days.size
            val avgM = days.sumOf { it.earnings } / days.size
            textAvg.text = String.format(loc, "%.1f ч · %,.0f ₽", avgH, avgM)
        } else {
            textAvg.text = "—"
        }

        // Топ работ периода: 5 самых частых по количеству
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
            String.format(
                loc, "%s  %s   ×%s",
                w?.code ?: "?",
                w?.name ?: "",
                formatQty(qty)
            )
        }

        // Лента последних 3 дней с переходом в детали
        containerRecent.removeAllViews()
        db.getAllDays().take(3).forEach { day ->
            val row = TextView(requireContext()).apply {
                text = String.format(
                    loc, "%s   %.2f ч   %,.0f ₽",
                    day.date, day.totalHours, day.earnings
                )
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
        if (db.getAllDays().isEmpty()) {
            containerRecent.addView(TextView(requireContext()).apply {
                text = "Дней пока нет"
                textSize = 14f
                setTextColor(cSecondary())
                setPadding(0, 14, 0, 14)
            })
        }

        // Ставки одной строкой
        textRatesLine.text = String.format(
            loc, "Норма: %,.2f ₽/ч · переработка: %,.2f ₽/ч",
            PayCalc.normHour(p), PayCalc.overHour(p)
        )
    }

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
