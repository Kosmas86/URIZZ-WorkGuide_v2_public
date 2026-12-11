package com.kosmos86.urizzworkguide

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import com.kosmos86.urizzworkguide.databinding.DialogAddWorkBinding
import com.kosmos86.urizzworkguide.databinding.FragmentEntryBinding
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class EntryFragment : Fragment(), WorkAdapter.Listener {

    private var _binding: FragmentEntryBinding? = null
    private val binding get() = _binding!!

    private lateinit var db: DbHelper
    private lateinit var adapter: WorkAdapter

    private val dateIso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val dateRu = SimpleDateFormat("d MMMM yyyy", Locale.forLanguageTag("ru"))

    private var selectedDate: String = dateIso.format(Calendar.getInstance().time)
    private var groupFilter = 0
    private val quantities = mutableMapOf<Long, Double>()
    private val comments = mutableMapOf<Long, String>()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentEntryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = DbHelper(requireContext())

        adapter = WorkAdapter(this)
        binding.recyclerWorks.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerWorks.adapter = adapter

        setupGroupSpinner()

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

        binding.buttonPickDate.setOnClickListener { pickDate() }
        binding.buttonSaveDay.setOnClickListener { saveDay() }
        arguments?.getString("edit_date")?.let { selectedDate = it }

        loadDay()
        rebuild()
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

    private fun setupGroupSpinner() {
        val adapter = ArrayAdapter(
            requireContext(), R.layout.item_spinner,
            listOf("Все работы", "Юридические лица", "Физические лица", "Производственный участок", "Прочее", "Избранное")
        )
        adapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        binding.spinnerGroup.adapter = adapter

        groupFilter = settingsPrefs().getInt(AppPrefs.KEY_ENTRY_GROUP_FILTER, 0)
        binding.spinnerGroup.setSelection(if (groupFilter in 0..5) groupFilter else 0)

        binding.spinnerGroup.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                groupFilter = pos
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

        // ДОБАВЛЯЕМ КНОПКИ В КОНЕЦ СПИСКА
        rows.add(Row.AddWork)
        rows.add(Row.EditWork)

        adapter.submit(rows)
        binding.textEmpty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        updateTotals()
    }

    private fun updateTotals( ) {
        val loc = Locale.forLanguageTag("ru")
        val p = pay()
        val total = totalHours()
        val isWork = db.isWorkDay(selectedDate)

        val inNorm = if (p.calcMode == CalcMode.FULL_SHIFT && isWork) p.shiftHours else minOf(total, p.shiftHours)
        val over = (total - p.shiftHours).coerceAtLeast(0.0)
        val deficit = PayCalc.deficitHours(p, total, isWork)
        val deficitMoney = PayCalc.deficitEarnings(p, total, isWork)

        binding.textTotalHours.text = String.format(loc, "Часы: %.2f", total)

        // Норма
        if (deficit > 0) {
            if (p.calcMode == CalcMode.FULL_SHIFT) {
                binding.textNorm.text = String.format(loc, "Норма: %.2f ч (оплачена)", p.shiftHours)
                binding.textNorm.setTextColor(color(R.color.accent))
            } else {
                binding.textNorm.text = String.format(loc, "Норма: %.2f ч (недобор %.2f ч)", inNorm, deficit)
                binding.textNorm.setTextColor(color(R.color.danger))
            }
        } else {
            binding.textNorm.text = String.format(loc, "Норма: %.2f ч", p.shiftHours)
            binding.textNorm.setTextColor(color(R.color.accent))
        }

        // Переработка (всегда)
        val accent = color(R.color.accent)
        val danger = color(R.color.danger)
        val secondary = color(R.color.text_secondary)

        if (over > 0) {
            binding.textOvertime.text = String.format(loc, "Переработка: %.2f ч", over)
            binding.textOvertime.setTextColor(accent)
            // Если есть переработка, баланс дня положительный
            binding.textDayBalance.text = String.format(loc, "Итог дня: +%.2f ч", over)
            binding.textDayBalance.setTextColor(accent)
        } else {
            binding.textOvertime.text = "Переработка: нет"
            binding.textOvertime.setTextColor(secondary)

            if (deficit > 0) {
                if (p.calcMode == CalcMode.FULL_SHIFT) {
                    // Показываем, что смена оплачена, но есть справочный недобор
                    binding.textDayBalance.text = String.format(loc, "Недобор: %.2f ч (−%,.0f ₽)", deficit, deficitMoney)
                    binding.textDayBalance.setTextColor(secondary)
                } else {
                    // Показываем минус
                    binding.textDayBalance.text = String.format(loc, "Итог дня: −%.2f ч", deficit)
                    binding.textDayBalance.setTextColor(danger)
                }
            } else {
                // Полная норма
                binding.textDayBalance.text = "Итог дня: +0.00 ч"
                binding.textDayBalance.setTextColor(secondary)
            }
        }
    }

    private fun color(id: Int) = ContextCompat.getColor(requireContext(), id)

    override fun onQtyClicked(workId: Long, delta: Int) {
        quantities[workId] = ((quantities[workId] ?: 0.0) + delta).coerceAtLeast(0.0)
        rebuild()
    }

    override fun onFavoriteClicked(workId: Long) {
        val work = db.getAllWorks().firstOrNull { it.id == workId } ?: return
        db.setFavorite(workId, !work.isFavorite)
        rebuild()
    }

    override fun onInfoClicked(workId: Long) {
        startActivity(Intent(requireContext(), WorkInfoActivity::class.java).putExtra(WorkInfoActivity.EXTRA_WORK_ID, workId))
    }

    override fun onCommentClicked(workId: Long) {
        val work = db.getAllWorks().firstOrNull { it.id == workId } ?: return
        val input = EditText(requireContext()).apply { setText(comments[workId] ?: ""); hint = "Например: акт не подписан" }
        AlertDialog.Builder(requireContext()).setTitle("${work.code} — комментарий").setView(input)
            .setPositiveButton("Сохранить") { _, _ -> comments[workId] = input.text.toString().trim(); rebuild() }
            .setNegativeButton("Отмена", null).show()
    }

    override fun onAddWorkClicked() { addWorkDialog() }

    // ==========================================
    // НОВЫЕ ФУНКЦИИ ДЛЯ РЕДАКТИРОВАНИЯ РАБОТ
    // ==========================================

    override fun onEditWorkClicked() {
        val works = db.getAllWorks()
        if (works.isEmpty()) {
            Toast.makeText(requireContext(), "Нет работ для редактирования", Toast.LENGTH_SHORT).show()
            return
        }

        // Создаем список названий для выбора
        val names = works.map { "${it.code} — ${it.name}" }.toTypedArray()

        AlertDialog.Builder(requireContext())
            .setTitle("Выберите работу для редактирования")
            .setItems(names) { _, which ->
                editWorkDialog(works[which])
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun editWorkDialog(work: Work) {
        val ctx = requireContext()
        val categories = listOf("ЮЛ", "ФЛ", "ПУ", "ПР")
        val dialogBinding = DialogAddWorkBinding.inflate(LayoutInflater.from(ctx))

        // 1. Блокируем изменение кода и категории, чтобы не сломать старые дни
        dialogBinding.dialogCategorySpinner.isEnabled = false
        dialogBinding.dialogCodeInput.isEnabled = false

        // 2. Заполняем поля текущими значениями
        dialogBinding.dialogNameInput.setText(work.name)
        dialogBinding.dialogHoursInput.setText(work.hours.toString())
        dialogBinding.dialogInstructionInput.setText(db.getInstruction(work.id) ?: "")

        // 3. Восстанавливаем категорию и код в спиннере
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

                // Обновляем через upsert, передавая тот же самый код
                db.upsertWorkByCode(
                    code = work.code,
                    name = name,
                    hours = hours,
                    isFavorite = work.isFavorite,
                    sortOrder = work.sortOrder,
                    instruction = dialogBinding.dialogInstructionInput.text.toString().trim()
                )
                Toast.makeText(ctx, "Работа обновлена", Toast.LENGTH_SHORT).show()
                rebuild()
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
                db.upsertWorkByCode(code, name, hours, false, db.getAllWorks().maxOfOrNull { it.sortOrder }?.plus(1) ?: 0, dialogBinding.dialogInstructionInput.text.toString().trim())
                Toast.makeText(ctx, if (replaces) "Работа обновлена" else "Работа добавлена", Toast.LENGTH_LONG).show()
                rebuild()
            }.setNegativeButton("Отмена", null).show()
    }

    private fun saveDay() {
        if (!quantities.values.any { it > 0.0 }) { Toast.makeText(requireContext(),
            "Отметьте хотя бы одну работу", Toast.LENGTH_SHORT).show(); return }
        val p = pay()
        val hours = totalHours()
        val isWork = db.isWorkDay(selectedDate) // Проверяем календарь

        db.saveDay(
            date = selectedDate,
            status = "",
            note = "",
            quantities = quantities,
            comments = comments,
            totalHours = hours,
            earnings = PayCalc.dayGross(p, hours, isWork), // Передаем isWork
            overtimeHours = (hours - p.shiftHours).coerceAtLeast(0.0)
        )
}
}