package com.kosmos86.urizzworkguide

import android.content.ContentValues
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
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
