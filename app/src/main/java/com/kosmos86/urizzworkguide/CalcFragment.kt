package com.kosmos86.urizzworkguide

import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.GridLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

class CalcFragment : Fragment() {

    private lateinit var db: DbHelper
    private lateinit var prefs: android.content.SharedPreferences

    private lateinit var grid: GridLayout
    private lateinit var textMonth: TextView
    private lateinit var textShifts: TextView
    private lateinit var textRates: TextView
    private lateinit var textMonthTotal: TextView

    private var year = LocalDate.now().year
    private var month = LocalDate.now().monthValue

    // Официальные праздники РФ (мм-дд). Переносы правятся тапом по дню.
    private val holidays = setOf(
        "01-01", "01-02", "01-03", "01-04", "01-05", "01-06", "01-07", "01-08",
        "02-23", "03-08", "05-01", "05-09", "06-12", "11-04"
    )

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_calc, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = DbHelper(requireContext())
        prefs = requireActivity()
            .getSharedPreferences(SettingsFragment.PREFS_NAME, Context.MODE_PRIVATE)

        grid = view.findViewById(R.id.calendar_grid)
        textMonth = view.findViewById(R.id.text_month)
        textShifts = view.findViewById(R.id.text_shifts)
        textRates = view.findViewById(R.id.text_rates)
        textMonthTotal = view.findViewById(R.id.text_month_total)

        view.findViewById<Button>(R.id.btn_prev_month).setOnClickListener { shiftMonth(-1) }
        view.findViewById<Button>(R.id.btn_next_month).setOnClickListener { shiftMonth(1) }
        view.findViewById<Button>(R.id.btn_fill).setOnClickListener { fillMonth() }

        setupThemeSpinner(view)

        // Настройки расчётов и формулы встроены под календарём
        if (childFragmentManager.findFragmentById(R.id.settings_container) == null) {
            childFragmentManager.beginTransaction()
                .replace(R.id.settings_container, SettingsFragment())
                .commit()
        }

        rebuild()
    }

    // Тема — самый первый элемент экрана: как в системе / светлая / тёмная.
    // Пересоздаём активити, чтобы палитра применилась сразу
    private fun setupThemeSpinner(view: View) {
        val spinnerTheme = view.findViewById<Spinner>(R.id.spinner_theme)
        spinnerTheme.adapter = ArrayAdapter(
            requireContext(), R.layout.item_spinner,
            listOf("Как в системе", "Светлая", "Тёмная")
        ).apply { setDropDownViewResource(R.layout.item_spinner_dropdown) }
        spinnerTheme.setSelection(
            when (prefs.getString(SettingsFragment.KEY_THEME, "system")) {
                "light" -> 1
                "dark" -> 2
                else -> 0
            }
        )
        spinnerTheme.onItemSelectedListener =
            object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long
                ) {
                    val value = when (pos) { 1 -> "light"; 2 -> "dark"; else -> "system" }
                    if (value != prefs.getString(SettingsFragment.KEY_THEME, "system")) {
                        prefs.edit().putString(SettingsFragment.KEY_THEME, value).apply()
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

    private fun color(id: Int) = ContextCompat.getColor(requireContext(), id)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    // Сводка пересчитывается, когда встроенные настройки что-то изменили
    fun refreshSummary() {
        if (view != null) updateSummary()
    }

    private fun shiftMonth(delta: Int) {
        val d = LocalDate.of(year, month, 1).plusMonths(delta.toLong())
        year = d.year; month = d.monthValue
        rebuild()
    }

    // Пн–Пт рабочие, Сб/Вс и праздники — выходные
    private fun fillMonth() {
        val first = LocalDate.of(year, month, 1)
        for (d in 1..first.lengthOfMonth()) {
            val date = first.withDayOfMonth(d)
            val weekend = date.dayOfWeek == DayOfWeek.SATURDAY ||
                    date.dayOfWeek == DayOfWeek.SUNDAY
            val holiday = holidays.contains(
                String.format(Locale.US, "%02d-%02d", month, d))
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
        lp.height = dp(46)
        val m = dp(2)
        lp.setMargins(m, m, m, m)
        return lp
    }

    private fun headerCell(text: String) = TextView(requireContext()).apply {
        layoutParams = cellParams()
        gravity = Gravity.CENTER
        this.text = text
        textSize = 12f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(color(R.color.text_secondary))
    }

    private fun emptyCell() = View(requireContext()).apply { layoutParams = cellParams() }

    // Состояние дня: 0 — не рабочий, 1 — рабочий, 2 — больничный.
    // Цвет фона и текста берём из одних токенов, чтобы легенда и календарь не расходились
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

        val accent = color(R.color.accent)
        val tile = color(R.color.tile_bg)
        val secondary = color(R.color.text_secondary)
        val accentText = color(R.color.accent_text) // <-- ДОБАВИТЬ ЭТО
        val markedText = color(R.color.absence_text)
        val sick = color(R.color.absence)

        when (state) {
            2 -> { setBackgroundColor(sick); setTextColor(markedText); setTypeface(typeface, Typeface.BOLD) }
            // ИСПОЛЬЗУЕМ accentText ВМЕСТО primary
            1 -> { setBackgroundColor(accent); setTextColor(accentText); setTypeface(typeface, Typeface.BOLD) }
            else -> { setBackgroundColor(tile); setTextColor(secondary) }
        }

        // Тап — переход к следующему состоянию по кругу:
        // не рабочий → рабочий → больничный → не рабочий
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
            textShifts.text = String.format(
                loc, "Смен в месяце: %d · смена: %.2f ₽",
                shifts, PayCalc.dayOklad(p)
            )
        } else {
            textShifts.text = String.format(
                loc, "Месяц не заполнен — используется %.0f смен по умолчанию",
                p.shiftsPerMonth
            )
        }

        textRates.text = String.format(
            loc, "Час нормы: %.2f ₽/ч · час переработки: %.2f ₽/ч",
            PayCalc.normHour(p), PayCalc.overHour(p)
        )

        val gross = PayCalc.monthGross(p)
        textMonthTotal.text = String.format(
            loc, "Месяц без переработок: %,.0f ₽ · на руки: %,.0f ₽",
            gross, PayCalc.net(p, gross)
        )
    }
}
