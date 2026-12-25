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
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.kosmos86.urizzworkguide.databinding.ActivityYearlyReportBinding
import com.kosmos86.urizzworkguide.databinding.ItemReportRowBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class YearlyReportActivity : AppCompatActivity() {

    private var _binding: ActivityYearlyReportBinding? = null
    private val binding get() = _binding!!

    private lateinit var adapter: ReportAdapter
    private val viewModel: YearReportViewModel by viewModels()

    private val prefs by lazy {
        getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeApplier.apply(this)
        _binding = ActivityYearlyReportBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Отступы под статус-бар и панель навигации — как в DayDetailActivity
        val content = findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(content) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.statusBars() or
                        WindowInsetsCompat.Type.displayCutout() or
                        WindowInsetsCompat.Type.navigationBars()
            )
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }

        adapter = ReportAdapter { PayCalc.displayAmount(prefs, it) }
        binding.recyclerReport.layoutManager = LinearLayoutManager(this)
        binding.recyclerReport.adapter = adapter

        binding.btnBack.setOnClickListener { finish() }
        binding.btnPrevYear.setOnClickListener { viewModel.shiftYear(-1) }
        binding.btnNextYear.setOnClickListener { viewModel.shiftYear(1) }
        binding.btnMenu.setOnClickListener { askExportType() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { st ->
                    binding.textYear.text = st.year.toString()
                    adapter.submit(st.rows, st.total)
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        _binding = null
    }

    // ==========================================
    // ЭКСПОРТ: вилка «подробный / сводная таблица»
    // ==========================================
    private fun askExportType() {
        val options = arrayOf(
            "Подробный отчёт — все смены и работы за год",
            "Сводная таблица — 13 строк «месяц → дни, часы, доход»"
        )
        AlertDialog.Builder(this)
            .setTitle("Экспорт за ${viewModel.state.value.year} год")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> prepareDetailedExport()
                    1 -> exportSummary()
                }
            }
            .show()
    }

    // ---- Подробный Excel (тот же экспорт, что в «Истории», за год из шапки) ----
    private fun prepareDetailedExport() {
        ensureIdentity { fio, tab ->
            lifecycleScope.launch {
                try {
                    val count = viewModel.exportDetailedExcel(fio, tab)
                    if (count == 0) {
                        Toast.makeText(this@YearlyReportActivity,
                            "Нет данных за ${viewModel.state.value.year} год", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this@YearlyReportActivity,
                            "Excel-файл сохранен в папке «Загрузки»", Toast.LENGTH_LONG).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(this@YearlyReportActivity,
                        "Ошибка: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // ---- Сводная таблица в CSV (13 строк) с сохранением в «Загрузки» и шторкой ----
    private fun exportSummary() {
        lifecycleScope.launch {
            val body = withContext(Dispatchers.IO) { viewModel.buildSummaryCsv() }
            if (body == null) {
                Toast.makeText(this@YearlyReportActivity,
                    "Нет данных за ${viewModel.state.value.year} год", Toast.LENGTH_SHORT).show()
                return@launch
            }

            val fileName = "urizz_year_report_${viewModel.state.value.year}_${Fmt.stamp()}.csv"
            try {
                val uri = withContext(Dispatchers.IO) { writeCsvFile(body, fileName) }
                Toast.makeText(this@YearlyReportActivity,
                    "Файл $fileName сохранён в папке «Загрузки»", Toast.LENGTH_LONG).show()
                offerShare(uri, "text/csv")
            } catch (e: Exception) {
                Toast.makeText(this@YearlyReportActivity,
                    "Ошибка экспорта: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun writeCsvFile(body: String, fileName: String): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/csv")
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Не удалось создать файл")
            contentResolver.openOutputStream(uri)!!.use { out ->
                out.write(body.toByteArray(Charsets.UTF_8))
            }
            return uri
        } else {
            val dir = getExternalFilesDir(null)!!
            val file = File(dir, fileName)
            file.writeText(body, Charsets.UTF_8)
            return androidx.core.content.FileProvider.getUriForFile(
                this, "$packageName.fileprovider", file
            )
        }
    }

    private fun offerShare(uri: Uri, mimeType: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(intent, "Отправить отчёт"))
        } catch (e: Exception) {
            Toast.makeText(this, "Не удалось открыть меню отправки", Toast.LENGTH_SHORT).show()
        }
    }

    // ==========================================
    // ФИО + ТАБЕЛЬНЫЙ НОМЕР (как в «Истории»)
    // ==========================================
    private fun ensureIdentity(onReady: (String, String) -> Unit) {
        val fio = PreferencesHelper.getUserFio(prefs)
        val tab = PreferencesHelper.getUserTableNum(prefs)
        if (fio != "Сотрудник" && fio.isNotBlank() && tab.isNotBlank()) { onReady(fio, tab); return }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(64, 16, 64, 0)
        }
        val fioInput = EditText(this).apply {
            hint = "Иванов Иван Иванович"
            setText(if (fio == "Сотрудник") "" else fio)
        }
        val tabInput = EditText(this).apply {
            hint = "Табельный номер"
            setText(tab)
        }
        container.addView(fioInput)
        container.addView(tabInput)

        AlertDialog.Builder(this)
            .setTitle("ФИО и табельный номер")
            .setMessage("Нужны для отчёта что бы понимать, чей это день")
            .setView(container)
            .setPositiveButton("Сохранить и продолжить") { _, _ ->
                val newFio = fioInput.text.toString().trim()
                val newTab = tabInput.text.toString().trim()
                if (newFio.isEmpty() || newTab.isEmpty()) {
                    Toast.makeText(this, "Заполните и ФИО, и табельный номер", Toast.LENGTH_LONG).show()
                    ensureIdentity(onReady)
                    return@setPositiveButton
                }
                PreferencesHelper.setUserFio(prefs, newFio)
                PreferencesHelper.setUserTableNum(prefs, newTab)
                onReady(newFio, newTab)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}

// ==========================================
// АДАПТЕР ТАБЛИЦЫ — без изменений
// ==========================================
class ReportAdapter(private val display: (Double) -> Double) : RecyclerView.Adapter<ReportAdapter.RowHolder>() {


    private val regular = mutableListOf<ReportRow>()
    private var total: ReportRow? = null


    fun submit(rows: List<ReportRow>, total: ReportRow?) {
        regular.clear()
        regular.addAll(rows)
        this.total = total
        notifyDataSetChanged()
    }

    class RowHolder(val binding: ItemReportRowBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder =
        RowHolder(ItemReportRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = regular.size + (if (total != null) 1 else 0)

    override fun onBindViewHolder(holder: RowHolder, position: Int) {
        val row = if (position < regular.size) regular[position] else total!!
        val isTotal = row.monthNum == 0

        holder.binding.textRowMonth.text = row.title
        holder.binding.textRowDays.text = if (row.days > 0) row.days.toString() else "—"
        holder.binding.textRowHours.text = if (row.hours > 0.0) Fmt.hours(row.hours) else "—"
        holder.binding.textRowIncome.text = if (row.earnings != 0.0) Fmt.money(display(row.earnings)) else "—"

        // Итоговая строка — жирная
        val style = if (isTotal) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL
        holder.binding.textRowMonth.setTypeface(null, style)
        holder.binding.textRowDays.setTypeface(null, style)
        holder.binding.textRowHours.setTypeface(null, style)
        holder.binding.textRowIncome.setTypeface(null, style)
    }
}
