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
import java.time.LocalDate
import java.util.Locale

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private lateinit var db: DbHelper

    // Настройки приложения — нужны для PayCalc.paramsFor (НДФЛ и запасные смены)
    private val prefs by lazy {
        requireActivity().getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)
    }

    private var mode = 0
    private var customFrom = LocalDate.now().toString()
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
        db = DbHelper.get(requireContext())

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
                    val now = LocalDate.now()
                    customTo = now.toString()
                    customFrom = now.withDayOfMonth(1).toString()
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
        val current = Fmt.parse(if (isFrom) customFrom else customTo) ?: LocalDate.now()
        DatePickerDialog(requireContext(), { _, y, m, d ->
            val picked = LocalDate.of(y, m + 1, d)
            if (isFrom) customFrom = picked.toString() else customTo = picked.toString()
            updateCustomLabels()
            render()
        }, current.year, current.monthValue - 1, current.dayOfMonth).show()
    }

    private fun updateCustomLabels() {
        binding.textFrom.text = Fmt.dateRu(customFrom)
        binding.textTo.text = Fmt.dateRu(customTo)
    }

    private fun rangeFor(mode: Int): Pair<String, String> = when (mode) {
        1 -> {
            val prev = LocalDate.now().minusMonths(1)
            Pair(prev.withDayOfMonth(1).toString(), prev.withDayOfMonth(prev.lengthOfMonth()).toString())
        }
        2 -> Pair(customFrom, customTo)
        else -> {
            val now = LocalDate.now()
            Pair(now.withDayOfMonth(1).toString(), now.toString())
        }
    }

    private fun settingsPrefs() = requireActivity().getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)
    private fun pay(): PayCalc.Params = PayCalc.fromPrefs(settingsPrefs())

    // ==========================================
    // АСИНХРОННАЯ ЗАГРУЗКА И РАСЧЕТ
    // ==========================================
    private fun render() {
        val loc = Locale.forLanguageTag("ru")
        val (from, to) = rangeFor(mode)
        val p = pay()
        binding.textRange.text = "${Fmt.dateRu(from)} — ${Fmt.dateRu(to)}"

        // Запускаем корутину
        viewLifecycleOwner.lifecycleScope.launch {
            val days = withContext(Dispatchers.IO) {
                db.runPendingRecalc(prefs)   // один раз после миграции — пересчёт от округлённых часов
                db.getDaysBetween(from, to)
            }


            // Обновляем UI на главном потоке (корутина возвращается сюда автоматически)
            if (days.isEmpty()) {
                binding.textIncome.text = "0,00 ₽"
                binding.textTotalHours.text = "0,00 ч"
                binding.textResult.text = "0,00 ₽"
                binding.textOvertime.text = "0,00 ч"
                binding.textOvertimeEarn.text = "0,00 ₽"
                renderExtras(emptyList(), p)
                return@launch
            }

            val income = days.sumOf { it.earnings }
            // Общее количество часов за период
            val hoursTotal = days.sumOf { it.totalHours }

            // Переработка и её заработок — по параметрам месяца каждого дня,
            // как в истории: смены берём из базы, а не из настроек
            val (overtime, overEarn) = withContext(Dispatchers.IO) {
                val paramsCache = mutableMapOf<Pair<Int, Int>, PayCalc.Params>()
                var over = 0.0
                var overEarnSum = 0.0
                days.forEach { d ->
                    val date = Fmt.parse(d.date) ?: return@forEach
                    val pd = paramsCache.getOrPut(date.year to date.monthValue) {
                        PayCalc.paramsFor(db, prefs, date.year, date.monthValue)
                    }
                    val o = (d.totalHours - pd.shiftHours).coerceAtLeast(0.0)
                    over += o
                    overEarnSum += o * PayCalc.overHour(pd)
                }
                over to overEarnSum
            }

            binding.textIncome.text = String.format(loc, "%,.2f ₽", income)
            binding.textTotalHours.text = "${formatHours(hoursTotal)} ч"
            // Заработок за все часы за вычетом НДФЛ — что получат на руки
            binding.textResult.text = String.format(loc, "%,.2f ₽", PayCalc.net(p, income))
            binding.textOvertime.text = "${formatHours(overtime)} ч"
            // Переработка на руки: с вычетом НДФЛ
            binding.textOvertimeEarn.text = String.format(loc, "%,.2f ₽", PayCalc.net(p, overEarn))
            renderExtras(days, p)
        }
    }

    private suspend fun renderExtras(days: List<DayRecord>, p: PayCalc.Params) {
        val loc = Locale.forLanguageTag("ru")
        val today = LocalDate.now().toString()

        // Все запросы к БД выполняем в фоновом потоке
        val extrasData = withContext(Dispatchers.IO) {
            val todayDay = db.getDay(today)
            val dayKind = db.getDayKind(today)
            val isWorkDay = db.isWorkDay(today)

            // Прогресс смен
            var planned = 0
            if (mode == 0) {
                val now = LocalDate.now()
                planned = db.workDaysInMonth(now.year, now.monthValue)
            }

            // Сравнение с прошлым месяцем
            var prevDiff: Double? = null
            var prevPct = 0.0
            if (mode == 0) {
                val prev = LocalDate.now().minusMonths(1)
                val prefix = String.format(Locale.US, "%04d-%02d", prev.year, prev.monthValue)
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
            extrasData.dayKind != 0 -> "Сегодня больничный/отпуск — смена не в счёт"
            extrasData.isWorkDay -> "Сегодня рабочий день"
            else -> "Сегодня смены нет"
        }

        binding.textTodaySub.text = when {
            extrasData.todayDay != null -> String.format(
                loc, "Часы: %.2f · Начислено: %,.2f ₽",
                extrasData.todayDay.totalHours, extrasData.todayDay.earnings
            )
            extrasData.isWorkDay -> "Смена: ${formatHours(p.shiftHours)} ч — день ещё не внесён"
            else -> "Можно отдохнуть — или внести день заранее"
        }

        // Прогресс
        if (mode == 0 && extrasData.planned > 0) {
            binding.progressShifts.max = extrasData.planned
            binding.progressShifts.progress = days.size
            binding.textProgress.text = String.format(loc, "В текущем месяце смен отработано: %d из %d", days.size, extrasData.planned)
            binding.progressShifts.visibility = View.VISIBLE
            binding.textProgress.visibility = View.VISIBLE
        } else {
            binding.progressShifts.visibility = View.GONE
            binding.textProgress.visibility = View.GONE
        }

        // Сравнение
        if (extrasData.prevDiff != null) {
            binding.textCompare.text = String.format(
                loc, "%s%,.2f ₽ · %s%.0f%% к прошлому месяцу",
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
                    text = String.format(loc, "%s   %.2f ч   %,.2f ₽",
                        Fmt.dateRu(day.date), day.totalHours, day.earnings)
                    textSize = 15f
                    setTextColor(cPrimary())
                    setPadding(0, 14, 0, 14)
                    setOnClickListener {
                        val i = Intent(requireContext(), DayDetailActivity::class.java)
                        // ВАЖНО: в Intent передаём ISO-формат для корректного поиска в БД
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

    private fun formatHours(value: Double): String =
        String.format(Locale.forLanguageTag("ru"), "%.2f", value)


    private fun formatQty(value: Double): String = value.toInt().toString()
}
