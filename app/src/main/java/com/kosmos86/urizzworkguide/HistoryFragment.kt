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
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.kosmos86.urizzworkguide.databinding.FragmentHistoryBinding
import com.kosmos86.urizzworkguide.databinding.ItemDayBinding
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class HistoryFragment : Fragment() {

    private var _binding: FragmentHistoryBinding? = null
    private val binding get() = _binding!!

    private lateinit var db: DbHelper
    private lateinit var adapter: DayAdapter

    // Переменные для фильтрации по периодам
    private val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val ru = SimpleDateFormat("dd.MM.yyyy", Locale.forLanguageTag("ru"))
    private var mode = 0 // 0 - текущий, 1 - прошлый, 2 - произвольный
    private var customFrom = iso.format(Calendar.getInstance().time)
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
        db = DbHelper(requireContext())

        adapter = DayAdapter { day ->
            val intent = Intent(requireContext(), DayDetailActivity::class.java)
            intent.putExtra(DayDetailActivity.EXTRA_DATE, day.date)
            startActivity(intent)
        }
        binding.recyclerDays.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerDays.adapter = adapter

        setupPeriodSpinner()

        // Настраиваем клик по иконке "Действия ⋮"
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
    // ЛОГИКА ФИЛЬТРАЦИИ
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
                    val cal = Calendar.getInstance()
                    customTo = iso.format(cal.time)
                    cal.set(Calendar.DAY_OF_MONTH, 1)
                    customFrom = iso.format(cal.time)
                    updateCustomLabels()
                }
                binding.layoutCustom.visibility = if (mode == 2) View.VISIBLE else View.GONE
                load()
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
    }

    private fun pickDate(isFrom: Boolean) {
        val current = iso.parse(if (isFrom) customFrom else customTo)
        val cal = Calendar.getInstance()
        if (current != null) cal.time = current
        DatePickerDialog(requireContext(), { _, y, m, d ->
            cal.set(y, m, d)
            if (isFrom) customFrom = iso.format(cal.time) else customTo = iso.format(cal.time)
            updateCustomLabels()
            load()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun updateCustomLabels() {
        binding.textFrom.text = ru.format(iso.parse(customFrom)!!)
        binding.textTo.text = ru.format(iso.parse(customTo)!!)
    }

    private fun rangeFor(mode: Int): Pair<String, String> {
        val cal = Calendar.getInstance()
        return when (mode) {
            1 -> { // Прошлый месяц
                cal.add(Calendar.MONTH, -1)
                val lastDay = cal.clone() as Calendar
                lastDay.set(Calendar.DAY_OF_MONTH, lastDay.getActualMaximum(Calendar.DAY_OF_MONTH))
                Pair(
                    iso.format(cal.time).substring(0, 8) + "01",
                    iso.format(lastDay.time)
                )
            }
            2 -> Pair(customFrom, customTo) // Произвольный
            else -> { // Текущий месяц
                val from = iso.format(cal.time).substring(0, 8) + "01"
                val to = iso.format(cal.time)
                Pair(from, to)
            }
        }
    }

    private fun load() {
        val (from, to) = rangeFor(mode)
        val days = db.getDaysBetween(from, to)
        adapter.submit(days)
        binding.textEmpty.visibility = if (days.isEmpty()) View.VISIBLE else View.GONE
    }

    // ==========================================
    // МЕНЮ ДЕЙСТВИЙ
    // ==========================================

    private fun showActionsMenu(anchor: View) {
        // Оборачиваем контекст в стиль с закругленными углами
        val wrapper = android.view.ContextThemeWrapper(requireContext(), R.style.CustomPopupMenu)
        val popup = PopupMenu(wrapper, anchor)

        popup.menuInflater.inflate(R.menu.history_menu, popup.menu)
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_export -> { exportCsv(); true }
                R.id.action_backup -> { exportBackup(); true }
                R.id.action_restore -> { pickBackup.launch("*/*"); true }
                else -> false
            }
        }
        popup.show()
    }

    // ==========================================
    // ЭКСПОРТ CSV
    // ==========================================

    private fun exportCsv() {
        val days = db.getAllDays() // Для экспорта берем всё, чтобы не потерять данные
        if (days.isEmpty()) {
            Toast.makeText(requireContext(), "Нет данных для экспорта", Toast.LENGTH_SHORT).show()
            return
        }

        val loc = Locale.forLanguageTag("ru")
        val sb = StringBuilder()
        sb.append("\uFEFF") // BOM для Excel
        sb.append("Отчёт URIZZ-WorkGuide\r\n\r\n")
        sb.append("Дата;Часы;Переработка ч;Заработок;Примечание\r\n")
        days.forEach { day ->
            sb.append("${day.date};")
            sb.append(String.format(loc, "%.2f;%.2f;%.2f;", day.totalHours, day.overtimeHours, day.earnings))
            sb.append(day.note.replace(";", ","))
            sb.append("\r\n")
            db.getDayWorks(day.id).forEach { line ->
                sb.append(";;${line.work.code};${line.work.name};")
                sb.append(String.format(loc, "%.2f", line.qty))
                sb.append(";")
                sb.append(String.format(loc, "%.2f", line.work.hours * line.qty))
                sb.append(";")
                sb.append(line.comment.replace(";", ",").replace("\n", " "))
                sb.append("\r\n")
            }
            sb.append("\r\n")
        }

        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val fileName = "urizz_report_$stamp.csv"
        try {
            val savedTo: String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                }
                val uri = requireContext().contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Не удалось создать файл")
                requireContext().contentResolver.openOutputStream(uri)!!.use { out ->
                    out.write(sb.toString().toByteArray(Charsets.UTF_8))
                }
                "папка «Загрузки»"
            } else {
                val dir = requireContext().getExternalFilesDir(null)!!
                File(dir, fileName).writeText(sb.toString(), Charsets.UTF_8)
                dir.absolutePath
            }
            Toast.makeText(requireContext(), "Файл $fileName сохранён в $savedTo", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Ошибка экспорта: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // ==========================================
    // ЭКСПОРТ JSON БЭКАПА
    // ==========================================

    private fun exportBackup() {
        val root = org.json.JSONObject()
        root.put("app", "URIZZ WorkGuide")
        root.put("version", 5)
        root.put("created", SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()))

        val settings = org.json.JSONObject()
        settings.put("salary", prefs.getString(AppPrefs.KEY_SALARY, "28060"))
        settings.put("shifts_per_month", prefs.getString(AppPrefs.KEY_SHIFTS, "21"))
        settings.put("ndfl", prefs.getString(AppPrefs.KEY_NDFL, "13"))
        settings.put("shift_hours", prefs.getString(AppPrefs.KEY_SHIFT_HOURS, "8"))
        settings.put("entry_group_filter", prefs.getInt(AppPrefs.KEY_ENTRY_GROUP_FILTER, 0))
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
                l.put("qty", line.qty)
                l.put("comment", line.comment)
                lines.put(l)
            }
            d.put("works", lines)
            daysArray.put(d)
        }
        root.put("days", daysArray)

        val calendarArray = org.json.JSONArray()
        db.getAllCalendarDays().forEach { (date, isWork) ->
            val c = org.json.JSONObject()
            c.put("date", date)
            c.put("is_work", isWork)
            calendarArray.put(c)
        }
        root.put("calendar", calendarArray)

        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val fileName = "urizz_backup_$stamp.json"
        try {
            val savedTo: String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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
            Toast.makeText(requireContext(), "Копия $fileName сохранена в $savedTo", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Ошибка экспорта: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // ==========================================
    // ВОССТАНОВЛЕНИЕ ИЗ БЭКАПА
    // ==========================================

    private fun importBackup(uri: Uri) {
        try {
            val text = requireContext().contentResolver
                .openInputStream(uri)!!.bufferedReader().use { it.readText() }

            // Удаляем BOM, если он есть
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
                .setPositiveButton("Восстановить") { _, _ -> applyRestore(root) }
                .setNegativeButton("Отмена", null).show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Не удалось прочитать файл: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun applyRestore(root: org.json.JSONObject) {
        try {
            val writableDb = db.writableDatabase
            writableDb.beginTransaction()

            try {
                // 1. Настройки
                root.optJSONObject("settings")?.let { s ->
                    prefs.edit()
                        .putString(AppPrefs.KEY_SALARY, s.optString("salary", "28060"))
                        .putString(AppPrefs.KEY_SHIFTS, s.optString("shifts_per_month", "21"))
                        .putString(AppPrefs.KEY_NDFL, s.optString("ndfl", "13"))
                        .putString(AppPrefs.KEY_SHIFT_HOURS, s.optString("shift_hours", "8"))
                        .putInt(AppPrefs.KEY_ENTRY_GROUP_FILTER, s.optInt("entry_group_filter", 0))
                        .apply()
                }

                // 2. Работы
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

                // 3. Дни
                root.optJSONArray("days")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val d = arr.getJSONObject(i)
                        val quantities = mutableMapOf<Long, Double>()
                        val comments = mutableMapOf<Long, String>()
                        d.optJSONArray("works")?.let { lines ->
                            for (j in 0 until lines.length()) {
                                val l = lines.getJSONObject(j)
                                val workId = db.workIdByCode(l.getString("code")) ?: continue
                                quantities[workId] = l.optDouble("qty", 0.0)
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

                // 4. Календарь
                root.optJSONArray("calendar")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val c = arr.getJSONObject(i)
                        db.setWorkDay(c.getString("date"), c.optBoolean("is_work", false))
                    }
                }

                writableDb.setTransactionSuccessful()
            } finally {
                writableDb.endTransaction()
            }

            Toast.makeText(requireContext(), "Восстановление завершено", Toast.LENGTH_LONG).show()
            requireActivity().recreate() // Перезапуск для обновления всех экранов

        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Ошибка восстановления: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}

class DayAdapter(private val onClick: (DayRecord) -> Unit) : RecyclerView.Adapter<DayAdapter.DayHolder>() {

    private val items = mutableListOf<DayRecord>()

    fun submit(newItems: List<DayRecord>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    class DayHolder(val binding: ItemDayBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DayHolder {
        val binding = ItemDayBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return DayHolder(binding)
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: DayHolder, position: Int) {
        val day = items[position]
        val loc = Locale.forLanguageTag("ru")
        holder.binding.textDayDate.text = day.date
        holder.binding.textDaySummary.text = if (day.overtimeHours > 0) {
            String.format(loc, "Часы: %.2f · Переработка: %.2f ч", day.totalHours, day.overtimeHours)
        } else {
            String.format(loc, "Часы: %.2f", day.totalHours)
        }
        holder.binding.textDayEarnings.text = String.format(loc, "%,.0f ₽", day.earnings)
        holder.binding.root.setOnClickListener { onClick(day) }
    }
}