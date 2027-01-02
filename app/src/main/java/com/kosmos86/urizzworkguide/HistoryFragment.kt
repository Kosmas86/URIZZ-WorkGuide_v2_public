package com.kosmos86.urizzworkguide

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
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
import androidx.recyclerview.widget.LinearLayoutManager
import com.kosmos86.urizzworkguide.databinding.FragmentHistoryBinding
import kotlinx.coroutines.launch
import java.time.LocalDate

class HistoryFragment : Fragment() {

    companion object {
        // Отчёт рестора не должен умереть вместе со Snackbar при recreate():
        // переживает пересоздание активности и показывается новым экземпляром
        private var pendingRestoreReport: String? = null
    }

    private var _binding: FragmentHistoryBinding? = null
    private val binding get() = _binding!!

    private lateinit var adapter: DayAdapter
    private lateinit var periodFilter: PeriodFilter

    // Сумма по каждому дню — приходит из состояния ViewModel.
    // Живой месяц: +переработка / −недобор. Закрытый: начисление дня ПОСЛЕ зачёта.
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
                    // Дни + карточки зачёта одним вызовом (внутри submitList + notifyDataSetChanged)
                    adapter.submitDays(st.days, st.dayInfo)
                    binding.textEmpty.visibility = if (st.days.isEmpty()) View.VISIBLE else View.GONE

                    // Сводка периода: итог закрытых месяцев ПОСЛЕ зачёта
                    // + справочный непокрытый недобор (он уже не в итогах — повторно не вычитается)
                    val sb = StringBuilder()
                    if (st.finalGross != null) {
                        sb.append("Итог с зачётом: ${Fmt.money(st.finalGross)} ₽")
                        if (st.uncoveredMoney != 0.0) {
                            sb.append(" · Непокрытый недобор: ${Fmt.money(kotlin.math.abs(st.uncoveredMoney))} ₽")
                        }
                    }
                    if (st.missingWorkDays > 0) {
                        if (sb.isNotEmpty()) sb.append("\n")
                        sb.append("Рабочих дней без записей: ${st.missingWorkDays} — данных нет")
                    }
                    binding.textSummary.text = sb.toString()
                    binding.textSummary.visibility = if (sb.isNotEmpty()) View.VISIBLE else View.GONE

                }
            }
        }

        // Отчёт рестора, переживший recreate(): показываем его новым экземпляром
        pendingRestoreReport?.let { msg ->
            pendingRestoreReport = null
            binding.root.post { showResult(msg) }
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
            listOf("Текущий месяц", "Прошлый месяц", "Указать период")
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

                val fileName = "urizz_report_${Fmt.safeForFileName(fio, 40, "Sotrudnik")}_" +
                        "${Fmt.safeForFileName(tabNum, 20, "0")}_${Fmt.stamp()}.csv"
                try {
                    val (shareUri, _) = FileSaver.saveToDownloads(
                        requireContext(),
                        fileName,
                        "text/csv",
                        body.toByteArray(Charsets.UTF_8)
                    )
                    Toast.makeText(requireContext(), "Файл $fileName сохранён в папке «Загрузки»", Toast.LENGTH_LONG).show()
                    askShareNowOrLater(shareUri, fileName)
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
                val (_, savedTo) = FileSaver.saveToDownloads(
                    requireContext(),
                    fileName,
                    "application/json",
                    root.toString(2).toByteArray(Charsets.UTF_8)
                )
                showResult("Копия $fileName сохранена в $savedTo")
            } catch (e: Exception) {
                showResult("Ошибка экспорта: ${e.message}")
            }
        }
    }


    private fun importBackup(uri: Uri) {
        try {
            val text = requireContext().contentResolver
                .openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val cleanText = text.removePrefix("\uFEFF")
            val root = org.json.JSONObject(cleanText)

            // Наш ли файл и допустима ли версия — до диалога (NotOurBackup / TooNew / Corrupted)
            try {
                BackupCodec.validate(root)
            } catch (e: Exception) {
                showResult(e.message ?: "Не удалось проверить файл")
                return
            }

            val daysCount = root.optJSONArray("days")?.length() ?: 0
            val version = root.optInt("version", 0)
            AlertDialog.Builder(requireContext())
                .setTitle("Восстановление")
                .setMessage(
                    "Бэкап от ${root.optString("created")}, дней в файле: $daysCount, формат: v$version.\n\n" +
                            "«Заменить» — точная копия бэкапа: всё текущее содержимое (дни, работы, календарь, история настроек) будет удалено и восстановлено из файла.\n\n" +
                            "«Дополнить» — данные бэкапа лягут поверх существующих: дни с совпадающими датами перезапишутся, остальные записи останутся."
                )
                .setPositiveButton("Заменить") { _, _ -> doRestore(root, true) }
                .setNeutralButton("Дополнить") { _, _ -> doRestore(root, false) }
                .setNegativeButton("Отмена", null)
                .show()
        } catch (e: org.json.JSONException) {
            // org.json включает в сообщение фрагмент самого файла —
            // пользователю это не нужно, деталь уходит только в лог
            android.util.Log.w("HistoryFragment", "Битый JSON в бэкапе", e)
            showResult("Файл повреждён или не является JSON: восстановление невозможно")
        } catch (e: Exception) {
            // Ошибки чтения потока (недоступен файл и т. п.) — без содержимого файла
            android.util.Log.w("HistoryFragment", "Не удалось прочитать бэкап", e)
            showResult("Не удалось прочитать файл: ${e.message}")
        }

    }

    private fun doRestore(root: org.json.JSONObject, replaceAll: Boolean) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val report = viewModel.restoreBackup(root, replaceAll)
                val msg = buildString {
                    append("Восстановлено: дней ${report.days}, работ ${report.works}, календарь ${report.calendar}")
                    if (report.snapshots > 0) append(", снимков настроек ${report.snapshots}")
                    if (report.warnings.isNotEmpty()) {
                        append("\n\n"); append(report.warnings.joinToString("\n"))
                    }
                }
                // Snackbar не переживет recreate() — отчёт ждёт пересоздания
                // и показывается новым экземпляром фрагмента в onViewCreated
                pendingRestoreReport = msg
                requireActivity().recreate()
            } catch (e: Exception) {
                showResult("Ошибка восстановления: ${e.message}")
            }
        }
    }

    /** Многострочное сообщение вместо тоста: тост обрезает длинный текст. */
    /** Полный отчёт без обрезки: диалог висит, пока пользователь не закроет. */
    private fun showResult(msg: String) {
        AlertDialog.Builder(requireContext())
            .setTitle("Результат")
            .setMessage(msg)
            .setPositiveButton("OK", null)
            .show()
    }


}
