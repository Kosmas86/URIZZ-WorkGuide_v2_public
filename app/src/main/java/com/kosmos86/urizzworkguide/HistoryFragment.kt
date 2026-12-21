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
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import android.graphics.Color
import androidx.core.content.ContextCompat
import com.google.android.material.color.MaterialColors
import com.kosmos86.urizzworkguide.databinding.FragmentHistoryBinding
import com.kosmos86.urizzworkguide.databinding.ItemDayBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class HistoryFragment : Fragment() {

    private var _binding: FragmentHistoryBinding? = null
    private val binding get() = _binding!!

    private lateinit var db: DbHelper
    private lateinit var adapter: DayAdapter
    // Сумма за переработку по каждому дню: id дня -> ₽ за переработку
    private var overEarnings: Map<Long, Double> = emptyMap()


    // Переменные для фильтра на экране истории
    private var mode = 0 // 0 - текущий, 1 - прошлый, 2 - произвольный
    private var customFrom = LocalDate.now().toString()
    private var customTo = customFrom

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
        db = DbHelper.get(requireContext())

        // Инициализация списка
        adapter = DayAdapter(
            onClick = { day ->
                val intent = Intent(requireContext(), DayDetailActivity::class.java)
                intent.putExtra(DayDetailActivity.EXTRA_DATE, day.date)
                startActivity(intent)
            },
            overtimeEarning = { day -> overEarnings[day.id] ?: 0.0 },
            normHours = { PreferencesHelper.getShiftHoursString(prefs).toDoubleOrNull() ?: 8.0 }
        )


        binding.recyclerDays.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerDays.adapter = adapter

        setupPeriodSpinner()

        binding.textActions.setOnClickListener { showActionsMenu(it) }

        binding.textFrom.setOnClickListener { pickDate(true) }
        binding.textTo.setOnClickListener { pickDate(false) }
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    // ==========================================
    // ФИЛЬТРАЦИЯ ДЛЯ ЭКРАНА ИСТОРИИ
    // ==========================================
    private fun setupPeriodSpinner() {
        val periodAdapter = ArrayAdapter(
            requireContext(), R.layout.item_spinner,
            listOf("Текущий месяц", "Прошлый месяц", "Произвольный период")
        )
        periodAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        binding.spinnerPeriod.adapter = periodAdapter

        binding.spinnerPeriod.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                mode = pos
                if (mode == 2) {
                    val now = LocalDate.now()
                    customTo = now.toString()
                    customFrom = now.withDayOfMonth(1).toString()
                    updateCustomLabels()
                }
                binding.layoutCustom.visibility = if (mode == 2) View.VISIBLE else View.GONE
                load()
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
    }

    private fun pickDate(isFrom: Boolean) {
        val current = Fmt.parse(if (isFrom) customFrom else customTo) ?: LocalDate.now()
        DatePickerDialog(requireContext(), { _, y, m, d ->
            val picked = LocalDate.of(y, m + 1, d)
            if (isFrom) customFrom = picked.toString() else customTo = picked.toString()
            updateCustomLabels()
            load()
        }, current.year, current.monthValue - 1, current.dayOfMonth).show()
    }

    private fun updateCustomLabels() {
        binding.textFrom.text = Fmt.dateRu(customFrom)
        binding.textTo.text = Fmt.dateRu(customTo)
    }

    private fun rangeFor(mode: Int): Pair<String, String> = when (mode) {
        1 -> {
            val prev = LocalDate.now().minusMonths(1)
            Pair(prev.withDayOfMonth(1).toString(), prev.withDayOfMonth(prev.lengthOfMonth()).toString())
        }
        2 -> Pair(customFrom, customTo)
        else -> {
            val now = LocalDate.now()
            Pair(now.withDayOfMonth(1).toString(), now.toString())
        }
    }

    private fun load() {
        val (from, to) = rangeFor(mode)

        viewLifecycleOwner.lifecycleScope.launch {
            val days = withContext(Dispatchers.IO) { db.getDaysBetween(from, to) }

            // Сумма за переработку каждого дня: переработка × час переработки.
            // Параметры берём за месяц конкретного дня — как в recalculateAllDays.
            overEarnings = withContext(Dispatchers.IO) {
                // Норма смены из настроек — та же, по которой красятся часы
                val norm = PreferencesHelper.getShiftHoursString(prefs).toDoubleOrNull() ?: 8.0
                val paramsCache = mutableMapOf<Pair<Int, Int>, PayCalc.Params>()
                days.associate { day ->
                    val d = Fmt.parse(day.date) ?: LocalDate.now()
                    val p = paramsCache.getOrPut(d.year to d.monthValue) {
                        PayCalc.paramsFor(db, prefs, d.year, d.monthValue)
                    }
                    // Переработка — плюс, недобор — минус, иначе ноль
                    val amount = when {
                        day.overtimeHours > 0 -> day.overtimeHours * PayCalc.overHour(p)
                        day.totalHours in 0.01..(norm - 0.001) ->
                            -((norm - day.totalHours) * PayCalc.normHour(p))
                        else -> 0.0
                    }
                    day.id to amount
                }
            }


            adapter.submitList(days)
            binding.textEmpty.visibility = if (days.isEmpty()) View.VISIBLE else View.GONE
        }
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
        val options = arrayOf("Весь период", "Текущий месяц", "Сегодня", "Произвольный период")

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
            .setMessage("Нужны для отчёта — бригадир должен понимать, чей это день")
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
        ensureIdentity { fio, tabNum -> exportExcelWithFio(fio, tabNum, fromDate, toDate) }
    }

    private fun exportExcelWithFio(fio: String, tabNum: String, fromDate: String?, toDate: String?) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val userId = PreferencesHelper.getUserId(prefs)

                // Получаем дни с учетом фильтра
                val days = withContext(Dispatchers.IO) {
                    if (fromDate == null || toDate == null) {
                        db.getAllDays()
                    } else {
                        db.getDaysBetween(fromDate, toDate)
                    }
                }

                if (days.isEmpty()) {
                    Toast.makeText(requireContext(), "Нет данных за выбранный период", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                withContext(Dispatchers.IO) {
                    ExcelExporter.export(requireContext(), fio, tabNum, userId, days, db)
                }

                Toast.makeText(requireContext(), "Excel-файл сохранен в папку «Загрузки»", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(requireContext(), "Ошибка: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    // ==========================================
    // ЭКСПОРТ CSV (+ ФИО, таб№, коэффициент и вилка «отправить / позже»)
    // ==========================================
    private fun exportCsv(fromDate: String?, toDate: String?) {
        ensureIdentity { fio, tabNum ->
            viewLifecycleOwner.lifecycleScope.launch {
                val days = withContext(Dispatchers.IO) {
                    if (fromDate == null || toDate == null) db.getAllDays() else db.getDaysBetween(fromDate, toDate)
                }
                if (days.isEmpty()) {
                    Toast.makeText(requireContext(), "Нет данных за выбранный период", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val sb = withContext(Dispatchers.Default) {
                    val loc = Locale.forLanguageTag("ru")
                    val sb = StringBuilder()
                    sb.append("\uFEFF")
                    sb.append("Отчёт URIZZ-WorkGuide\r\n\r\n")
                    // Формат: тип строки;ФИО;Таб№;Дата;Часы;Переработка;Заработок;Примечание;Код;Наименование;Коэффициент;Количество;Комментарий
                    sb.append("Тип;ФИО;Таб№;Дата;Часы;Переработка ч;Заработок;Примечание;Код;Наименование;Коэффициент;Количество;Комментарий\r\n")
                    days.forEach { day ->
                        // Итоги дня
                        sb.append("ДЕНЬ;$fio;$tabNum;")
                        sb.append("${Fmt.dateRu(day.date)};")
                        sb.append(String.format(loc, "%.2f;%.2f;%.2f;", day.totalHours, day.overtimeHours, day.earnings))
                        sb.append(day.note.replace(";", ","))
                        sb.append("\r\n")
                        // Выполненные работы: ФИО/таб№/дата повторяются — так скрипт сборки
                        // не потеряет привязку, даже если строки перемешаются
                        db.getDayWorks(day.id).forEach { line ->
                            sb.append("РАБОТА;$fio;$tabNum;${Fmt.dateRu(day.date)};;;;;")
                            sb.append("${line.work.code};")
                            sb.append("${line.work.name.replace(";", ",")};")
                            // Коэффициент = нормо-часы за одно выполнение
                            sb.append(String.format(loc, "%.2f", line.work.hours))
                            sb.append(";")
                            sb.append(line.qty.toInt())
                            sb.append(";")
                            sb.append(line.comment.replace(";", ",").replace("\n", " "))
                            sb.append("\r\n")
                        }
                        sb.append("\r\n")
                    }
                    sb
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
                                out.write(sb.toString().toByteArray(Charsets.UTF_8))
                            }
                            uri
                        } else {
                            val dir = requireContext().getExternalFilesDir(null)!!
                            val file = File(dir, fileName)
                            file.writeText(sb.toString(), Charsets.UTF_8)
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
            val root = withContext(Dispatchers.IO) {
                val root = org.json.JSONObject()
                root.put("app", "URIZZ WorkGuide")
                root.put("version", 6)   // версия 6 = бэкап с kind
                root.put("created", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")))

                val settings = org.json.JSONObject()
                settings.put("salary", PreferencesHelper.getSalaryString(prefs))
                settings.put("shifts_per_month", PreferencesHelper.getShiftsPerMonth(prefs).toString())
                settings.put("ndfl", PreferencesHelper.getNdflString(prefs))
                settings.put("shift_hours", PreferencesHelper.getShiftHoursString(prefs))
                settings.put("entry_group_filter", PreferencesHelper.getEntryGroupFilter(prefs))
                root.put("settings", settings)

                val worksArray = org.json.JSONArray()
                db.getAllWorks().forEach { work ->
                    val w = org.json.JSONObject()
                    w.put("code", work.code)
                    w.put("name", work.name)
                    w.put("hours", work.hours)
                    w.put("is_favorite", if (work.isFavorite) 1 else 0)
                    w.put("sort_order", work.sortOrder)
                    w.put("instruction", db.getInstruction(work.id) ?: "")
                    worksArray.put(w)
                }
                root.put("works", worksArray)

                val daysArray = org.json.JSONArray()
                db.getAllDays().forEach { day ->
                    val d = org.json.JSONObject()
                    d.put("date", day.date)
                    d.put("note", day.note)
                    d.put("total_hours", day.totalHours)
                    d.put("earnings", day.earnings)
                    d.put("overtime_hours", day.overtimeHours)
                    val lines = org.json.JSONArray()
                    db.getDayWorks(day.id).forEach { line ->
                        val l = org.json.JSONObject()
                        l.put("code", line.work.code)
                        l.put("qty", line.qty.toInt())
                        l.put("comment", line.comment)
                        lines.put(l)
                    }
                    d.put("works", lines)
                    daysArray.put(d)
                }
                root.put("days", daysArray)

                val calendarArray = org.json.JSONArray()
                db.getAllCalendarDaysWithKind().forEach { (date, info) ->
                    val c = org.json.JSONObject()
                    c.put("date", date)
                    c.put("is_work", info.first)
                    c.put("kind", info.second)
                    calendarArray.put(c)
                }
                root.put("calendar", calendarArray)
            }

            val stamp = Fmt.stamp()
            val fileName = "urizz_backup_$stamp.json"
            try {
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
                withContext(Dispatchers.IO) {
                    val writableDb = db.writableDatabase
                    writableDb.beginTransaction()
                    try {
                        root.optJSONObject("settings")?.let { s ->
                            PreferencesHelper.setSalary(prefs, s.optString("salary", "28060"))
                            PreferencesHelper.setShiftsPerMonth(prefs, s.optString("shifts_per_month", "21"))
                            PreferencesHelper.setNdfl(prefs, s.optString("ndfl", "13"))
                            PreferencesHelper.setShiftHours(prefs, s.optString("shift_hours", "8"))
                            PreferencesHelper.setEntryGroupFilter(prefs, s.optInt("entry_group_filter", 0))
                        }

                        root.optJSONArray("works")?.let { arr ->
                            for (i in 0 until arr.length()) {
                                val w = arr.getJSONObject(i)
                                db.upsertWorkByCode(
                                    code = w.getString("code"),
                                    name = w.optString("name", "Без названия"),
                                    hours = w.optDouble("hours", 0.0),
                                    isFavorite = w.optInt("is_favorite", 0) == 1 || w.optBoolean("is_favorite", false),
                                    sortOrder = w.optInt("sort_order", 0),
                                    instruction = w.optString("instruction", "")
                                )
                            }
                        }

                        root.optJSONArray("days")?.let { arr ->
                            for (i in 0 until arr.length()) {
                                val d = arr.getJSONObject(i)
                                val quantities = mutableMapOf<Long, Double>()
                                val comments = mutableMapOf<Long, String>()
                                d.optJSONArray("works")?.let { lines ->
                                    for (j in 0 until lines.length()) {
                                        val l = lines.getJSONObject(j)
                                        val workId = db.workIdByCode(l.getString("code")) ?: continue
                                        quantities[workId] = l.optDouble("qty", 0.0).toInt().toDouble()
                                        val c = l.optString("comment", "")
                                        if (c.isNotBlank()) comments[workId] = c
                                    }
                                }
                                db.saveDay(
                                    date = d.getString("date"),
                                    status = "",
                                    note = d.optString("note", ""),
                                    quantities = quantities,
                                    comments = comments,
                                    totalHours = d.optDouble("total_hours", 0.0),
                                    earnings = d.optDouble("earnings", 0.0),
                                    overtimeHours = d.optDouble("overtime_hours", 0.0)
                                )
                            }
                        }

                        root.optJSONArray("calendar")?.let { arr ->
                            for (i in 0 until arr.length()) {
                                val c = arr.getJSONObject(i)
                                val date = c.getString("date")
                                // Порядок важен: сначала is_work (создаёт строку при её
                                // отсутствии), затем kind — иначе setDayKind на «девственном»
                                // дне вставит его с is_work = true, и день попадёт в план.
                                db.setWorkDay(date, c.optBoolean("is_work", false))
                                db.setDayKind(date, c.optInt("kind", 0))
                            }
                        }

                        writableDb.setTransactionSuccessful()
                    } finally {
                        writableDb.endTransaction()
                    }
                }

                Toast.makeText(requireContext(), "Восстановление завершено", Toast.LENGTH_LONG).show()
                requireActivity().recreate()

            } catch (e: Exception) {
                Toast.makeText(requireContext(), "Ошибка восстановления: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
}

// ==========================================
// АДАПТЕР ДЛЯ СПИСКА ДНЕЙ (ListAdapter + DiffUtil)
// Строка часов: зелёная — норма или больше, красная — недобор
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
        val ctx = holder.binding.root.context
        holder.binding.textDaySummary.setTextColor(
            when {
                day.totalHours >= norm -> ContextCompat.getColor(ctx, R.color.status_ok)
                day.totalHours > 0.0 -> ContextCompat.getColor(ctx, R.color.status_bad)
                else -> MaterialColors.getColor(
                    holder.binding.root,
                    com.google.android.material.R.attr.colorOnSurfaceVariant
                )
            }
        )



        val dayAmount = overtimeEarning(day)
        holder.binding.textDayEarnings.text = when {
            dayAmount > 0 -> String.format(loc, "+%,.0f ₽", dayAmount)
            dayAmount < 0 -> String.format(loc, "-%,.0f ₽", -dayAmount)
            else -> "—"
        }
        // Сумма окрашена в цвет часов: минус (недобор) — красный,
        // плюс (переработка) — зелёный, без суммы — нейтральный
        holder.binding.textDayEarnings.setTextColor(
            when {
                dayAmount > 0 -> ContextCompat.getColor(ctx, R.color.absence_text)
                dayAmount < 0 -> ContextCompat.getColor(ctx, R.color.status_bad)
                else -> MaterialColors.getColor(
                    holder.binding.root,
                    com.google.android.material.R.attr.colorOnSurfaceVariant
                )
            }
        )



        holder.binding.root.setOnClickListener { onClick(day) }
    }

    object DayDiffCallback : DiffUtil.ItemCallback<DayRecord>() {
        override fun areItemsTheSame(oldItem: DayRecord, newItem: DayRecord): Boolean {
            return oldItem.id == newItem.id
        }

        override fun areContentsTheSame(oldItem: DayRecord, newItem: DayRecord): Boolean {
            return oldItem == newItem
        }
    }
}

