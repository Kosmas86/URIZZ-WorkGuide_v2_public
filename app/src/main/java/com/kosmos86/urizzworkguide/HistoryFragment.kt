package com.kosmos86.urizzworkguide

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
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryFragment : Fragment() {

    private lateinit var db: DbHelper
    private lateinit var adapter: DayAdapter

    // Настройки расчётов живут в общих prefs — бэкап читает и восстанавливает их
    private val prefs by lazy {
        requireActivity().getSharedPreferences(
            AppPrefs.PREFS_NAME, Context.MODE_PRIVATE
        )
    }

    // Выбор JSON-файла для восстановления
    private val pickBackup =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) importBackup(uri)
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_history, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = DbHelper(requireContext())

        val recycler = view.findViewById<RecyclerView>(R.id.recycler_days)
        adapter = DayAdapter { day ->
            val intent = Intent(requireContext(), DayDetailActivity::class.java)
            intent.putExtra(DayDetailActivity.EXTRA_DATE, day.date)
            startActivity(intent)
        }
        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.adapter = adapter

        view.findViewById<Button>(R.id.button_export).setOnClickListener { exportCsv() }
        view.findViewById<Button>(R.id.button_backup).setOnClickListener { exportBackup() }
        view.findViewById<Button>(R.id.button_restore).setOnClickListener { pickBackup.launch("*/*") }
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        val days = db.getAllDays()
        adapter.submit(days)
        view?.findViewById<TextView>(R.id.text_empty)?.visibility =
            if (days.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun exportCsv() {
        val days = db.getAllDays()
        if (days.isEmpty()) {
            Toast.makeText(requireContext(), "Нет данных для экспорта", Toast.LENGTH_SHORT).show()
            return
        }

        val loc = Locale.forLanguageTag("ru")
        val sb = StringBuilder()
        sb.append("\uFEFF") // BOM: чтобы Excel понял кириллицу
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
                val uri = requireContext().contentResolver
                    .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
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

    private fun exportBackup() {
        val root = org.json.JSONObject()
        root.put("app", "URIZZ WorkGuide")
        root.put("version", 5) // Подняли версию, так как изменили структуру
        root.put("created", SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()))

        // Настройки расчётов
        val settings = org.json.JSONObject()
        settings.put("salary", prefs.getString(AppPrefs.KEY_SALARY, "28060"))
        settings.put("shifts_per_month", prefs.getString(AppPrefs.KEY_SHIFTS, "21"))
        settings.put("ndfl", prefs.getString(AppPrefs.KEY_NDFL, "13"))
        settings.put("shift_hours", prefs.getString(AppPrefs.KEY_SHIFT_HOURS, "8"))
        // ДОБАВЛЕНО: сохраняем выбранный фильтр работ
        settings.put("entry_group_filter", prefs.getInt(AppPrefs.KEY_ENTRY_GROUP_FILTER, 0))
        root.put("settings", settings)

        val worksArray = org.json.JSONArray()
        db.getAllWorks().forEach { work ->
            val w = org.json.JSONObject()
            w.put("code", work.code)
            w.put("name", work.name)
            w.put("hours", work.hours)
            // ИСПРАВЛЕНО: сохраняем как 1 или 0, а не true/false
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
                val uri = requireContext().contentResolver
                    .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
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

    private fun importBackup(uri: Uri) {
        try {
            val text = requireContext().contentResolver
                .openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val root = org.json.JSONObject(text)
            if (root.optString("app") != "URIZZ WorkGuide") {
                Toast.makeText(requireContext(), "Это не файл бэкапа URIZZ", Toast.LENGTH_LONG).show()
                return
            }
            val daysCount = root.optJSONArray("days")?.length() ?: 0
            AlertDialog.Builder(requireContext())
                .setTitle("Восстановление")
                .setMessage(
                    "Бэкап от ${root.optString("created")}, дней в файле: $daysCount.\n\n" +
                            "Дни с совпадающими датами будут перезаписаны. Продолжить?"
                )
                .setPositiveButton("Восстановить") { _, _ -> applyRestore(root) }
                .setNegativeButton("Отмена", null)
                .show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Не удалось прочитать файл: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun applyRestore(root: org.json.JSONObject) {
        try {
            // 1. Настройки расчётов
            root.optJSONObject("settings")?.let { s ->
                prefs.edit()
                    .putString(AppPrefs.KEY_SALARY, s.optString("salary", "28060"))
                    .putString(AppPrefs.KEY_SHIFTS, s.optString("shifts_per_month", "21"))
                    .putString(AppPrefs.KEY_NDFL, s.optString("ndfl", "13"))
                    .putString(AppPrefs.KEY_SHIFT_HOURS, s.optString("shift_hours", "8"))
                    // ДОБАВЛЕНО: восстанавливаем фильтр работ
                    .putInt(AppPrefs.KEY_ENTRY_GROUP_FILTER, s.optInt("entry_group_filter", 0))
                    .apply()
            }

            // 2. Работы: обновление по коду или добавление новых
            root.optJSONArray("works")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val w = arr.getJSONObject(i)
                    db.upsertWorkByCode(
                        code = w.getString("code"),
                        name = w.getString("name"),
                        hours = w.getDouble("hours"),
                        // ИСПРАВЛЕНО: поддержка как нового формата (1/0), так и старого (true/false)
                        isFavorite = w.optInt("is_favorite", 0) == 1 || w.optBoolean("is_favorite", false),
                        sortOrder = w.optInt("sort_order", 0),
                        instruction = w.optString("instruction", "")
                    )
                }
            }

            // 3. Дни: перезапись по дате, коды работ переводим в id
            root.optJSONArray("days")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val d = arr.getJSONObject(i)
                    val quantities = mutableMapOf<Long, Double>()
                    val comments = mutableMapOf<Long, String>()
                    d.optJSONArray("works")?.let { lines ->
                        for (j in 0 until lines.length()) {
                            val l = lines.getJSONObject(j)
                            val workId = db.workIdByCode(l.getString("code")) ?: continue
                            quantities[workId] = l.getDouble("qty")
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
                        totalHours = d.getDouble("total_hours"),
                        earnings = d.getDouble("earnings"),
                        overtimeHours = d.getDouble("overtime_hours")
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

            Toast.makeText(requireContext(), "Восстановление завершено", Toast.LENGTH_LONG).show()
            // 5. Обновить список истории
            load()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Ошибка восстановления: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

class DayAdapter(private val onClick: (DayRecord) -> Unit) :
    RecyclerView.Adapter<DayAdapter.DayHolder>() {

    private val items = mutableListOf<DayRecord>()

    fun submit(newItems: List<DayRecord>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    class DayHolder(view: View) : RecyclerView.ViewHolder(view) {
        val date: TextView = view.findViewById(R.id.text_day_date)
        val summary: TextView = view.findViewById(R.id.text_day_summary)
        val earnings: TextView = view.findViewById(R.id.text_day_earnings)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DayHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_day, parent, false)
        return DayHolder(view)
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: DayHolder, position: Int) {
        val day = items[position]
        val loc = Locale.forLanguageTag("ru")
        holder.date.text = day.date
        holder.summary.text = if (day.overtimeHours > 0) {
            String.format(loc, "Часы: %.2f · Переработка: %.2f ч", day.totalHours, day.overtimeHours)
        } else {
            String.format(loc, "Часы: %.2f", day.totalHours)
        }
        holder.earnings.text = String.format(loc, "%,.0f ₽", day.earnings)
        holder.itemView.setOnClickListener { onClick(day) }
    }
}
}
