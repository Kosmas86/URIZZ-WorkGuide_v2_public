package com.kosmos86.urizzworkguide

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.kosmos86.urizzworkguide.databinding.DialogAddWorkBinding
import com.kosmos86.urizzworkguide.databinding.FragmentEntryBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.Locale

class EntryFragment : Fragment(), WorkAdapter.Listener {

    private var _binding: FragmentEntryBinding? = null
    private val binding get() = _binding!!

    private lateinit var db: DbHelper
    private lateinit var adapter: WorkAdapter

    // Кэш списка работ: обновляется в фоне, тапы по «+»/«−» БД не трогают
    private var allWorks: List<Work> = emptyList()

    private var selectedDate: String = LocalDate.now().toString()
    private var groupFilter = 0
    private val quantities = mutableMapOf<Long, Double>()
    private val comments = mutableMapOf<Long, String>()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentEntryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = DbHelper.get(requireContext())

        adapter = WorkAdapter(this)
        binding.recyclerWorks.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerWorks.adapter = adapter

        setupGroupSpinner()

        savedInstanceState?.let { s ->
            s.getString("sel_date")?.let { selectedDate = it }
            groupFilter = s.getInt("group_filter", groupFilter)
            val qtyIds = s.getLongArray("qty_ids") ?: LongArray(0)
            val qtyVals = s.getDoubleArray("qty_vals") ?: DoubleArray(0)
            // При восстановлении приводим к целому
            qtyIds.forEachIndexed { i, id -> if (i < qtyVals.size) quantities[id] = qtyVals[i].toInt().toDouble() }
            val comIds = s.getLongArray("com_ids") ?: LongArray(0)
            val comVals = s.getStringArrayList("com_vals") ?: ArrayList()
            comIds.forEachIndexed { i, id -> if (i < comVals.size) comments[id] = comVals[i] }
        }

        binding.buttonPickDate.setOnClickListener { pickDate() }
        binding.buttonSaveDay.setOnClickListener { saveDay() }
        arguments?.getString("edit_date")?.let { selectedDate = it }

        loadDay()
        refreshWorksAndRebuild()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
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

    // Загружает список работ в фоне и перерисовывает список
    private fun refreshWorksAndRebuild() {
        viewLifecycleOwner.lifecycleScope.launch {
            allWorks = withContext(Dispatchers.IO) { db.getAllWorks() }
            rebuild()
        }
    }

    private fun setupGroupSpinner() {
        val adapter = ArrayAdapter(
            requireContext(), R.layout.item_spinner,
            listOf("Все работы", "Юридические лица", "Физические лица", "Производственный участок", "Прочее", "Избранное")
        )
        adapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        binding.spinnerGroup.adapter = adapter

        groupFilter = PreferencesHelper.getEntryGroupFilter(settingsPrefs())
        binding.spinnerGroup.setSelection(if (groupFilter in 0..5) groupFilter else 0)

        binding.spinnerGroup.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                groupFilter = pos
                PreferencesHelper.setEntryGroupFilter(settingsPrefs(), pos)
                rebuild()
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
    }

    private fun pickDate() {
        val current = Fmt.parse(selectedDate) ?: LocalDate.now()
        DatePickerDialog(requireContext(), { _, y, m, d ->
            selectedDate = LocalDate.of(y, m + 1, d).toString()
            loadDay()
            rebuild()
        }, current.year, current.monthValue - 1, current.dayOfMonth).show()
    }

    private fun loadDay() {
        quantities.clear()
        // При загрузке из БД приводим к целому (на случай старых дробных данных)
        quantities.putAll(db.getDayQuantities(selectedDate).mapValues { it.value.toInt().toDouble() })
        comments.clear()
        comments.putAll(db.getDayComments(selectedDate))
        updateDateLabel()
        updateDayLock()
    }

    private fun updateDayLock() {
        val kind = db.getDayKind(selectedDate)
        val message = when {
            kind != 0 -> "День отмечен больничным или отпуском — сначала отметьте его рабочим в календаре настроек"
            !db.isWorkDay(selectedDate) -> "День отмечен выходным или праздничным — сначала отметьте его рабочим в календаре настроек"
            else -> null
        }

        if (message != null) {
            binding.textLockedDay.text = message
            binding.textLockedDay.visibility = View.VISIBLE
            binding.spinnerGroup.visibility = View.GONE
            binding.recyclerWorks.visibility = View.GONE
            binding.buttonSaveDay.visibility = View.GONE
        } else {
            binding.textLockedDay.visibility = View.GONE
            binding.spinnerGroup.visibility = View.VISIBLE
            binding.recyclerWorks.visibility = View.VISIBLE
            binding.buttonSaveDay.visibility = View.VISIBLE
        }
    }

