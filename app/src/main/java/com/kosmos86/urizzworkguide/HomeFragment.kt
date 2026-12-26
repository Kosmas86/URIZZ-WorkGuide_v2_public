package com.kosmos86.urizzworkguide

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.color.MaterialColors
import com.kosmos86.urizzworkguide.databinding.FragmentHomeBinding
import java.time.LocalDate
import java.util.Locale

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!
    private val prefs by lazy {
        requireActivity().getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)
    }

    private lateinit var periodFilter: PeriodFilter
    private lateinit var viewModel: HomeViewModel

    private fun cPrimary() =
        com.google.android.material.color.MaterialColors.getColor(
            binding.root, com.google.android.material.R.attr.colorOnSurface
        )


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
        periodFilter = PeriodFilter(requireContext())
        viewModel = ViewModelProvider(this)[HomeViewModel::class.java]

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

        viewModel.state.observe(viewLifecycleOwner) { st -> st?.let(::renderState) }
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

    // Теперь фрагмент только собирает диапазон и просит ViewModel посчитать
    private fun render() {
        val (from, to) = periodFilter.rangeFor()
        binding.textRange.text = "${Fmt.dateRu(from)} — ${Fmt.dateRu(to)}"
        viewModel.load(from, to, periodFilter.mode == 0)
    }

    // Отрисовка состояния: никаких запросов к базе, только виджеты
    private fun renderState(st: HomeState) {
        binding.textIncome.text = st.incomeNet
        binding.textIncomeGross.text = st.incomeGross
        binding.textTotalHours.text = st.totalHours
        binding.textResult.text = st.result
        binding.textOvertime.text = st.overtime
        binding.textOvertimeEarn.text = st.overtimeEarn

        // Прогресс смен (вместе с ним прячем верхний разделитель, чтобы не задваивался)
        val showProgress = periodFilter.mode == 0 && st.planned > 0
        binding.dividerProgress.visibility = if (showProgress) View.VISIBLE else View.GONE
        if (showProgress) {
            binding.progressShifts.max = st.planned
            binding.progressShifts.progress = st.daysInPeriod
            binding.textProgress.text = String.format(
                Locale.forLanguageTag("ru"),
                "В текущем месяце смен отработано: %d из %d", st.daysInPeriod, st.planned
            )
            binding.progressShifts.visibility = View.VISIBLE
            binding.textProgress.visibility = View.VISIBLE
        } else {
            binding.progressShifts.visibility = View.GONE
            binding.textProgress.visibility = View.GONE
        }

        // Сравнение с прошлым месяцем
        if (st.prevDiff != null) {
            val ok = st.prevDiff >= 0
            binding.textCompare.text = String.format(
                Locale.forLanguageTag("ru"), "%s%,.2f ₽ · %s%.0f%% к прошлому месяцу",
                if (ok) "+" else "−", kotlin.math.abs(st.prevDiff),
                if (ok) "+" else "−", kotlin.math.abs(st.prevPct)
            )
            val color = MaterialColors.getColor(
                binding.root, if (ok) R.attr.statusOk else R.attr.statusBad
            )
            binding.textCompare.setTextColor(color)
            binding.textCompare.setBackgroundResource(R.drawable.bg_pill)
            binding.textCompare.backgroundTintList =
                ColorStateList.valueOf(ColorUtils.setAlphaComponent(color, 38))
            binding.textCompare.visibility = View.VISIBLE
        } else {
            binding.textCompare.visibility = View.GONE
        }

        // Топ работ — теперь список с разделителями, как в «Последних днях»
        binding.containerTop.removeAllViews()
        if (st.top.isEmpty()) {
            binding.cardTopWorks.visibility = View.GONE
        } else {
            binding.cardTopWorks.visibility = View.VISIBLE
            st.top.forEach { line ->
                val row = TextView(requireContext()).apply {
                    text = line
                    textSize = 15f
                    setTextColor(cPrimary())
                    setPadding(0, 8, 0, 8)
                }
                binding.containerTop.addView(row)
            }
        }

        // Последние дни — как было, разделители даёт android:divider в разметке
        binding.containerRecent.removeAllViews()
        if (st.recentDays.isEmpty()) {
            binding.cardRecent.visibility = View.GONE
        } else {
            binding.cardRecent.visibility = View.VISIBLE
            st.recentDays.forEach { day ->
                val row = TextView(requireContext()).apply {
                    text = "${Fmt.dateRu(day.date)}   ${Fmt.hours(day.totalHours)} ч" +
                            "   ${Fmt.money(PayCalc.displayAmount(prefs, day.earnings))} ₽"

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
}
