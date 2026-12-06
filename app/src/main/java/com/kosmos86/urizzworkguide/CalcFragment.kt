package com.kosmos86.urizzworkguide

import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.GridLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat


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
        view.findViewById<Button>(R.id.btn_add_work).setOnClickListener { addWorkDialog() }
        view.findViewById<Button>(R.id.btn_settings).setOnClickListener {
            parentFragmentManager.beginTransaction()
                .replace(R.id.fragment_container, SettingsFragment())
                .addToBackStack(null)
                .commit()
        }
        rebuild()
    }

    // Диалог добавления работы: категория ЮЛ/ФЛ/ПУ/ПР
    private fun addWorkDialog() {
        val ctx = requireContext()
        val pad = (16 * resources.displayMetrics.density).toInt()
        val categories = listOf("ЮЛ", "ФЛ", "ПУ", "ПР")

        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }

        fun addLabel(text: String) {
            box.addView(TextView(ctx).apply {
                this.text = text
                setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            })
        }

        fun addEdit(hint: String, inputType: Int): EditText =
            EditText(ctx).apply {
                this.hint = hint
                this.inputType = inputType
                setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                setHintTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                box.addView(
                    this,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = pad / 2 }
                )
            }

        addLabel("Категория")
        val catSpinner = Spinner(ctx).apply {
            adapter = ArrayAdapter(ctx, R.layout.item_spinner, categories).apply {
                setDropDownViewResource(R.layout.item_spinner_dropdown)
            }
            background = ContextCompat.getDrawable(ctx, R.drawable.bg_input)
            setPopupBackgroundDrawable(
                ColorDrawable(ContextCompat.getColor(ctx, R.color.bar_bg))
            )
            box.addView(
                this,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = pad / 2 }
            )
        }

        addLabel("Код работы")
        val editCode = addEdit("Например: 10 или 02.01", InputType.TYPE_CLASS_TEXT)

        addLabel("Название работы")
        val editName = addEdit("Что за работа", InputType.TYPE_CLASS_TEXT)

        addLabel("Нормо-часы за одну работу")
        val editHours = addEdit(
            "Например: 0,5",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        )

        addLabel("Инструкция (необязательно)")
        val editInstruction = addEdit("Порядок выполнения", InputType.TYPE_CLASS_TEXT)

        AlertDialog.Builder(ctx)
            .setTitle("Новая работа")
            .setView(box)
            .setPositiveButton("Добавить") { _, _ ->
                val catIndex = catSpinner.selectedItemPosition
                val raw = editCode.text.toString().trim()
                val name = editName.text.toString().trim()
                val hours = editHours.text.toString().replace(',', '.').trim().toDoubleOrNull()

                if (raw.isBlank() || name.isBlank() || hours == null || hours <= 0.0) {
                    Toast.makeText(
                        ctx, "Заполните код, название и нормо-часы (больше нуля)",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setPositiveButton
                }

                // Код собирается автоматически: префикс категории + введённый номер
                val code = "${categories[catIndex]}.$raw"

                val replaces = db.workIdByCode(code) != null
                db.upsertWorkByCode(
                    code = code,
                    name = name,
                    hours = hours,
                    isFavorite = false,
                    sortOrder = db.getAllWorks().maxOfOrNull { it.sortOrder }?.plus(1) ?: 0,
                    instruction = editInstruction.text.toString().trim()
                )
                Toast.makeText(
                    ctx,
                    if (replaces) "Работа с кодом $code обновлена"
                    else "Работа $code добавлена — она появится во вкладке «Внести»",
                    Toast.LENGTH_LONG
                ).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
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
        setTextColor(
            androidx.core.content.ContextCompat.getColor(
                context, R.color.text_secondary
            )
        )

    }


    private fun emptyCell() = View(requireContext()).apply { layoutParams = cellParams() }

    private fun dayCell(date: LocalDate) = TextView(requireContext()).apply {
        val key = date.toString()
        // Состояние дня: 0 — не рабочий, 1 — рабочий, 2 — больничный
        val state = when {
            db.getDayKind(key) == 1 -> 2
            db.isWorkDay(key) -> 1
            else -> 0
        }
        layoutParams = cellParams()
        gravity = Gravity.CENTER
        text = date.dayOfMonth.toString()
        textSize = 14f

        val accent = androidx.core.content.ContextCompat.getColor(context, R.color.accent)
        val tile = androidx.core.content.ContextCompat.getColor(context, R.color.tile_bg)
        val secondary = androidx.core.content.ContextCompat.getColor(context, R.color.text_secondary)
        val primary = androidx.core.content.ContextCompat.getColor(context, R.color.text_primary)
        val markedText = androidx.core.content.ContextCompat.getColor(context, R.color.absence_text)
        val sick = androidx.core.content.ContextCompat.getColor(context, R.color.absence)

        when (state) {
            2 -> { setBackgroundColor(sick); setTextColor(markedText); setTypeface(typeface, Typeface.BOLD) }
            1 -> { setBackgroundColor(accent); setTextColor(primary); setTypeface(typeface, Typeface.BOLD) }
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