    private fun updateDateLabel() {
        val today = LocalDate.now().toString()
        var label = Fmt.dateRuLong(selectedDate)
        if (db.getDayKind(selectedDate) != 0) label += " · больничный/отпуск"
        binding.textDate.text = if (selectedDate == today) "Сегодня, $label" else label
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
        val d = Fmt.parse(selectedDate) ?: LocalDate.now()
        return PayCalc.paramsFor(db, settingsPrefs(), d.year, d.monthValue)
    }

    private fun totalHours(): Double {
        var total = 0.0
        allWorks.forEach { work ->
            total += work.hours * (quantities[work.id] ?: 0.0)
        }
        return total
    }

    private fun rowFor(work: Work) = Row.WorkRow(
        work = work,
        qty = quantities[work.id] ?: 0.0,
        comment = comments[work.id] ?: ""
    )

    private fun rebuild() {
        val all = allWorks
        var filtered = when (groupFilter) {
            1 -> all.filter { it.code.startsWith("ЮЛ") }
            2 -> all.filter { it.code.startsWith("ФЛ") }
            3 -> all.filter { it.code.startsWith("ПУ") }
            4 -> all.filter {
                !it.code.startsWith("ЮЛ") && !it.code.startsWith("ФЛ") && !it.code.startsWith("ПУ")
            }
            5 -> all.filter { it.isFavorite }
            else -> all
        }

        val rows = mutableListOf<Row>()
        if (groupFilter == 5 && filtered.isEmpty()) rows.add(Row.Header("НЕТ ИЗБРАННЫХ"))

        val showFavoritesBlock = groupFilter == 0
        if (showFavoritesBlock) {
            val favorites = filtered.filter { it.isFavorite }
            if (favorites.isNotEmpty()) {
                rows.add(Row.Header("★ ИЗБРАННЫЕ"))
                favorites.forEach { rows.add(rowFor(it)) }
            }
        }
        val rest = if (showFavoritesBlock) filtered.filterNot { it.isFavorite } else filtered
        val order = listOf("Юридические лица", "Физические лица", "Производственный участок", "Прочее")
        val groups = rest.groupBy { groupName(it.code) }
        order.forEach { group -> groups[group]?.forEach { rows.add(rowFor(it)) } }

        rows.add(Row.AddWork)
        rows.add(Row.EditWork)

        adapter.submitList(rows)
        binding.textEmpty.visibility = if (rows.size <= 2) View.VISIBLE else View.GONE
        updateTotals()
    }

    private fun updateTotals() {
        val loc = Locale.forLanguageTag("ru")
        val p = pay()
        val total = totalHours()
        val inNorm = minOf(total, p.shiftHours)
        val over = (total - p.shiftHours).coerceAtLeast(0.0)
        val deficit = (p.shiftHours - total).coerceAtLeast(0.0)

        binding.textTotalHours.text = String.format(loc, "Часы: %.2f", total)
        binding.textNorm.text = if (deficit > 0) String.format(loc, "Норма: %.2f ч (недобор %.2f ч)", inNorm, deficit) else String.format(loc, "Норма: %.2f ч", inNorm)
        binding.textNorm.setTextColor(if (deficit > 0) color(R.color.danger) else color(R.color.accent))

        binding.textOvertime.text = if (over > 0) String.format(loc, "Переработка: %.2f ч", over) else "Переработка: нет"
        val accent = color(R.color.accent); val danger = color(R.color.danger); val secondary = color(R.color.text_secondary)
        binding.textOvertime.setTextColor(if (over > 0) accent else secondary)

        val balance = over - deficit
        binding.textDayBalance.text = String.format(loc, "Итог дня: %s%.2f ч", if (balance >= 0) "+" else "−", kotlin.math.abs(balance))
        binding.textDayBalance.setTextColor(when { balance > 0 -> accent; balance < 0 -> danger; else -> secondary })
    }

    private fun color(id: Int) = ContextCompat.getColor(requireContext(), id)

    // +1 / −1 — работаем с целыми
    override fun onQtyClicked(workId: Long, delta: Int) {
        quantities[workId] = ((quantities[workId] ?: 0.0).toInt() + delta).coerceAtLeast(0).toDouble()
        rebuild()
    }

