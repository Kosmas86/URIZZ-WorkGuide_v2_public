package com.kosmos86.urizzworkguide

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.color.MaterialColors
import com.kosmos86.urizzworkguide.databinding.FragmentCalcSettingsBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import com.google.android.material.R as MaterialR

class CalcFragment : Fragment() {

    private var _binding: FragmentCalcSettingsBinding? = null
    private val binding get() = _binding!!

    private lateinit var db: DbHelper
    private lateinit var prefs: SharedPreferences
    private lateinit var calendarAdapter: CalendarAdapter

    private var year = LocalDate.now().year
    private var month = LocalDate.now().monthValue
    private var monthCalendar: Map<String, Pair<Boolean, Int>> = emptyMap()


    private val holidays = setOf("01-01", "01-02", "01-03", "01-04", "01-05", "01-06", "01-07", "01-08", "02-23", "03-08", "05-01", "05-09", "06-12", "11-04")
    private val monthNames = listOf("Январь", "Февраль", "Март", "Апрель", "Май", "Июнь", "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь")

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentCalcSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = DbHelper.get(requireContext())
        prefs = requireActivity().getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)

        // Инициализация календаря
        calendarAdapter = CalendarAdapter { date, state ->
            viewLifecycleOwner.lifecycleScope.launch {
                val key = date.toString()
                // Тап по рабочему дню переводит его в больничный/отпуск —
                // если в дне есть работы, предупреждаем об удалении
                if (state == 1) {
                    val hasEntries = withContext(Dispatchers.IO) { db.getDay(key) != null }
                    if (hasEntries) {
                        AlertDialog.Builder(requireContext())
                            .setTitle("В дне есть работы")
                            .setMessage("Отметить день больничным/отпуском? Внесённые работы будут удалены, и день не будет считаться сменой.")
                            .setPositiveButton("Удалить и отметить") { _, _ -> applyDayMark(key, state) }
                            .setNegativeButton("Отмена", null)
                            .show()
                        return@launch
                    }
                }
                applyDayMark(key, state)
            }
        }

        binding.calendarGrid.layoutManager = GridLayoutManager(requireContext(), 7)
        binding.calendarGrid.adapter = calendarAdapter

        binding.editSalary.setText(PreferencesHelper.getSalaryString(prefs))
        binding.editShiftHours.setText(PreferencesHelper.getShiftHoursString(prefs))
        binding.editNdfl.setText(PreferencesHelper.getNdflString(prefs))

        binding.btnPrevMonth.setOnClickListener { shiftMonth(-1) }
        binding.btnNextMonth.setOnClickListener { shiftMonth(1) }

        binding.btnFill.setOnClickListener { fillMonthAsync() }
        binding.buttonAutofillYear.setOnClickListener { autoFillYearAsync() }
        // Заполняем ФИО при запуске
        binding.editFio.setText(PreferencesHelper.getUserFio(prefs))
        // Заполняем табельный номер при запуске
        binding.editTabNum.setText(PreferencesHelper.getUserTableNum(prefs))


        binding.buttonSave.setOnClickListener { saveSettingsAsync() }
        binding.buttonAddOperand.setOnClickListener { operandDialog(null, -1) }
        binding.buttonResetFormula.setOnClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle("Стандартная формула")
                .setMessage("Вернуть Премия 35% + РК 70% + Северные 50%?")
                .setPositiveButton("Вернуть") { _, _ ->
                    PreferencesHelper.writeOperands(prefs, PayCalc.defaultOperands())
                    refreshOperandList()
                    updateRateCard()
                    updateSummary()
                }
                .setNegativeButton("Отмена", null).show()
        }

        setupThemeSpinner()
        setupPaletteSpinner()
        refreshOperandList()
        updateRateCard()

        val today = LocalDate.now()
        viewLifecycleOwner.lifecycleScope.launch {
            val hasDays = withContext(Dispatchers.IO) { db.hasCalendarDaysInMonth(year, month) }
            if (year == today.year && month == today.monthValue && !hasDays) {
                fillMonthAsync()
            } else {
                rebuild()
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun setupThemeSpinner() {
        binding.spinnerTheme.adapter = ArrayAdapter(requireContext(), R.layout.item_spinner, listOf("Как в системе", "Светлая", "Тёмная")).apply { setDropDownViewResource(R.layout.item_spinner_dropdown) }
        binding.spinnerTheme.setSelection(when (PreferencesHelper.getTheme(prefs)) { "light" -> 1; "dark" -> 2; else -> 0 })
        binding.spinnerTheme.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val value = when (pos) { 1 -> "light"; 2 -> "dark"; else -> "system" }
                if (value != PreferencesHelper.getTheme(prefs)) {
                    PreferencesHelper.setTheme(prefs, value)
                    AppCompatDelegate.setDefaultNightMode(when (value) { "light" -> AppCompatDelegate.MODE_NIGHT_NO; "dark" -> AppCompatDelegate.MODE_NIGHT_YES; else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM })
                    requireActivity().recreate()
                }
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
    }

    private fun setupPaletteSpinner() {
        val palettes = listOf("indigo", "ocean", "warm", "sage", "mono", "coffee", "terracotta", "sandstone")
        val labels = listOf("Индиго (Синий)", "Океан (Бирюзовый)", "Теплая (Янтарная)", "Шалфей (Зеленый)", "Монохром (Строгий)", "Кофе с молоком (Уютный)", "Терракота (Осенний)", "Песчаник (Золотистый)")
        binding.spinnerPalette.adapter = ArrayAdapter(requireContext(), R.layout.item_spinner, labels).apply { setDropDownViewResource(R.layout.item_spinner_dropdown) }
        binding.spinnerPalette.setSelection(palettes.indexOf(PreferencesHelper.getPalette(prefs)).coerceAtLeast(0))
        binding.spinnerPalette.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (palettes[pos] != PreferencesHelper.getPalette(prefs)) {
                    PreferencesHelper.setPalette(prefs, palettes[pos])
                    requireActivity().recreate()
                }
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
    }

    private fun readDouble(edit: EditText, def: Double): Double = edit.text.toString().replace(',', '.').trim().toDoubleOrNull() ?: def

    private fun params(): PayCalc.Params = PayCalc.Params(
        salary = readDouble(binding.editSalary, 28060.0),
        shiftsPerMonth = PreferencesHelper.getShiftsPerMonth(prefs),
        ndfl = readDouble(binding.editNdfl, 13.0) / 100.0,
        shiftHours = readDouble(binding.editShiftHours, 8.0),
        operands = PreferencesHelper.readOperands(prefs)
    )

    // Оставляем getThemeColor, так как он используется в refreshOperandList
    private fun getThemeColor(attrId: Int): Int = MaterialColors.getColor(requireView(), attrId, 0)

    private fun refreshOperandList() {
        binding.listOperands.removeAllViews()
        val loc = Locale.forLanguageTag("ru")
        val ops = PreferencesHelper.readOperands(prefs)
        val textColor = getThemeColor(MaterialR.attr.colorOnSurface)

        ops.forEachIndexed { index, op ->
            val row = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 12, 0, 12) }
            val label = TextView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                text = String.format(loc, "%s — %.0f%% от %s%s", op.name, op.percent, PayCalc.baseName(op.base), if (op.enabled) "" else " (выкл)")
                textSize = 15f; setTextColor(textColor); setOnClickListener { operandDialog(op, index) }
            }
            row.addView(label)
            val del = Button(requireContext()).apply {
                text = "✕"; minWidth = 0; setPadding(24, 0, 24, 0)
                setOnClickListener {
                    AlertDialog.Builder(requireContext()).setTitle("Удалить операнд").setMessage("Убрать «${op.name}» из формулы?")
                        .setPositiveButton("Удалить") { _, _ ->
                            val current = PreferencesHelper.readOperands(prefs).toMutableList()
                            current.removeAt(index)
                            PreferencesHelper.writeOperands(prefs, current)
                            refreshOperandList(); updateRateCard(); updateSummary()
                        }.setNegativeButton("Отмена", null).show()
                }
            }
            row.addView(del); binding.listOperands.addView(row)
        }
    }

    private fun operandDialog(existing: Operand?, index: Int) {
        val ctx = requireContext()
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0) }
        fun addLabel(text: String) { box.addView(TextView(ctx).apply { this.text = text }) }

        addLabel("Название")
        val editName = EditText(ctx).apply { setText(existing?.name ?: "") }
        box.addView(editName)

        addLabel("Процент, %")
        val editPercent = EditText(ctx).apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL; setText(if (existing != null) existing.percent.toString() else "") }
        box.addView(editPercent)

        addLabel("База расчёта")
        val spinner = Spinner(ctx).apply {
            adapter = ArrayAdapter(ctx, R.layout.item_spinner, listOf(0, 1, 2).map { PayCalc.baseName(it) }).apply { setDropDownViewResource(R.layout.item_spinner_dropdown) }
            setSelection(existing?.base ?: 0)
            box.addView(this, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = pad / 2 })
        }

        val checkEnabled = CheckBox(ctx).apply {
            text = "Включён в расчёт"; isChecked = existing?.enabled ?: true
            box.addView(this, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = pad / 2 })
        }

        AlertDialog.Builder(ctx).setTitle(if (existing == null) "Новый операнд" else "Изменить операнд").setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = editName.text.toString().trim()
                val percent = editPercent.text.toString().replace(',', '.').trim().toDoubleOrNull()
                if (name.isEmpty() || percent == null) {
                    Toast.makeText(ctx, "Заполните название и процент", Toast.LENGTH_SHORT).show(); return@setPositiveButton
                }
                val current = PreferencesHelper.readOperands(prefs).toMutableList()
                val updated = Operand(name, percent, spinner.selectedItemPosition, checkEnabled.isChecked)
                if (index >= 0) current[index] = updated else current.add(updated)
                PreferencesHelper.writeOperands(prefs, current)
                refreshOperandList(); updateRateCard(); updateSummary()
            }.setNegativeButton("Отмена", null).show()
    }

    private fun updateRateCard() {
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
        info.append(String.format(loc, "Месяц без отклонений: %,.0f ₽ начислено\n", monthGross))
        info.append(String.format(loc, "На руки (−%.0f%%): %,.0f ₽\n", p.ndfl * 100, PayCalc.net(p, monthGross)))
        binding.textRateInfo.text = info.toString()
    }

    private fun saveSettingsAsync() {
        PreferencesHelper.setSalary(prefs, binding.editSalary.text.toString().trim())
        PreferencesHelper.setShiftHours(prefs, binding.editShiftHours.text.toString().trim())
        PreferencesHelper.setNdfl(prefs, binding.editNdfl.text.toString().trim())
        // СОХРАНЯЕМ ФИО
        PreferencesHelper.setUserFio(prefs, binding.editFio.text.toString().trim())
        // СОХРАНЯЕМ ТАБЕЛЬНЫЙ НОМЕР
        PreferencesHelper.setUserTableNum(prefs, binding.editTabNum.text.toString().trim())

        viewLifecycleOwner.lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                db.recalculateAllDays(prefs)
            }
            updateRateCard()
            updateSummary()
            Toast.makeText(requireContext(), "Настройки сохранены", Toast.LENGTH_SHORT).show()
        }
    }


    private fun shiftMonth(delta: Int) {
        val d = LocalDate.of(year, month, 1).plusMonths(delta.toLong())
        year = d.year; month = d.monthValue; rebuild()
    }

    private fun autoFillYearAsync() {
        val currentYear = LocalDate.now().year
        viewLifecycleOwner.lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                db.autoFillYear(currentYear, holidays)
                db.recalculateAllDays(prefs)
            }
            Toast.makeText(requireContext(), "Календарь на $currentYear год заполнен", Toast.LENGTH_SHORT).show()
            rebuild()
        }
    }

    private fun fillMonthAsync() {
        viewLifecycleOwner.lifecycleScope.launch {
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

    private fun rebuild() {
        viewLifecycleOwner.lifecycleScope.launch {
            monthCalendar = withContext(Dispatchers.IO) { db.getMonthCalendar(year, month) }

            val first = LocalDate.of(year, month, 1)
            binding.textMonth.text = "${monthNames[month - 1]} $year"

            val cells = mutableListOf<CalendarCell>()
            repeat(first.dayOfWeek.value - 1) { cells.add(CalendarCell.Empty) }
            for (d in 1..first.lengthOfMonth()) {
                val date = first.withDayOfMonth(d)
                cells.add(CalendarCell.Day(date, dayState(date.toString())))
            }

            calendarAdapter.submitList(cells)
            updateSummary()
        }
    }

    private fun dayState(key: String): Int = when {
        (monthCalendar[key]?.second ?: 0) != 0 -> 2   // больничный/отпуск (включая старые kind = 2)
        monthCalendar[key]?.first == true -> 1         // рабочий
        else -> 0                                      // нерабочий/праздничный
    }




    private fun applyDayMark(key: String, state: Int) {
        viewLifecycleOwner.lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                when (state) {
                    0 -> { db.setWorkDay(key, true);  db.setDayKind(key, 0) }                    // нерабочий → рабочий
                    1 -> { db.setWorkDay(key, true);  db.setDayKind(key, 1); db.deleteDay(key) } // рабочий → больничный/отпуск
                    else -> { db.setWorkDay(key, false); db.setDayKind(key, 0) }                 // больничный/отпуск → нерабочий
                }
                db.recalculateAllDays(prefs)
            }
            rebuild()
        }
    }



    private fun updateSummary() {
        val loc = Locale.forLanguageTag("ru")
        val p = PayCalc.paramsFor(db, prefs, year, month)
        val shifts = db.workDaysInMonth(year, month)
        binding.textShifts.text = if (shifts > 0) String.format(loc, "Смен в месяце: %d · смена: %.2f ₽", shifts, PayCalc.dayOklad(p)) else String.format(loc, "Месяц не заполнен — используется %.0f смен по умолчанию", p.shiftsPerMonth)
        binding.textRates.text = String.format(loc, "Час нормы: %.2f ₽/ч · час переработки: %.2f ₽/ч", PayCalc.normHour(p), PayCalc.overHour(p))
        val gross = PayCalc.monthGross(p)
        binding.textMonthTotal.text = String.format(loc, "Месяц без переработок: %,.0f ₽ · на руки: %,.0f ₽", gross, PayCalc.net(p, gross))
    }
}