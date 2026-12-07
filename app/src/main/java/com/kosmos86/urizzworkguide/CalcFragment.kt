package com.kosmos86.urizzworkguide

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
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
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.fragment.app.Fragment
import com.google.android.material.color.MaterialColors
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

// Псевдонимы для R-классов, чтобы не было конфликтов
import androidx.appcompat.R as AppCompatR
import com.google.android.material.R as MaterialR

class CalcFragment : Fragment() {

    private lateinit var db: DbHelper
    private lateinit var prefs: SharedPreferences

    // Элементы календаря
    private lateinit var grid: GridLayout
    private lateinit var textMonth: TextView
    private lateinit var textShifts: TextView
    private lateinit var textRates: TextView
    private lateinit var textMonthTotal: TextView

    // Элементы настроек
    private lateinit var editSalary: EditText
    private lateinit var editShiftHours: EditText
    private lateinit var editNdfl: EditText
    private lateinit var textRateInfo: TextView

    private var year = LocalDate.now().year
    private var month = LocalDate.now().monthValue

    private val holidays = setOf(
        "01-01", "01-02", "01-03", "01-04", "01-05", "01-06", "01-07", "01-08",
        "02-23", "03-08", "05-01", "05-09", "06-12", "11-04"
    )

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_calc_settings, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        db = DbHelper(requireContext())
        prefs = requireActivity().getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)

        // 1. ИНИЦИАЛИЗАЦИЯ ЭЛЕМЕНТОВ
        grid = view.findViewById(R.id.calendar_grid)
        textMonth = view.findViewById(R.id.text_month)
        textShifts = view.findViewById(R.id.text_shifts)
        textRates = view.findViewById(R.id.text_rates)
        textMonthTotal = view.findViewById(R.id.text_month_total)

        editSalary = view.findViewById(R.id.edit_salary)
        editShiftHours = view.findViewById(R.id.edit_shift_hours)
        editNdfl = view.findViewById(R.id.edit_ndfl)
        textRateInfo = view.findViewById(R.id.text_rate_info)

        // Заполняем поля настройками из памяти
        editSalary.setText(prefs.getString(AppPrefs.KEY_SALARY, "28060"))
        editShiftHours.setText(prefs.getString(AppPrefs.KEY_SHIFT_HOURS, "8"))
        editNdfl.setText(prefs.getString(AppPrefs.KEY_NDFL, "13"))

        // 2. ОБРАБОТЧИКИ КНОПОК КАЛЕНДАРЯ
        view.findViewById<Button>(R.id.btn_prev_month).setOnClickListener { shiftMonth(-1) }
        view.findViewById<Button>(R.id.btn_next_month).setOnClickListener { shiftMonth(1) }
        view.findViewById<Button>(R.id.btn_fill).setOnClickListener { fillMonth() }
        view.findViewById<Button>(R.id.button_autofill_year).setOnClickListener { autoFillYear() }

        // 3. ОБРАБОТЧИКИ НАСТРОЕК
        view.findViewById<Button>(R.id.button_save).setOnClickListener { saveSettings() }
        view.findViewById<Button>(R.id.button_add_operand).setOnClickListener { operandDialog(null, -1) }
        view.findViewById<Button>(R.id.button_reset_formula).setOnClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle("Стандартная формула")
                .setMessage("Вернуть Премия 35% + РК 70% + Северные 50%? Свои операнды будут удалены.")
                .setPositiveButton("Вернуть") { _, _ ->
                    PayCalc.writeOperands(prefs, PayCalc.defaultOperands())
                    refreshOperandList()
                    updateRateCard()
                    updateSummary()
                }
                .setNegativeButton("Отмена", null)
                .show()
        }

        // 4. НАСТРОЙКА СПИННЕРОВ ТЕМЫ И ПАЛИТРЫ
        setupThemeSpinner(view)
        setupPaletteSpinner(view)

        refreshOperandList()
        updateRateCard()

        // 5. АВТОЗАПОЛНЕНИЕ И ОТРИСОВКА
        val today = LocalDate.now()
        if (year == today.year && month == today.monthValue && !db.hasCalendarDaysInMonth(year, month)) {
            fillMonth()
        } else {
            rebuild()
        }
    }

    // ==========================================
    // БЛОК ТЕМЫ И ПАЛИТРЫ
    // ==========================================

    private fun setupThemeSpinner(view: View) {
        val spinnerTheme = view.findViewById<Spinner>(R.id.spinner_theme)
        spinnerTheme.adapter = ArrayAdapter(
            requireContext(), R.layout.item_spinner,
            listOf("Как в системе", "Светлая", "Тёмная")
        ).apply { setDropDownViewResource(R.layout.item_spinner_dropdown) }

        spinnerTheme.setSelection(
            when (prefs.getString(AppPrefs.KEY_THEME, "system")) {
                "light" -> 1
                "dark" -> 2
                else -> 0
            }
        )

        spinnerTheme.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val value = when (pos) { 1 -> "light"; 2 -> "dark"; else -> "system" }
                if (value != prefs.getString(AppPrefs.KEY_THEME, "system")) {
                    prefs.edit().putString(AppPrefs.KEY_THEME, value).apply()
                    AppCompatDelegate.setDefaultNightMode(
                        when (value) {
                            "light" -> AppCompatDelegate.MODE_NIGHT_NO
                            "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                        }
                    )
                    requireActivity().recreate()
                }
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
    }

    private fun setupPaletteSpinner(view: View) {
        val spinnerPalette = view.findViewById<Spinner>(R.id.spinner_palette)
        val palettes = listOf("indigo", "ocean", "warm", "sage", "mono")
        val labels = listOf("Индиго (Синий)", "Океан (Бирюзовый)", "Теплая (Янтарная)", "Шалфей (Зеленый)", "Монохром (Строгий)")

        spinnerPalette.adapter = ArrayAdapter(
            requireContext(), R.layout.item_spinner, labels
        ).apply { setDropDownViewResource(R.layout.item_spinner_dropdown) }

        val currentPalette = prefs.getString(AppPrefs.KEY_PALETTE, "indigo")
        val currentIndex = palettes.indexOf(currentPalette).coerceAtLeast(0)
        spinnerPalette.setSelection(currentIndex)

        spinnerPalette.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val selectedPalette = palettes[pos]
                if (selectedPalette != prefs.getString(AppPrefs.KEY_PALETTE, "indigo")) {
                    prefs.edit().putString(AppPrefs.KEY_PALETTE, selectedPalette).apply()
                    requireActivity().recreate()
                }
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
    }

    // ==========================================
    // БЛОК НАСТРОЕК (ОКЛАД, НДФЛ, ОПЕРАНДЫ)
    // ==========================================

    private fun readDouble(edit: EditText, def: Double): Double =
        edit.text.toString().replace(',', '.').trim().toDoubleOrNull() ?: def

    private fun params(): PayCalc.Params = PayCalc.Params(
        salary = readDouble(editSalary, 28060.0),
        shiftsPerMonth = prefs.getString(AppPrefs.KEY_SHIFTS, "21")?.replace(',', '.')?.toDoubleOrNull() ?: 21.0,
        ndfl = readDouble(editNdfl, 13.0) / 100.0,
        shiftHours = readDouble(editShiftHours, 8.0),
        operands = PayCalc.readOperands(prefs)
    )

    // Вспомогательная функция для получения цвета из текущей темы
    private fun getThemeColor(attrId: Int): Int {
        return MaterialColors.getColor(requireView(), attrId, 0)
    }

    private fun refreshOperandList() {
        val container = view?.findViewById<LinearLayout>(R.id.list_operands) ?: return
        container.removeAllViews()
        val loc = Locale.forLanguageTag("ru")
        val ops = PayCalc.readOperands(prefs)

        // ИСПОЛЬЗУЕМ ПСЕВДОНИМ MaterialR
        val textColor = getThemeColor(MaterialR.attr.colorOnSurface)

        ops.forEachIndexed { index, op ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 12, 0, 12)
            }

            val label = TextView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                text = String.format(
                    loc, "%s — %.0f%% от %s%s",
                    op.name, op.percent, PayCalc.baseName(op.base),
                    if (op.enabled) "" else " (выкл)"
                )
                textSize = 15f
                setTextColor(textColor)
                setOnClickListener { operandDialog(op, index) }
            }
            row.addView(label)

            val del = Button(requireContext()).apply {
                text = "✕"
                minWidth = 0
                setPadding(24, 0, 24, 0)
                setOnClickListener {
                    AlertDialog.Builder(requireContext())
                        .setTitle("Удалить операнд")
                        .setMessage("Убрать «${op.name}» из формулы?")
                        .setPositiveButton("Удалить") { _, _ ->
                            val current = PayCalc.readOperands(prefs).toMutableList()
                            current.removeAt(index)
                            PayCalc.writeOperands(prefs, current)
                            refreshOperandList()
                            updateRateCard()
                            updateSummary()
                        }
                        .setNegativeButton("Отмена", null)
                        .show()
                }
            }
            row.addView(del)
            container.addView(row)
        }
    }

    private fun operandDialog(existing: Operand?, index: Int) {
        val ctx = requireContext()
        val pad = (16 * resources.displayMetrics.density).toInt()

        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }

        fun addLabel(text: String) {
            box.addView(TextView(ctx).apply { this.text = text })
        }

        addLabel("Название")
        val editName = EditText(ctx).apply { setText(existing?.name ?: "") }
        box.addView(editName)

        addLabel("Процент, %")
        val editPercent = EditText(ctx).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(if (existing != null) existing.percent.toString() else "")
        }
        box.addView(editPercent)

        addLabel("База расчёта")
        val spinner = Spinner(ctx).apply {
            adapter = ArrayAdapter(
                ctx, R.layout.item_spinner,
                listOf(0, 1, 2).map { PayCalc.baseName(it) }
            ).apply { setDropDownViewResource(R.layout.item_spinner_dropdown) }
            setSelection(existing?.base ?: 0)
            box.addView(
                this,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = pad / 2 }
            )
        }

        val checkEnabled = CheckBox(ctx).apply {
            text = "Включён в расчёт"
            isChecked = existing?.enabled ?: true
            box.addView(
                this,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = pad / 2 }
            )
        }

        AlertDialog.Builder(ctx)
            .setTitle(if (existing == null) "Новый операнд" else "Изменить операнд")
            .setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = editName.text.toString().trim()
                val percent = editPercent.text.toString().replace(',', '.').trim().toDoubleOrNull()
                if (name.isEmpty() || percent == null) {
                    Toast.makeText(ctx, "Заполните название и процент", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val current = PayCalc.readOperands(prefs).toMutableList()
                val updated = Operand(name, percent, spinner.selectedItemPosition, checkEnabled.isChecked)
                if (index >= 0) current[index] = updated else current.add(updated)
                PayCalc.writeOperands(prefs, current)
                refreshOperandList()
                updateRateCard()
                updateSummary()
            }
            .setNegativeButton("Отмена", null)
            .show()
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
        info.append(String.format(loc, "Час нормы (с премией и надбавками): %,.2f ₽/ч\n", PayCalc.normHour(p)))
        info.append(String.format(loc, "Час переработки (без премии): %,.2f ₽/ч\n", PayCalc.overHour(p)))
        info.append(String.format(loc, "Месяц без отклонений: %,.0f ₽ начислено", monthGross))
        textRateInfo.text = info.toString()
    }

    private fun saveSettings() {
        prefs.edit()
            .putString(AppPrefs.KEY_SALARY, editSalary.text.toString().trim())
            .putString(AppPrefs.KEY_SHIFT_HOURS, editShiftHours.text.toString().trim())
            .putString(AppPrefs.KEY_NDFL, editNdfl.text.toString().trim())
            .apply()
        updateRateCard()
        updateSummary()
        Toast.makeText(requireContext(), "Настройки сохранены", Toast.LENGTH_SHORT).show()
    }

    // ==========================================
    // БЛОК КАЛЕНДАРЯ
    // ==========================================

    private fun shiftMonth(delta: Int) {
        val d = LocalDate.of(year, month, 1).plusMonths(delta.toLong())
        year = d.year; month = d.monthValue
        rebuild()
    }

    private fun autoFillYear() {
        val currentYear = LocalDate.now().year
        db.autoFillYear(currentYear, holidays)
        Toast.makeText(requireContext(), "Календарь на $currentYear год заполнен", Toast.LENGTH_SHORT).show()
        rebuild()
    }

    private fun fillMonth() {
        val first = LocalDate.of(year, month, 1)
        for (d in 1..first.lengthOfMonth()) {
            val date = first.withDayOfMonth(d)
            val weekend = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
            val holiday = holidays.contains(String.format(Locale.US, "%02d-%02d", month, d))
            db.setWorkDay(date.toString(), !(weekend || holiday))
        }
        rebuild()
    }

    private fun rebuild() {
        val ru = Locale.forLanguageTag("ru")
        grid.removeAllViews()

        val first = LocalDate.of(year, month, 1)
        textMonth.text = first.month.getDisplayName(
            java.time.format.TextStyle.FULL, ru
        ).replaceFirstChar { it.uppercase(ru) } + " $year"

        listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс").forEach { grid.addView(headerCell(it)) }

        repeat(first.dayOfWeek.value - 1) { grid.addView(emptyCell()) }

        for (d in 1..first.lengthOfMonth()) grid.addView(dayCell(first.withDayOfMonth(d)))

        updateSummary()
    }

    private fun cellParams(): GridLayout.LayoutParams {
        val lp = GridLayout.LayoutParams()
        lp.width = 0
        lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
        lp.height = (46 * resources.displayMetrics.density).toInt()
        val m = (2 * resources.displayMetrics.density).toInt()
        lp.setMargins(m, m, m, m)
        return lp
    }

    private fun headerCell(text: String) = TextView(requireContext()).apply {
        layoutParams = cellParams()
        gravity = Gravity.CENTER
        this.text = text
        textSize = 12f
        setTypeface(typeface, Typeface.BOLD)
        // ИСПОЛЬЗУЕМ ПСЕВДОНИМ MaterialR
        setTextColor(getThemeColor(MaterialR.attr.colorOnSurfaceVariant))
    }

    private fun emptyCell() = View(requireContext()).apply { layoutParams = cellParams() }

    private fun dayState(key: String): Int = when {
        db.getDayKind(key) == 1 -> 2
        db.isWorkDay(key) -> 1
        else -> 0
    }

    private fun dayCell(date: LocalDate) = TextView(requireContext()).apply {
        val key = date.toString()
        val state = dayState(key)
        layoutParams = cellParams()
        gravity = Gravity.CENTER
        text = date.dayOfMonth.toString()
        textSize = 14f

        // ИСПОЛЬЗУЕМ ПСЕВДОНИМЫ AppCompatR и MaterialR
        val accent = getThemeColor(AppCompatR.attr.colorPrimary)
        val accentText = getThemeColor(MaterialR.attr.colorOnPrimary)
        val textSecondary = getThemeColor(MaterialR.attr.colorOnSurfaceVariant)

        // Статичные цвета
        val tile = context.getColor(R.color.tile_bg)
        val markedText = context.getColor(R.color.absence_text)
        val sick = context.getColor(R.color.absence)

        when (state) {
            2 -> { setBackgroundColor(sick); setTextColor(markedText); setTypeface(typeface, Typeface.BOLD) }
            1 -> { setBackgroundColor(accent); setTextColor(accentText); setTypeface(typeface, Typeface.BOLD) }
            else -> { setBackgroundColor(tile); setTextColor(textSecondary) }
        }

        setOnClickListener {
            when (state) {
                0 -> { db.setWorkDay(key, true); db.setDayKind(key, 0) }
                1 -> { db.setWorkDay(key, true); db.setDayKind(key, 1) }
                else -> { db.setWorkDay(key, false); db.setDayKind(key, 0) }
            }
            rebuild()
        }
    }

    private fun updateSummary() {
        val loc = Locale.forLanguageTag("ru")
        val p = PayCalc.paramsFor(db, prefs, year, month)
        val shifts = db.workDaysInMonth(year, month)

        if (shifts > 0) {
            textShifts.text = String.format(loc, "Смен в месяце: %d · смена: %.2f ₽", shifts, PayCalc.dayOklad(p))
        } else {
            textShifts.text = String.format(loc, "Месяц не заполнен — используется %.0f смен по умолчанию", p.shiftsPerMonth)
        }

        textRates.text = String.format(loc, "Час нормы: %.2f ₽/ч · час переработки: %.2f ₽/ч", PayCalc.normHour(p), PayCalc.overHour(p))

        val gross = PayCalc.monthGross(p)
        textMonthTotal.text = String.format(loc, "Месяц без переработок: %,.0f ₽ · на руки: %,.0f ₽", gross, PayCalc.net(p, gross))
    }
}