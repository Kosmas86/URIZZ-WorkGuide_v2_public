package com.kosmos86.urizzworkguide

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class EntryFragment : Fragment(), WorkAdapter.Listener {

    private lateinit var db: DbHelper
    private lateinit var adapter: WorkAdapter

    private lateinit var textDate: TextView
    private lateinit var textNorm: TextView
    private lateinit var textOvertime: TextView
    private lateinit var textDayBalance: TextView
    private lateinit var textTotalHours: TextView

    private val dateIso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val dateRu = SimpleDateFormat("d MMMM yyyy", Locale.forLanguageTag("ru"))

    private var selectedDate: String = dateIso.format(Calendar.getInstance().time)
    private var groupFilter = 0
    private val quantities = mutableMapOf<Long, Double>()
    private val comments = mutableMapOf<Long, String>()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_entry, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = DbHelper(requireContext())

        textDate = view.findViewById(R.id.text_date)
        textTotalHours = view.findViewById(R.id.text_total_hours)
        textNorm = view.findViewById(R.id.text_norm)
        textOvertime = view.findViewById(R.id.text_overtime)
        textDayBalance = view.findViewById(R.id.text_day_balance)

        val recycler = view.findViewById<RecyclerView>(R.id.recycler_works)
        adapter = WorkAdapter(this)
        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.adapter = adapter

        setupGroupSpinner(view)

        // Восстановление после поворота
        savedInstanceState?.let { s ->
            s.getString("sel_date")?.let { selectedDate = it }
            groupFilter = s.getInt("group_filter", groupFilter)
            val qtyIds = s.getLongArray("qty_ids") ?: LongArray(0)
            val qtyVals = s.getDoubleArray("qty_vals") ?: DoubleArray(0)
            qtyIds.forEachIndexed { i, id -> if (i < qtyVals.size) quantities[id] = qtyVals[i] }
            val comIds = s.getLongArray("com_ids") ?: LongArray(0)
            val comVals = s.getStringArrayList("com_vals") ?: ArrayList()
            comIds.forEachIndexed { i, id -> if (i < comVals.size) comments[id] = comVals[i] }
        }

        // Вешаем обработчики ТОЛЬКО ОДИН РАЗ (удален дубль)
        view.findViewById<Button>(R.id.button_pick_date).setOnClickListener { pickDate() }
        view.findViewById<Button>(R.id.button_save_day).setOnClickListener { saveDay() }

        // Приоритет явной даты из аргументов (из Истории)
        arguments?.getString("edit_date")?.let { selectedDate = it }

        loadDay()
        rebuild()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("sel_date", selectedDate)
        outState.putInt("group_filter", groupFilter)
        outState.putLongArray("qty_ids", quantities.keys.toLongArray())
        outState.putDoubleArray("qty_vals", quantities.values.toDoubleArray())
        outState.putLongArray("com_ids", comments.keys.toLongArray())
        outState.putStringArrayList("com_vals", ArrayList(comments.values))
    }


    private fun setupGroupSpinner(view: View) {
        val spinner = view.findViewById<Spinner>(R.id.spinner_group)
        val adapter = ArrayAdapter(
            requireContext(),
            R.layout.item_spinner,
            listOf("Все работы", "Юридические лица", "Физические лица",
                "Производственный участок", "Прочее", "Избранное")
        )
        adapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        spinner.adapter = adapter

        // 1. Читаем сохраненный фильтр из памяти при запуске (по умолчанию 0 - "Все работы")
        groupFilter = settingsPrefs().getInt(AppPrefs.KEY_ENTRY_GROUP_FILTER, 0)

        // 2. Восстанавливаем позицию спиннера до привязки слушателя,
        // чтобы не было лишнего вызова rebuild() при старте
        spinner.setSelection(if (groupFilter in 0..5) groupFilter else 0)

        // 3. Слушатель выбора: сохраняем новый выбор в память и перестраиваем список
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                groupFilter = pos

                // Сохраняем выбор в SharedPreferences
                settingsPrefs().edit().putInt(AppPrefs.KEY_ENTRY_GROUP_FILTER, pos).apply()

                rebuild()
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
    }


    private fun pickDate() {
        val cal = Calendar.getInstance()
        cal.time = dateIso.parse(selectedDate) ?: return
        DatePickerDialog(requireContext(), { _, y, m, d ->
            cal.set(y, m, d)
            selectedDate = dateIso.format(cal.time)
            loadDay()
            rebuild()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun loadDay() {
        quantities.clear()
        quantities.putAll(db.getDayQuantities(selectedDate))
        comments.clear()
        comments.putAll(db.getDayComments(selectedDate))
        updateDateLabel()
    }

    private fun updateDateLabel() {
        val today = dateIso.format(Calendar.getInstance().time)
        val label = dateRu.format(dateIso.parse(selectedDate)!!)
        textDate.text = if (selectedDate == today) "Сегодня, $label" else label
    }

    private fun groupName(code: String): String = when {
        code.startsWith("ЮЛ") -> "Юридические лица"
        code.startsWith("ФЛ") -> "Физические лица"
        code.startsWith("ПУ") -> "Производственный участок"
        else -> "Прочее"
    }

    private fun settingsPrefs() =
        requireActivity().getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)

    private fun pay(): PayCalc.Params {
        val d = dateIso.parse(selectedDate)!!
        val cal = Calendar.getInstance().apply { time = d }
        return PayCalc.paramsFor(
            db, settingsPrefs(),
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1
        )
    }

    private fun totalHours(): Double {
        var total = 0.0
        db.getAllWorks().forEach { work ->
            total += work.hours * (quantities[work.id] ?: 0.0)
        }
        return total
    }

    // Единое место сборки строки списка — раньше дублировалось в трёх местах rebuild
    private fun rowFor(work: Work) = Row.WorkRow(
        work = work,
        qty = quantities[work.id] ?: 0.0,
        comment = comments[work.id] ?: ""
    )

    private fun rebuild() {
        val all = db.getAllWorks()
        var filtered = when (groupFilter) {
            1 -> all.filter { it.code.startsWith("ЮЛ") }
            2 -> all.filter { it.code.startsWith("ФЛ") }
            3 -> all.filter { it.code.startsWith("ПУ") }
            4 -> all.filter {
                !it.code.startsWith("ЮЛ") && !it.code.startsWith("ФЛ") &&
                        !it.code.startsWith("ПУ")
            }
            5 -> all.filter { it.isFavorite }
            else -> all
        }


        val rows = mutableListOf<Row>()

        // В категории «Избранное» без отметок подсказываем, как её наполнить
        if (groupFilter == 5 && filtered.isEmpty()) {
            rows.add(Row.Header("НЕТ ИЗБРАННЫХ"))
            // Работы не показываем — подсказку добавит адаптер через пустой блок ниже
        }

        val showFavoritesBlock = groupFilter == 0

        if (showFavoritesBlock) {
            val favorites = filtered.filter { it.isFavorite }
            if (favorites.isNotEmpty()) {
                rows.add(Row.Header("★ ИЗБРАННЫЕ"))
                favorites.forEach { rows.add(rowFor(it)) }
            }
        }

        val rest = if (showFavoritesBlock) filtered.filterNot { it.isFavorite } else filtered

        val order = listOf(
            "Юридические лица", "Физические лица",
            "Производственный участок", "Прочее"
        )
        val groups = rest.groupBy { groupName(it.code) }
        order.forEach { group ->
            groups[group]?.forEach { rows.add(rowFor(it)) }
        }

        // Последняя строка списка — добавление работы
        rows.add(Row.AddWork)

        adapter.submit(rows)
        view?.findViewById<TextView>(R.id.text_empty)?.visibility =
            if (rows.isEmpty()) View.VISIBLE else View.GONE
        updateTotals()
    }

    // На экране внесения показываем только часы: норма, переработка, баланс дня
    private fun updateTotals() {
        val loc = Locale.forLanguageTag("ru")
        val p = pay()
        val total = totalHours()

        val inNorm = minOf(total, p.shiftHours)
        val over = (total - p.shiftHours).coerceAtLeast(0.0)
        val deficit = (p.shiftHours - total).coerceAtLeast(0.0)

        textTotalHours.text = String.format(loc, "Часы: %.2f", total)

        textNorm.text = if (deficit > 0) {
            String.format(loc, "Норма: %.2f ч (недобор %.2f ч)", inNorm, deficit)
        } else {
            String.format(loc, "Норма: %.2f ч", inNorm)
        }
        textNorm.setTextColor(
            if (deficit > 0) color(R.color.danger) else color(R.color.accent)
        )


        textOvertime.text = if (over > 0) {
            String.format(loc, "Переработка: %.2f ч", over)
        } else {
            "Переработка: нет"
        }
        val accent = color(R.color.accent)
        val danger = color(R.color.danger)
        val secondary = color(R.color.text_secondary)
        textOvertime.setTextColor(if (over > 0) accent else secondary)

        // Баланс дня в часах: переработка плюс, недобор минус
        val balance = over - deficit
        textDayBalance.text = String.format(
            loc, "Итог дня: %s%.2f ч",
            if (balance >= 0) "+" else "−", kotlin.math.abs(balance)
        )
        textDayBalance.setTextColor(
            when {
                balance > 0 -> accent
                balance < 0 -> danger
                else -> secondary
            }
        )
    }

    private fun color(id: Int) = ContextCompat.getColor(requireContext(), id)

    override fun onQtyClicked(workId: Long, delta: Int) {
        val newValue = ((quantities[workId] ?: 0.0) + delta).coerceAtLeast(0.0)
        quantities[workId] = newValue
        rebuild()
    }

    override fun onFavoriteClicked(workId: Long) {
        val work = db.getAllWorks().firstOrNull { it.id == workId } ?: return
        db.setFavorite(workId, !work.isFavorite)
        rebuild()
    }

    override fun onInfoClicked(workId: Long) {
        val intent = Intent(requireContext(), WorkInfoActivity::class.java)
        intent.putExtra(WorkInfoActivity.EXTRA_WORK_ID, workId)
        startActivity(intent)
    }

    override fun onCommentClicked(workId: Long) {
        val work = db.getAllWorks().firstOrNull { it.id == workId } ?: return
        val input = EditText(requireContext())
        input.setText(comments[workId] ?: "")
        input.hint = "Например: акт не подписан, вернуться завтра"

        AlertDialog.Builder(requireContext())
            .setTitle("${work.code} — комментарий")
            .setView(input)
            .setPositiveButton("Сохранить") { _, _ ->
                comments[workId] = input.text.toString().trim()
                rebuild()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    override fun onAddWorkClicked() {
        addWorkDialog()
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
                    else "Работа $code добавлена — она в конце своей группы",
                    Toast.LENGTH_LONG
                ).show()
                rebuild()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun saveDay() {
        val hasAny = quantities.values.any { it > 0.0 }
        if (!hasAny) {
            Toast.makeText(requireContext(), "Отметьте хотя бы одну работу", Toast.LENGTH_SHORT).show()
            return
        }

        val p = pay()
        val hours = totalHours()

        db.saveDay(
            date = selectedDate,
            status = "",
            note = "",
            quantities = quantities,
            comments = comments,
            totalHours = hours,
            earnings = PayCalc.dayGross(p, hours),
            overtimeHours = (hours - p.shiftHours).coerceAtLeast(0.0)
        )

        Toast.makeText(requireContext(), "День сохранён", Toast.LENGTH_SHORT).show()
    }
}