    // ==========================================
    // ТАП ПО ЧИСЛУ — ДИАЛОГ ВВОДА ЦЕЛОГО КОЛИЧЕСТВА
    // ==========================================
    override fun onQtyEditClicked(workId: Long) {
        val work = allWorks.firstOrNull { it.id == workId } ?: return
        val currentQty = quantities[workId] ?: 0.0

        val ctx = requireContext()
        val input = EditText(ctx).apply {
            // Только целые числа: TYPE_CLASS_NUMBER без TYPE_NUMBER_FLAG_DECIMAL
            // Клавиатура покажет только цифры, без точки и запятой.
            inputType = InputType.TYPE_CLASS_NUMBER
            // Показываем текущее значение как целое
            setText(currentQty.toInt().toString())
            hint = "Количество"
            selectAll() // сразу выделяем, чтобы удобно было перезаписать
        }

        AlertDialog.Builder(ctx)
            .setTitle("${work.code} — ${work.name}")
            .setMessage("Введите количество выполненных работ (целое число)")
            .setView(input)
            .setPositiveButton("Сохранить") { _, _ ->
                val text = input.text.toString().trim()
                // toIntOrNull — точка/запятая не пройдут, вернёт null
                val newQty = text.toIntOrNull()
                if (newQty == null || newQty < 0) {
                    Toast.makeText(ctx, "Введите целое число (0 или больше)", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                // Храним как Double, но значение всегда целое
                quantities[workId] = newQty.toDouble()
                rebuild()
            }
            .setNeutralButton("Сбросить") { _, _ ->
                quantities[workId] = 0.0
                rebuild()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    override fun onFavoriteClicked(workId: Long) {
        val work = allWorks.firstOrNull { it.id == workId } ?: return
        db.setFavorite(workId, !work.isFavorite)
        // Изменился признак в БД — обновляем кэш, а не только список
        refreshWorksAndRebuild()
    }

    override fun onInfoClicked(workId: Long) {
        startActivity(Intent(requireContext(), WorkInfoActivity::class.java).putExtra(WorkInfoActivity.EXTRA_WORK_ID, workId))
    }

    override fun onCommentClicked(workId: Long) {
        val work = allWorks.firstOrNull { it.id == workId } ?: return
        val input = EditText(requireContext()).apply { setText(comments[workId] ?: ""); hint = "Например: акт не подписан" }
        AlertDialog.Builder(requireContext()).setTitle("${work.code} — комментарий").setView(input)
            .setPositiveButton("Сохранить") { _, _ -> comments[workId] = input.text.toString().trim(); rebuild() }
            .setNegativeButton("Отмена", null).show()
    }

    override fun onAddWorkClicked() { addWorkDialog() }

    // ==========================================
    // РЕДАКТИРОВАНИЕ ТИПОВОЙ РАБОТЫ
    // ==========================================
    override fun onEditWorkClicked() {
        if (allWorks.isEmpty()) {
            Toast.makeText(requireContext(), "Нет работ для редактирования", Toast.LENGTH_SHORT).show()
            return
        }

        val names = allWorks.map { "${it.code} — ${it.name}" }.toTypedArray()

        AlertDialog.Builder(requireContext())
            .setTitle("Выберите работу")
            .setItems(names) { _, which ->
                editWorkDialog(allWorks[which])
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun editWorkDialog(work: Work) {
        val ctx = requireContext()
        val categories = listOf("ЮЛ", "ФЛ", "ПУ", "ПР")
        val dialogBinding = DialogAddWorkBinding.inflate(LayoutInflater.from(ctx))

        // Блокируем код и категорию, чтобы не сломать привязку в уже сохранённых днях
        dialogBinding.dialogCategorySpinner.isEnabled = false
        dialogBinding.dialogCodeInput.isEnabled = false

        dialogBinding.dialogNameInput.setText(work.name)
        dialogBinding.dialogHoursInput.setText(work.hours.toString())
        dialogBinding.dialogInstructionInput.setText(db.getInstruction(work.id) ?: "")

        val catIndex = categories.indexOf(work.code.substringBefore("."))
        if (catIndex >= 0) {
            dialogBinding.dialogCategorySpinner.adapter = ArrayAdapter(ctx, R.layout.item_spinner, categories).apply {
                setDropDownViewResource(R.layout.item_spinner_dropdown)
            }
            dialogBinding.dialogCategorySpinner.setSelection(catIndex)
        }
        dialogBinding.dialogCodeInput.setText(work.code.substringAfter("."))

        AlertDialog.Builder(ctx)
            .setTitle("Редактировать: ${work.code}")
            .setView(dialogBinding.root)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = dialogBinding.dialogNameInput.text.toString().trim()
                val hours = dialogBinding.dialogHoursInput.text.toString().replace(',', '.').trim().toDoubleOrNull()

                if (name.isBlank() || hours == null || hours <= 0.0) {
                    Toast.makeText(ctx, "Заполните все поля корректно", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }

                db.upsertWorkByCode(
                    code = work.code,
                    name = name,
                    hours = hours,
                    isFavorite = work.isFavorite,
                    sortOrder = work.sortOrder,
                    instruction = dialogBinding.dialogInstructionInput.text.toString().trim()
                )
                Toast.makeText(ctx, "Работа обновлена", Toast.LENGTH_SHORT).show()
                refreshWorksAndRebuild()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun addWorkDialog() {
        val ctx = requireContext()
        val categories = listOf("ЮЛ", "ФЛ", "ПУ", "ПР")
        val dialogBinding = DialogAddWorkBinding.inflate(LayoutInflater.from(ctx))

        dialogBinding.dialogCategorySpinner.adapter = ArrayAdapter(ctx, R.layout.item_spinner, categories).apply {
            setDropDownViewResource(R.layout.item_spinner_dropdown)
        }
        dialogBinding.dialogCategorySpinner.setPopupBackgroundDrawable(ContextCompat.getDrawable(ctx, R.drawable.bg_spinner_popup))

        AlertDialog.Builder(ctx).setTitle("Новая работа").setView(dialogBinding.root)
            .setPositiveButton("Добавить") { _, _ ->
                val catIndex = dialogBinding.dialogCategorySpinner.selectedItemPosition
                val raw = dialogBinding.dialogCodeInput.text.toString().trim()
                val name = dialogBinding.dialogNameInput.text.toString().trim()
                val hours = dialogBinding.dialogHoursInput.text.toString().replace(',', '.').trim().toDoubleOrNull()

                if (raw.isBlank() || name.isBlank() || hours == null || hours <= 0.0) {
                    Toast.makeText(ctx, "Заполните все поля корректно", Toast.LENGTH_LONG).show(); return@setPositiveButton
                }
                val code = "${categories[catIndex]}.$raw"
                val replaces = db.workIdByCode(code) != null
                db.upsertWorkByCode(code, name, hours, false, allWorks.maxOfOrNull { it.sortOrder }?.plus(1) ?: 0, dialogBinding.dialogInstructionInput.text.toString().trim())
                Toast.makeText(ctx, if (replaces) "Работа обновлена" else "Работа добавлена", Toast.LENGTH_LONG).show()
                refreshWorksAndRebuild()
            }.setNegativeButton("Отмена", null).show()
    }

    private fun saveDay() {
        if (!quantities.values.any { it > 0.0 }) { Toast.makeText(requireContext(), "Отметьте хотя бы одну работу", Toast.LENGTH_SHORT).show(); return }

        val kind = db.getDayKind(selectedDate)
        if (kind != 0) {
            AlertDialog.Builder(requireContext())
                .setTitle("День отмечен больничным/отпуском")
                .setMessage("Такой день не считается сменой: план и цена смены не изменятся, а начисление не попадёт в доход. Сначала отметьте день рабочим в календаре настроек, а потом вносите выполненные работы.")
                .setPositiveButton("Понятно", null)
                .show()
            return
        }
        if (!db.isWorkDay(selectedDate)) {
            AlertDialog.Builder(requireContext())
                .setTitle("День отмечен выходным")
                .setMessage("По производственному календарю это нерабочий день (5/2). Сначала отметьте день как рабочий в настройках календаря, а потом вносите выполненные работы.")
                .setPositiveButton("Понятно", null)
                .show()
            return
        }
        doSave()
    }

    private fun doSave() {
        val p = pay(); val hours = totalHours()
        // Количества уже целые (toDouble), сохраняем как есть
        db.saveDay(selectedDate, "", "", quantities, comments, hours, PayCalc.dayGross(p, hours), (hours - p.shiftHours).coerceAtLeast(0.0))
        Toast.makeText(requireContext(), "День сохранён", Toast.LENGTH_SHORT).show()
    }
}
