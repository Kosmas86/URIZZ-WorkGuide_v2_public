package com.kosmos86.urizzworkguide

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
import android.content.res.ColorStateList
import androidx.core.graphics.ColorUtils


class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private lateinit var db: DbHelper
    private lateinit var periodFilter: PeriodFilter

    // Настройки приложения — нужны для PayCalc.paramsFor (НДФЛ и запасные смены)
    private val prefs by lazy {
        requireActivity().getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun cPrimary() = ContextCompat.getColor(requireContext(), R.color.text_primary)
    private fun cSecondary() = ContextCompat.getColor(requireContext(), R.color.text_secondary)
    private fun cAccent() = ContextCompat.getColor(requireContext(), R.color.accent)
    private fun cDanger() = ContextCompat.getColor(requireContext(), R.color.danger)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = DbHelper.get(requireContext())
        periodFilter = PeriodFilter(requireContext())

        val periodAdapter = ArrayAdapter(
            requireContext(), R.layout.item_spinner,
            listOf("Текущий месяц", "Прошлый месяц", "Период с .. по ..")
        )
        periodAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        binding.spinnerPeriod.adapter = periodAdapter

        binding.spinnerPeriod.onItemSelectedListener =
            object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?,
                    v: View?,
                    pos: Int,
                    id: Long
                ) {
                    periodFilter.mode = pos
                    if (periodFilter.mode == 2) {
                        periodFilter.resetCustomToCurrentMonth()
                        periodFilter.updateLabels(binding.textFrom, binding.textTo)
                    }
                    binding.layoutCustom.visibility =
                        if (periodFilter.mode == 2) View.VISIBLE else View.GONE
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
        periodFilter.pickDate(isFrom, binding.textFrom, binding.textTo) { render() }
    }

    private fun settingsPrefs() =
        requireActivity().getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)

    private fun pay(): PayCalc.Params = PayCalc.fromPrefs(settingsPrefs())

    // ==========================================
    // АСИНХРОННАЯ ЗАГРУЗКА И РАСЧЕТ
    // ==========================================
    private fun render() {
        val (from, to) = periodFilter.rangeFor()
        val p = pay()
        binding.textRange.text = "${Fmt.dateRu(from)} — ${Fmt.dateRu(to)}"

        viewLifecycleOwner.lifecycleScope.launch {
            val days = withContext(Dispatchers.IO) { db.getDaysBetween(from, to) }

            if (days.isEmpty()) {
                binding.textIncome.text = "0 ₽"
                binding.textIncomeGross.text = "До вычета НДФЛ: 0 ₽"
                binding.textTotalHours.text = "0,00 ч"
                binding.textResult.text = "0 ₽"
                binding.textOvertime.text = "0,00 ч"
                binding.textOvertimeEarn.text = "0 ₽"
                renderExtras(emptyList(), p)
                return@launch
            }

            val income = days.sumOf { it.earnings }

            // Переработка, её заработок и нормо-часы — по параметрам месяца каждого дня,
            // как в истории: смены берём из базы, а не из настроек.
            // Нормо-часы дня = первые shiftHours смены (если смена короче — все её часы)
            val (overtime, overEarn, normEarn, normHoursSum) = withContext(Dispatchers.IO) {
                val paramsCache = mutableMapOf<Pair<Int, Int>, PayCalc.Params>()
                var over = 0.0
                var overEarnSum = 0.0
                var normEarnSum = 0.0
                var normHours = 0.0
                days.forEach { d ->
                    val date = Fmt.parse(d.date) ?: return@forEach
                    val pd = paramsCache.getOrPut(date.year to date.monthValue) {
                        PayCalc.paramsFor(db, prefs, date.year, date.monthValue)
                    }
                    val nh = d.totalHours.coerceAtMost(pd.shiftHours)
                    val o = (d.totalHours - pd.shiftHours).coerceAtLeast(0.0)
                    normHours += nh
                    over += o
                    overEarnSum += o * PayCalc.overHour(pd)
                    normEarnSum += nh * PayCalc.normHour(pd)
                }
                Quad(over, overEarnSum, normEarnSum, normHours)
            }

            // Большая цифра — итог периода на руки: нормо-часть + переработка, обе после НДФЛ
            // Цвет — из разметки (?attr/colorPrimary), как у значка ₽ раньше
            binding.textIncome.text = "${Fmt.money(PayCalc.net(p, income))} ₽"
            // Справка под ней — то же начисление, но до вычета НДФЛ (для сверки с листком)
            binding.textIncomeGross.text = "До вычета НДФЛ: ${Fmt.money(income)} ₽"
            // Плитка часов — нормо-часы: им соответствует сумма плитки «На руки»
            binding.textTotalHours.text = "${Fmt.hours(normHoursSum)} ч"
            // Плитка «На руки» — заработок за нормо-часы, с вычетом НДФЛ
            binding.textResult.text = "${Fmt.money(PayCalc.net(p, normEarn))} ₽"
            // Переработка-часы — только сверх смены
            binding.textOvertime.text = "${Fmt.hours(overtime)} ч"
            // Переработка на руки: с вычетом НДФЛ
            binding.textOvertimeEarn.text = "${Fmt.money(PayCalc.net(p, overEarn))} ₽"
            renderExtras(days, p)
        }
    }

    // Простой носитель четырёх значений вместо Triple
    private data class Quad(val a: Double, val b: Double, val c: Double, val d: Double)

    private suspend fun renderExtras(days: List<DayRecord>, p: PayCalc.Params) {
        val loc = Locale.forLanguageTag("ru")
        val today = Fmt.todayIso()

        val extrasData = withContext(Dispatchers.IO) {
            val todayDay = db.getDay(today)
            val dayKind = db.getDayKind(today)
            val isWorkDay = db.isWorkDay(today)

            // Прогресс смен
            var planned = 0
            if (periodFilter.mode == 0) {
                val now = LocalDate.now()
                planned = db.workDaysInMonth(now.year, now.monthValue)
            }

            // Сравнение с прошлым месяцем
            var prevDiff: Double? = null
            var prevPct = 0.0
            if (periodFilter.mode == 0) {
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
                String.format(loc, "%s  %s   ×%s", w?.code ?: "?", w?.name ?: "", Fmt.qty(qty))
            }

            val recentDays = db.getAllDays().take(3)

            ExtrasData(
                todayDay = todayDay, dayKind = dayKind, isWorkDay = isWorkDay,
                planned = planned, prevDiff = prevDiff, prevPct = prevPct,
                top = top, recentDays = recentDays
            )
        }

//        binding.textToday.text = when {
//            extrasData.todayDay != null -> "Сегодня день внесён"
//            extrasData.dayKind != 0 -> "Сегодня больничный/отпуск — смена не в счёт"
//            extrasData.isWorkDay -> "Сегодня рабочий день"
//            else -> "Сегодня смены нет"
//        }
//
//        binding.textTodaySub.text = when {
//            extrasData.todayDay != null ->
//                "Часы: ${Fmt.hours(extrasData.todayDay.totalHours)} · Начислено: ${Fmt.money(extrasData.todayDay.earnings)} ₽"
//            extrasData.isWorkDay -> "Смена: ${Fmt.hours(p.shiftHours)} ч — день ещё не внесён"
//            else -> "Можно отдохнуть — или внести день заранее"
//        }

        // Прогресс
        if (periodFilter.mode == 0 && extrasData.planned > 0) {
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
            val ok = extrasData.prevDiff >= 0
            binding.textCompare.text = String.format(
                loc, "%s%,.2f ₽ · %s%.0f%% к прошлому месяцу",
                if (ok) "+" else "−", kotlin.math.abs(extrasData.prevDiff),
                if (ok) "+" else "−", kotlin.math.abs(extrasData.prevPct)
            )
            val color = ContextCompat.getColor(
                requireContext(), if (ok) R.color.status_ok else R.color.status_bad
            )
            binding.textCompare.setTextColor(color)
            binding.textCompare.setBackgroundResource(R.drawable.bg_pill)
            binding.textCompare.backgroundTintList =
                ColorStateList.valueOf(ColorUtils.setAlphaComponent(color, 38))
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
                    text = "${Fmt.dateRu(day.date)}   ${Fmt.hours(day.totalHours)} ч   ${Fmt.money(day.earnings)} ₽"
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
}
