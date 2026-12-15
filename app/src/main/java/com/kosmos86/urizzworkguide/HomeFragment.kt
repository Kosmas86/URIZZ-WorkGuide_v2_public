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
import androidx.lifecycle.lifecycleScope
import com.kosmos86.urizzworkguide.databinding.FragmentHomeBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

    // ==========================================
    // ОБНОВЛЕНО: Асинхронная загрузка и расчет
    // ==========================================
    private fun render() {
        val loc = Locale.forLanguageTag("ru")
        val (from, to) = rangeFor(mode)
        val p = pay()
        binding.textRange.text = "${ru.format(iso.parse(from)!!)} — ${ru.format(iso.parse(to)!!)}"

        // Запускаем корутину
        viewLifecycleOwner.lifecycleScope.launch {
            val days = withContext(Dispatchers.IO) { db.getDaysBetween(from, to) }

            // Обновляем UI на главном потоке (корутина возвращается сюда автоматически)
            if (days.isEmpty()) {
                binding.textIncome.text = "0 ₽"
                binding.textResult.text = "+0 ₽"
                binding.textResult.setTextColor(cSecondary())
                binding.textOvertime.text = "0 ч"
                binding.textDaysCount.text = "0"
                renderExtras(emptyList(), p)
                return@launch
            }

            val income = days.sumOf { it.earnings }
            val overtime = days.sumOf { (it.totalHours - p.shiftHours).coerceAtLeast(0.0) }
            val deficit = days.sumOf { (p.shiftHours - it.totalHours).coerceAtLeast(0.0) }
            val result = income - days.size * p.shiftHours * PayCalc.normHour(p)

            binding.textIncome.text = String.format(loc, "%,.0f ₽", income)
            binding.textResult.text = String.format(
                loc, "%s%,.0f ₽",
                if (result >= 0) "+" else "−", kotlin.math.abs(result)
            )
            binding.textResult.setTextColor(when { result > 0 -> cAccent(); result < 0 -> cDanger(); else -> cSecondary() })
            binding.textOvertime.text = String.format(loc, "%.2f ч", overtime)
            binding.textDaysCount.text = days.size.toString()

            renderExtras(days, p)
        }
    }

    private suspend fun renderExtras(days: List<DayRecord>, p: PayCalc.Params) {
        val loc = Locale.forLanguageTag("ru")
        val today = iso.format(Calendar.getInstance().time)

        // Все запросы к БД выполняем в фоновом потоке
        val extrasData = withContext(Dispatchers.IO) {
            val todayDay = db.getDay(today)
            val dayKind = db.getDayKind(today)
            val isWorkDay = db.isWorkDay(today)

            // Прогресс смен
            var planned = 0
            if (mode == 0) {
                val cal = Calendar.getInstance()
                planned = db.workDaysInMonth(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
            }

            // Сравнение с прошлым месяцем
            var prevDiff: Double? = null
            var prevPct = 0.0
            if (mode == 0) {
                val prev = Calendar.getInstance().apply { add(Calendar.MONTH, -1) }
                val prefix = String.format(Locale.US, "%04d-%02d", prev.get(Calendar.YEAR), prev.get(Calendar.MONTH) + 1)
                val prevDays = db.getAllDays().filter { it.date.startsWith(prefix) }
                if (prevDays.isNotEmpty()) {
                    val cur = days.sumOf { it.earnings }
                    val old = prevDays.sumOf { it.earnings }
                    prevDiff = cur - old
                    prevPct = if (old > 0) (cur - old) / old * 100 else 0.0
                }
            }

            // Топ работ
            val totals = mutableMapOf<Long, Double>()
            days.forEach { d ->
                db.getDayWorks(d.id).forEach { line ->
                    totals[line.work.id] = (totals[line.work.id] ?: 0.0) + line.qty
                }
            }
            val top = totals.entries.sortedByDescending { it.value }.take(5).map { (id, qty) ->
                val w = db.getWorkById(id)
                String.format(loc, "%s  %s   ×%s", w?.code ?: "?", w?.name ?: "", formatQty(qty))
            }

            val recentDays = db.getAllDays().take(3)

            // Возвращаем всё в одном объекте
            ExtrasData(
                todayDay = todayDay, dayKind = dayKind, isWorkDay = isWorkDay,
                planned = planned, prevDiff = prevDiff, prevPct = prevPct,
                top = top, recentDays = recentDays
            )
        }

        // Теперь обновляем UI на главном потоке
        binding.textToday.text = when {
            extrasData.todayDay != null -> "Сегодня день внесён"
            extrasData.dayKind == 1 -> "Сегодня больничный — ЗП не минусуется"
            extrasData.isWorkDay -> "Сегодня рабочий день"
            else -> "Сегодня смены нет"
        }

        binding.textTodaySub.text = when {
            extrasData.todayDay != null -> String.format(
                loc, "Часы: %.2f · Начислено: %,.0f ₽",
                extrasData.todayDay.totalHours, extrasData.todayDay.earnings
            )
            extrasData.isWorkDay -> "Смена: ${formatHours(p.shiftHours)} ч — день ещё не внесён"
            else -> "Можно отдохнуть — или внести день заранее"
        }

        // Прогресс
        if (mode == 0 && extrasData.planned > 0) {
            binding.progressShifts.max = extrasData.planned
            binding.progressShifts.progress = days.size
            binding.textProgress.text = String.format(loc, "Смен отработано: %d из %d", days.size, extrasData.planned)
            binding.progressShifts.visibility = View.VISIBLE
            binding.textProgress.visibility = View.VISIBLE
        } else {
            binding.progressShifts.visibility = View.GONE
            binding.textProgress.visibility = View.GONE
        }

        // Сравнение
        if (extrasData.prevDiff != null) {
            binding.textCompare.text = String.format(
                loc, "%s%,.0f ₽ · %s%.0f%% к прошлому месяцу",
                if (extrasData.prevDiff >= 0) "+" else "−", kotlin.math.abs(extrasData.prevDiff),
                if (extrasData.prevPct >= 0) "+" else "−", kotlin.math.abs(extrasData.prevPct)
            )

            binding.textCompare.setTextColor(if (extrasData.prevDiff >= 0) cAccent() else cDanger())
            binding.textCompare.visibility = View.VISIBLE
        } else {

            binding.textCompare.visibility = View.GONE
        }

        // Топ работ
        if (extrasData.top.isEmpty()) {
            binding.cardTopWorks.visibility = View.GONE
        } else {

            binding.cardTopWorks.visibility = View.VISIBLE
            binding.textTopWorks.text = extrasData.top.joinToString("\n")
        }

        // Последние дни
        binding.containerRecent.removeAllViews()
        if (extrasData.recentDays.isEmpty()) {
            binding.cardRecent.visibility = View.GONE
        } else {
            binding.cardRecent.visibility = View.VISIBLE
            extrasData.recentDays.forEach { day ->
                val row = TextView(requireContext()).apply {
                    // БЫЛО: text = String.format(loc, "%s   %.2f ч   %,.0f ₽", day.date, day.totalHours, day.earnings)
                    // СТАЛО: форматируем дату
                    text = String.format(loc, "%s   %.2f ч   %,.0f ₽", Fmt.dateRu(day.date), day.totalHours, day.earnings)
                    textSize = 15f
                    setTextColor(cPrimary())
                    setPadding(0, 14, 0, 14)
                    setOnClickListener {
                        val i = Intent(requireContext(), DayDetailActivity::class.java)
                        // ВАЖНО: в Intent передаём всё ещё ISO-формат для корректного поиска в БД
                        i.putExtra(DayDetailActivity.EXTRA_DATE, day.date)
                        startActivity(i)
                    }
                }
                binding.containerRecent.addView(row)
            }
        }
    }

    // Вспомогательный data class для передачи данных из фона в UI
    private data class ExtrasData(
        val todayDay: DayRecord?,
        val dayKind: Int,
        val isWorkDay: Boolean,
        val planned: Int,
        val prevDiff: Double?,
        val prevPct: Double,
        val top: List<String>,
        val recentDays: List<DayRecord>
    )

    private fun formatHours(value: Double): String {
        val loc = Locale.forLanguageTag("ru")
        return if (value % 1.0 == 0.0) value.toInt().toString() else String.format(loc, "%.2f", value)
    }

    private fun formatQty(value: Double): String {
        val loc = Locale.forLanguageTag("ru")
        return if (value % 1.0 == 0.0) value.toInt().toString() else String.format(loc, "%.1f", value)
    }
}