package com.kosmos86.urizzworkguide

import android.app.DatePickerDialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.core.content.ContextCompat
import com.google.android.material.color.MaterialColors
import com.kosmos86.urizzworkguide.databinding.FragmentHistoryBinding
import com.kosmos86.urizzworkguide.databinding.ItemDayBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.Locale

class HistoryFragment : Fragment() {

    private var _binding: FragmentHistoryBinding? = null
    private val binding get() = _binding!!

    private lateinit var adapter: DayAdapter
    private lateinit var periodFilter: PeriodFilter

    // Сумма за переработку по каждому дню — приходит из состояния ViewModel
    private var overEarnings: Map<Long, Double> = emptyMap()

    private val viewModel: HistoryViewModel by viewModels()

    private val prefs by lazy {
        requireActivity().getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val pickBackup =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) importBackup(uri)
        }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentHistoryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        periodFilter = PeriodFilter(requireContext())

        adapter = DayAdapter(
            onClick = { day ->
                val intent = Intent(requireContext(), DayDetailActivity::class.java)
                intent.putExtra(DayDetailActivity.EXTRA_DATE, day.date)
                startActivity(intent)
            },
            overtimeEarning = { day -> PayCalc.displayAmount(prefs, overEarnings[day.id] ?: 0.0) },
            normHours = { PreferencesHelper.getShiftHoursString(prefs).toDoubleOrNull() ?: 8.0 }
        )

        binding.recyclerDays.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerDays.adapter = adapter

        setupPeriodSpinner()

        binding.textActions.setOnClickListener { showActionsMenu(it) }

        binding.textFrom.setOnClickListener { pickDate(true) }
        binding.textTo.setOnClickListener { pickDate(false) }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { st ->
                    overEarnings = st.overEarnings
                    adapter.submitList(st.days)
                    binding.textEmpty.visibility = if (st.days.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    // Фрагмент только считает границы периода и просит ViewModel загрузить
    private fun load() {
        val (from, to) = periodFilter.rangeFor()
        viewModel.load(from, to)
    }

    // ==========================================
    // ФИЛЬТРАЦИЯ ДЛЯ ЭКРАНА ИСТОРИИ
    // ==========================================
    private fun setupPeriodSpinner() {
        val periodAdapter = ArrayAdapter(
            requireContext(), R.layout.item_spinner,
            listOf("Текущий месяц", "Прошлый месяц", "Период с.. по..")
        )
        periodAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        binding.spinnerPeriod.adapter = periodAdapter

        binding.spinnerPeriod.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                periodFilter.mode = pos
                if (periodFilter.mode == 2) {
                    periodFilter.resetCustomToCurrentMonth()
                    periodFilter.updateLabels(binding.textFrom, binding.textTo)
                }
                binding.layoutCustom.visibility = if (periodFilter.mode == 2) View.VISIBLE else View.GONE
                load()
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
    }

    private fun pickDate(isFrom: Boolean) {
        periodFilter.pickDate(isFrom, binding.textFrom, binding.textTo) { load() }
    }

    // ==========================================
    // МЕНЮ ДЕЙСТВИЙ (⋮)
    // ==========================================
    private fun showActionsMenu(anchor: View) {
        val wrapper = android.view.ContextThemeWrapper(requireContext(), R.style.CustomPopupMenu)
        val popup = PopupMenu(wrapper, anchor)
        popup.menuInflater.inflate(R.menu.history_menu, popup.menu)

        // «Отправить последний CSV» активен, только если отчёт уже создавался
        popup.menu.findItem(R.id.action_share_last_csv)
            ?.setEnabled(prefs.getString("last_csv_uri", null) != null)

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_yearly_report -> {
                    startActivity(Intent(requireContext(), YearlyReportActivity::class.java)); true
                }
                R.id.action_share_last_csv -> { shareLastCsv(); true }
                R.id.action_export_excel -> { askExportPeriod { from, to -> prepareExcelExport(from, to) }; true }
                R.id.action_export -> { askExportPeriod { from, to -> exportCsv(from, to) }; true }
                R.id.action_backup -> { exportBackup(); true }
                R.id.action_restore -> { pickBackup.launch("*/*"); true }
                else -> false
            }
        }
        popup.show()
    }

    // ==========================================
    // ВЫБОР ПЕРИОДА ДЛЯ ЭКСПОРТА (Excel и CSV)
    // ==========================================
    private fun askExportPeriod(onPeriod: (String?, String?) -> Unit) {
        val options = arrayOf("Весь период", "Текущий месяц", "Сегодня", "Период с.. по..")

        AlertDialog.Builder(requireContext())
            .setTitle("Выберите период для отчета")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> onPeriod(null, null) // Весь период
                    1 -> {
                        val now = LocalDate.now()
                        onPeriod(now.withDayOfMonth(1).toString(), now.toString())
                    }
                    2 -> {
                        val today = LocalDate.now().toString()
                        onPeriod(today, today)
                    }
                    3 -> pickCustomStartDate(onPeriod)
                }
            }
            .show()
    }

    private fun pickCustomStartDate(onPeriod: (String?, String?) -> Unit) {
        val current = LocalDate.now()
        DatePickerDialog(requireContext(), { _, y, m, d ->
            val startDate = LocalDate.of(y, m + 1, d).toString()
            pickCustomEndDate(startDate, onPeriod)
        }, current.year, current.monthValue - 1, current.dayOfMonth)
            .apply { setTitle("Начало периода") }
            .show()
    }

    private fun pickCustomEndDate(startDate: String, onPeriod: (String?, String?) -> Unit) {
        val current = Fmt.parse(startDate) ?: LocalDate.now()
        DatePickerDialog(requireContext(), { _, y, m, d ->
            val endDate = LocalDate.of(y, m + 1, d).toString()

            if (endDate < startDate) {
                Toast.makeText(requireContext(), "Дата конца не может быть раньше начала", Toast.LENGTH_SHORT).show()
            } else {
                onPeriod(startDate, endDate)
            }
        }, current.year, current.monthValue - 1, current.dayOfMonth)
            .apply { setTitle("Конец периода") }
            .show()
    }

    // ==========================================
    // ФИО + ТАБЕЛЬНЫЙ НОМЕР + ОТПРАВКА ОТЧЁТА
    // ==========================================

    // Обязательная проверка перед выгрузкой CSV и Excel
    private fun ensureIdentity(onReady: (String, String) -> Unit) {
        val fio = PreferencesHelper.getUserFio(prefs)
        val tab = PreferencesHelper.getUserTableNum(prefs)
        if (fio != "Сотрудник" && fio.isNotBlank() && tab.isNotBlank()) { onReady(fio, tab); return }

        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(64, 16, 64, 0)
        }
        val fioInput = EditText(requireContext()).apply {
            hint = "Иванов Иван Иванович"
            setText(if (fio == "Сотрудник") "" else fio)
        }
        val tabInput = EditText(requireContext()).apply {
            hint = "Табельный номер"
            setText(tab)
        }
        container.addView(fioInput)
        container.addView(tabInput)

        AlertDialog.Builder(requireContext())
            .setTitle("ФИО и табельный номер")
            .setMessage("Нужны для отчёта что бы понимать, чей это день")
            .setView(container)
            .setPositiveButton("Сохранить и продолжить") { _, _ ->
                val newFio = fioInput.text.toString().trim()
                val newTab = tabInput.text.toString().trim()
                if (newFio.isEmpty() || newTab.isEmpty()) {
                    Toast.makeText(requireContext(), "Заполните и ФИО, и табельный номер", Toast.LENGTH_LONG).show()
                    ensureIdentity(onReady) // показать диалог заново
                    return@setPositiveButton
                }
                PreferencesHelper.setUserFio(prefs, newFio)
                PreferencesHelper.setUserTableNum(prefs, newTab)
                onReady(newFio, newTab)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ФИО в имени файла: без пробелов и запрещённых символов
    private fun safeFioForFile(fio: String): String =
        fio.trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "")
            .replace(Regex("\\s+"), "_")
            .take(40)
            .ifBlank { "Sotrudnik" }

    // Системная шторка «Поделиться»
    private fun offerShare(uri: Uri, mimeType: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(intent, "Отправить отчёт"))
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Не удалось открыть меню отправки", Toast.LENGTH_SHORT).show()
        }
    }

    // Вилка после создания CSV: отправить сейчас или отложить
    private fun askShareNowOrLater(shareUri: Uri, fileName: String) {
        AlertDialog.Builder(requireContext())
            .setTitle("Отчёт создан")
            .setMessage("Файл:\n$fileName\n\nОтправить сейчас или отправить позже?")
            .setPositiveButton("Отправить") { _, _ -> offerShare(shareUri, "text/csv") }
            .setNegativeButton("Отправить позже") { _, _ ->
                prefs.edit()
                    .putString("last_csv_uri", shareUri.toString())
                    .putString("last_csv_name", fileName)
                    .apply()
                Toast.makeText(requireContext(), "Отчёт сохранён — отправить можно через меню «⋮»", Toast.LENGTH_LONG).show()
            }
            .setNeutralButton("Отмена", null)
            .show()
    }

    // «Отправить последний отчёт CSV» из меню ⋮ — перед отправкой показываем имя файла
    private fun shareLastCsv() {
        val uriStr = prefs.getString("last_csv_uri", null)
        val name = prefs.getString("last_csv_name", null)
        if (uriStr == null || name == null) {
            Toast.makeText(requireContext(), "Сохранённых отчётов нет — сначала выгрузите CSV", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(requireContext())
            .setTitle("Отправить отчёт")
            .setMessage("Будет отправлен файл:\n\n$name\n\nПроверьте, что это нужный отчёт.")
            .setPositiveButton("Отправить") { _, _ -> offerShare(Uri.parse(uriStr), "text/csv") }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun prepareExcelExport(fromDate: String?, toDate: String?) {
        ensureIdentity { fio, tabNum ->
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    val count = viewModel.exportExcel(fio, tabNum, fromDate, toDate)
                    if (count == 0) {
                        Toast.makeText(requireContext(), "Нет данных за выбранный период", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(requireContext(), "Excel-файл сохранен в папку «Загрузки»", Toast.LENGTH_LONG).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(requireContext(), "Ошибка: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // ==========================================
    // ЭКСПОРТ CSV (+ ФИО, таб№, коэффициент и вилка «отправить / позже»)
    // ==========================================
    private fun exportCsv(fromDate: String?, toDate: String?) {
        ensureIdentity { fio, tabNum ->
            viewLifecycleOwner.lifecycleScope.launch {
                val body = viewModel.buildCsvBody(fio, tabNum, fromDate, toDate)
                if (body == null) {
                    Toast.makeText(requireContext(), "Нет данных за выбранный период", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val safeTab = tabNum.replace(Regex("[\\\\/:*?\"<>|\\s]"), "_").take(20)
                val fileName = "urizz_report_${safeFioForFile(fio)}_${safeTab}_${Fmt.stamp()}.csv"
                try {
                    val shareUri: Uri? = withContext(Dispatchers.IO) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val values = ContentValues().apply {
                                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                                put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                            }
                            val uri = requireContext().contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                                ?: throw IllegalStateException("Не удалось создать файл")
                            requireContext().contentResolver.openOutputStream(uri)!!.use { out ->
                                out.write(body.toByteArray(Charsets.UTF_8))
                            }
                            uri
                        } else {
                            val dir = requireContext().getExternalFilesDir(null)!!
                            val file = File(dir, fileName)
                            file.writeText(body, Charsets.UTF_8)
                            androidx.core.content.FileProvider.getUriForFile(
                                requireContext(), "${requireContext().packageName}.fileprovider", file
                            )
                        }
                    }

                    Toast.makeText(requireContext(), "Файл $fileName сохранён в папке «Загрузки»", Toast.LENGTH_LONG).show()
                    shareUri?.let { askShareNowOrLater(it, fileName) }
                } catch (e: Exception) {
                    Toast.makeText(requireContext(), "Ошибка экспорта: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // ==========================================
    // БЭКАП И ВОССТАНОВЛЕНИЕ
    // ==========================================
    private fun exportBackup() {
        viewLifecycleOwner.lifecycleScope.launch {
            val stamp = Fmt.stamp()
            val fileName = "urizz_backup_$stamp.json"
            try {
                val root = viewModel.buildBackup()
                val savedTo: String = withContext(Dispatchers.IO) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                            put(MediaStore.Downloads.MIME_TYPE, "application/json")
                        }
                        val uri = requireContext().contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                            ?: throw IllegalStateException("Не удалось создать файл")
                        requireContext().contentResolver.openOutputStream(uri)!!.use { out ->
                            out.write(root.toString(2).toByteArray(Charsets.UTF_8))
                        }
                        "папка «Загрузки»"
                    } else {
                        val dir = requireContext().getExternalFilesDir(null)!!
                        File(dir, fileName).writeText(root.toString(2), Charsets.UTF_8)
                        dir.absolutePath
                    }
                }
                Toast.makeText(requireContext(), "Копия $fileName сохранена в $savedTo", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(requireContext(), "Ошибка экспорта: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun importBackup(uri: Uri) {
        try {
            val text = requireContext().contentResolver
                .openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val cleanText = text.removePrefix("\uFEFF")
            val root = org.json.JSONObject(cleanText)

            if (root.optString("app") != "URIZZ WorkGuide") {
                Toast.makeText(requireContext(), "Это не файл бэкапа URIZZ", Toast.LENGTH_LONG).show()
                return
            }
            val daysCount = root.optJSONArray("days")?.length() ?: 0
            AlertDialog.Builder(requireContext())
                .setTitle("Восстановление")
                .setMessage("Бэкап от ${root.optString("created")}, дней в файле: $daysCount.\n\nДни с совпадающими датами будут перезаписаны. Продолжить?")
                .setPositiveButton("Восстановить") { _, _ -> applyRestoreAsync(root) }
                .setNegativeButton("Отмена", null).show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Не удалось прочитать файл: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun applyRestoreAsync(root: org.json.JSONObject) {
        viewLifecycleOwner.lifecycleScope.launch {
            val version = root.optInt("version", 0)
            if (version > 6) {
                Toast.makeText(requireContext(),
                    "Файл создан более новой версией приложения — обновите URIZZ",
                    Toast.LENGTH_LONG).show()
                return@launch
            }
            try {
                viewModel.restoreBackup(root)
                Toast.makeText(requireContext(), "Восстановление завершено", Toast.LENGTH_LONG).show()
                requireActivity().recreate()
            } catch (e: Exception) {
                Toast.makeText(requireContext(), "Ошибка восстановления: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
}

// ==========================================
// АДАПТЕР ДЛЯ СПИСКА ДНЕЙ (ListAdapter + DiffUtil) — без изменений
// ==========================================
class DayAdapter(
    private val onClick: (DayRecord) -> Unit,
    private val overtimeEarning: (DayRecord) -> Double,
    private val normHours: () -> Double
) : ListAdapter<DayRecord, DayAdapter.DayHolder>(DayDiffCallback) {

    class DayHolder(val binding: ItemDayBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DayHolder {
        val binding = ItemDayBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return DayHolder(binding)
    }

    override fun onBindViewHolder(holder: DayHolder, position: Int) {
        val day = getItem(position)
        val loc = Locale.forLanguageTag("ru")

        holder.binding.textDayDate.text = Fmt.dateRu(day.date)

        holder.binding.textDaySummary.text = if (day.overtimeHours > 0) {
            String.format(loc, "Часы: %.2f · Переработка: %.2f ч", day.totalHours, day.overtimeHours)
        } else {
            String.format(loc, "Часы: %.2f", day.totalHours)
        }

        // Цвет часов: зелёный — норма или больше, красный — недобор,
        // нейтральный — день не отмечен (0 часов)
        val norm = normHours()
        holder.binding.textDaySummary.setTextColor(
            when {
                day.totalHours >= norm -> MaterialColors.getColor(holder.binding.root, R.attr.statusOk)
                day.totalHours > 0.0 -> MaterialColors.getColor(holder.binding.root, R.attr.statusBad)
                else -> MaterialColors.getColor(
                    holder.binding.root,
                    com.google.android.material.R.attr.colorOnSurfaceVariant
                )
            }
        )

        val dayAmount = overtimeEarning(day)
        holder.binding.textDayEarnings.text = when {
            dayAmount > 0 -> "+${Fmt.money(dayAmount)} ₽"
            dayAmount < 0 -> "-${Fmt.money(-dayAmount)} ₽"
            else -> "—"
        }
        // Сумма окрашена в цвет часов: минус (недобор) — красный,
        // плюс (переработка) — свой коричневый absenceText, без суммы — нейтральный
        holder.binding.textDayEarnings.setTextColor(
            when {
                dayAmount > 0 -> MaterialColors.getColor(holder.binding.root, R.attr.absenceText)
                dayAmount < 0 -> MaterialColors.getColor(holder.binding.root, R.attr.statusBad)
                else -> MaterialColors.getColor(
                    holder.binding.root,
                    com.google.android.material.R.attr.colorOnSurfaceVariant
                )
            }
        )

        holder.binding.root.setOnClickListener { onClick(day) }
    }

    object DayDiffCallback : DiffUtil.ItemCallback<DayRecord>() {
        override fun areItemsTheSame(oldItem: DayRecord, newItem: DayRecord): Boolean =
            oldItem.id == newItem.id
        override fun areContentsTheSame(oldItem: DayRecord, newItem: DayRecord): Boolean =
            oldItem == newItem
    }
}
