package com.kosmos86.urizzworkguide

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.kosmos86.urizzworkguide.databinding.FragmentHomeBinding
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private lateinit var db: DbHelper

    private val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val ru = SimpleDateFormat("dd.MM.yyyy", Locale.forLanguageTag("ru"))

    private var mode = 0
    private var customFrom = iso.format(Calendar.getInstance().time)
    private var customTo = customFrom

    private fun cPrimary() = ContextCompat.getColor(requireContext(), R.color.text_primary)
    private fun cSecondary() = ContextCompat.getColor(requireContext(), R.color.text_secondary)
    private fun cAccent() = ContextCompat.getColor(requireContext(), R.color.accent)
    private fun cDanger() = ContextCompat.getColor(requireContext(), R.color.danger)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = DbHelper(requireContext())

        val periodAdapter = ArrayAdapter(
            requireContext(), R.layout.item_spinner,
            listOf("Текущий месяц", "Прошлый месяц", "Период с .. по ..")
        )
        periodAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        binding.spinnerPeriod.adapter = periodAdapter

        binding.spinnerPeriod.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                mode = pos
                if (mode == 2) {
                    val cal = Calendar.getInstance()
                    customTo = iso.format(cal.time)
                    cal.set(Calendar.DAY_OF_MONTH, 1)
                    customFrom = iso.format(cal.time)
                    updateCustomLabels()
                }
                binding.layoutCustom.visibility = if (mode == 2) View.VISIBLE else View.GONE
                render()
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        binding.textFrom.setOnClickListener { pickDate(true) }
        binding.textTo.setOnClickListener { pickDate(false) }
        binding.buttonShowPeriod.setOnClickListener { render() }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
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
        binding.textFrom.text = ru.format(iso.parse(customFrom)!!)
        binding.textTo.text = ru.format(iso.parse(customTo)!!)
    }

    private fun rangeFor(mode: Int): Pair<String, String> {
        val cal = Calendar.getInstance()
        return when (mode) {
            1 -> {
                cal.add(Calendar.MONTH, -1)
                val lastDay = cal.clone() as Calendar
                lastDay.set(Calendar.DAY_OF_MONTH, lastDay.getActualMaximum(Calendar.DAY_OF_MONTH))
                Pair(iso.format(cal.time).substring(0, 8) + "01", iso.format(lastDay.time))
            }
            2 -> Pair(customFrom, customTo)
            else -> {
                val from = iso.format(cal.time).substring(0, 8) + "01"
                val to = iso.format(cal.time)
                Pair(from, to)
            }
        }
    }

    private fun settingsPrefs() = requireActivity().getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)
    private fun pay(): PayCalc.Params = PayCalc.fromPrefs(settingsPrefs())

    private fun render() {
        val loc = Locale.forLanguageTag("ru")
        val (from, to) = rangeFor(mode)
        val p = pay()
        val days = db.getDaysBetween(from, to)
        binding.textRange.text = "${ru.format(iso.parse(from)!!)} — ${ru.format(iso.parse(to)!!)}"

        if (days.isEmpty()) {
            binding.textIncome.text = "0 ₽"
            binding.textResult.text = "+0 ₽"
            binding.textResult.setTextColor(cSecondary())
            binding.textOvertime.text = "0 ч"
            binding.textDaysCount.text = "0"
            renderExtras(emptyList(), p)
            return
        }

        val income = days.sumOf { it.earnings }
        val overtime = days.sumOf { (it.totalHours - p.shiftHours).coerceAtLeast(0.0) }
        val deficit = days.sumOf { (p.shiftHours - it.totalHours).coerceAtLeast(0.0) }
        val loss = deficit * PayCalc.normHour(p)
        val result = income - days.size * p.shiftHours * PayCalc.normHour(p)

        binding.textIncome.text = String.format(loc, "%,.0f ₽", income)
        binding.textResult.text = String.format(loc, "%s%,.0f ₽", if (result >= 0) "+" else "−", kotlin.math.abs(result))
        binding.textResult.setTextColor(when { result > 0 -> cAccent(); result < 0 -> cDanger(); else -> cSecondary() })
        binding.textOvertime.text = String.format(loc, "%.2f ч", overtime)
        binding.textDaysCount.text = days.size.toString()
        renderExtras(days, p)
    }

    private fun renderExtras(days: List<DayRecord>, p: PayCalc.Params) {
        val loc = Locale.forLanguageTag("ru")
        val today = iso.format(Calendar.getInstance().time)

        // ==========================================
        // 1. БЛОК "СЕГОДНЯ"
        // ==========================================
        val todayDay = db.getDay(today)
        binding.textToday.text = when {
            todayDay != null -> "Сегодня день внесён"
            db.getDayKind(today) == 1 -> "Сегодня больничный — ЗП не минусуется"
            db.isWorkDay(today) -> "Сегодня рабочий день"
            else -> "Сегодня смены нет"
        }

        binding.textTodaySub.text = when {
            todayDay != null -> String.format(loc, "Часы: %.2f · Начислено: %,.0f ₽", todayDay.totalHours, todayDay.earnings)
            db.isWorkDay(today) -> "Смена: ${formatHours(p.shiftHours)} ч — день ещё не внесён"
            else -> "Можно отдохнуть — или внести день заранее"
        }

        // ==========================================
        // 2. ПРОГРЕСС СМЕН (Только для текущего месяца)
        // ==========================================
        if (mode == 0) {
            val cal = Calendar.getInstance()
            val planned = db.workDaysInMonth(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
            if (planned > 0) {
                binding.progressShifts.max = planned
                binding.progressShifts.progress = days.size
                binding.textProgress.text = String.format(loc, "Смен отработано: %d из %d", days.size, planned)
                binding.progressShifts.visibility = View.VISIBLE
                binding.textProgress.visibility = View.VISIBLE
            } else {
                binding.progressShifts.visibility = View.GONE
                binding.textProgress.visibility = View.GONE
            }
        } else {
            binding.progressShifts.visibility = View.GONE
            binding.textProgress.visibility = View.GONE
        }

        // ==========================================
        // 3. СРАВНЕНИЕ С ПРОШЛЫМ МЕСЯЦЕМ (Только для текущего)
        // ==========================================
        if (mode == 0) {
            val prev = Calendar.getInstance().apply { add(Calendar.MONTH, -1) }
            val prefix = String.format(Locale.US, "%04d-%02d", prev.get(Calendar.YEAR), prev.get(Calendar.MONTH) + 1)
            val prevDays = db.getAllDays().filter { it.date.startsWith(prefix) }

            if (prevDays.isNotEmpty()) {
                val cur = days.sumOf { it.earnings }
                val old = prevDays.sumOf { it.earnings }
                val diff = cur - old
                val pct = if (old > 0) diff / old * 100 else 0.0

                binding.textCompare.text = String.format(
                    loc, "%s%,.0f ₽ · %s%.0f%% к прошлому месяцу",
                    if (diff >= 0) "+" else "−", kotlin.math.abs(diff),
                    if (pct >= 0) "+" else "−", kotlin.math.abs(pct)
                )
                binding.textCompare.setTextColor(if (diff >= 0) cAccent() else cDanger())
                binding.textCompare.visibility = View.VISIBLE
            } else {
                binding.textCompare.visibility = View.GONE
            }
        } else {
            binding.textCompare.visibility = View.GONE
        }

        // ==========================================
        // 4. МЕТРИКИ (Дней, Переработка, Недобор, Результат)
        // ==========================================
        binding.textDaysCount.text = days.size.toString()

        // Переработка (считается всегда)
        val overtimeHours = days.sumOf { (it.totalHours - p.shiftHours).coerceAtLeast(0.0) }
        binding.textOvertime.text = String.format(loc, "%.2f ч", overtimeHours)
        binding.textOvertime.setTextColor(if (overtimeHours > 0) cAccent() else cSecondary())

        // Недобор (по часам)
        val deficitHours = days.sumOf { (p.shiftHours - it.totalHours).coerceAtLeast(0.0) }

        if (deficitHours > 0) {
            binding.cardDeficit.visibility = View.VISIBLE
            binding.textDeficit.text = String.format(loc, "%.1f ч", deficitHours)

            if (p.calcMode == CalcMode.ACTUAL) {
                // Режим "По факту" — недобор бьет по карману
                binding.textDeficitLabel.text = "НЕДОБОР (В ЗП)"
                binding.textDeficit.setTextColor(cDanger())
                binding.textDeficitLabel.setTextColor(cDanger())
            } else {
                // Режим "Полная смена" — недобор справочный
                binding.textDeficitLabel.text = "НЕДОБОР (СПРАВОЧНО)"
                binding.textDeficit.setTextColor(cSecondary())
                binding.textDeficitLabel.setTextColor(cSecondary())
            }
        } else {
            binding.cardDeficit.visibility = View.GONE
        }

        // Результат (разница между фактическим доходом и идеальным)
        val expected = days.size * p.shiftHours * PayCalc.normHour(p)
        val result = days.sumOf { it.earnings } - expected

        binding.textResult.text = String.format(
            loc, "%s%,.0f ₽",
            if (result >= 0) "+" else "−", kotlin.math.abs(result)
        )
        binding.textResult.setTextColor(
            when {
                result > 0 -> cAccent()
                result < 0 -> cDanger()
                else -> cSecondary()
            }
        )

        // ==========================================
        // 5. ТОП РАБОТ
        // ==========================================
        val totals = mutableMapOf<Long, Double>()
        days.forEach { d ->
            db.getDayWorks(d.id).forEach { line ->
                totals[line.work.id] = (totals[line.work.id] ?: 0.0) + line.qty
            }
        }
        val top = totals.entries.sortedByDescending { it.value }.take(5)

        if (top.isEmpty()) {
            binding.cardTopWorks.visibility = View.GONE
        } else {
            binding.cardTopWorks.visibility = View.VISIBLE
            binding.textTopWorks.text = top.joinToString("\n") { (id, qty) ->
                val w = db.getWorkById(id)
                String.format(loc, "%s  %s   ×%s", w?.code ?: "?", w?.name ?: "", formatQty(qty))
            }
        }

        // ==========================================
        // 6. ПОСЛЕДНИЕ ДНИ
        // ==========================================
        binding.containerRecent.removeAllViews()
        val recentDays = db.getAllDays().take(3)

        if (recentDays.isEmpty()) {
            binding.cardRecent.visibility = View.GONE
        } else {
            binding.cardRecent.visibility = View.VISIBLE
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
                binding.containerRecent.addView(row)
            }
        }
    }

    private fun formatHours(value: Double): String {
        val loc = Locale.forLanguageTag("ru")
        return if (value % 1.0 == 0.0) value.toInt().toString() else String.format(loc, "%.2f", value)
    }

    private fun formatQty(value: Double): String {
        val loc = Locale.forLanguageTag("ru")
        return if (value % 1.0 == 0.0) value.toInt().toString() else String.format(loc, "%.1f", value)
    }
}