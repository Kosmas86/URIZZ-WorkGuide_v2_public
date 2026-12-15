package com.kosmos86.urizzworkguide

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.kosmos86.urizzworkguide.databinding.ActivityDayDetailBinding
import com.kosmos86.urizzworkguide.databinding.ItemDayWorkBinding
import java.util.Locale
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter

class DayDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_DATE = "date"
    }

    private lateinit var binding: ActivityDayDetailBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeApplier.apply(this)

        binding = ActivityDayDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Отступ под статус-бар, вырез и нижнюю панель жестов
        val content = findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(content) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.statusBars()
                        or WindowInsetsCompat.Type.displayCutout()
                        or WindowInsetsCompat.Type.navigationBars()
            )
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }

        setTitle("День")

        val date = intent.getStringExtra(EXTRA_DATE) ?: ""
        val db = DbHelper(this)
        val day = db.getDay(date)
// Отображаем дату в удобном формате, но переменная date остаётся в ISO для запросов
        binding.textDetailDate.text = Fmt.dateRu(date)

        if (day != null) {
            val p = pay()
            val loc = Locale.forLanguageTag("ru")
            val inNorm = minOf(day.totalHours, p.shiftHours)
            val over = (day.totalHours - p.shiftHours).coerceAtLeast(0.0)
            val deficit = (p.shiftHours - day.totalHours).coerceAtLeast(0.0)

            val totals = StringBuilder()
            totals.append(String.format(loc, "Часы: %.2f", day.totalHours))
            totals.append(
                String.format(
                    loc, "\nНорма: %.2f ч из %s — %,.0f ₽",
                    inNorm, formatHours(p.shiftHours), inNorm * PayCalc.normHour(p)
                )
            )
            if (over > 0) {
                totals.append(
                    String.format(
                        loc, "\nПереработка: %.2f ч — +%,.0f ₽",
                        over, over * PayCalc.overHour(p)
                    )
                )
            }
            if (deficit > 0) {
                totals.append(
                    String.format(
                        loc, "\nНедобор: %.2f ч — −%,.0f ₽",
                        deficit, deficit * PayCalc.normHour(p)
                    )
                )
            }
            totals.append(String.format(loc, "\nИтого начислено: %,.0f ₽", day.earnings))
            totals.append(String.format(loc, "\nНа руки (−%.0f%%): %,.0f ₽", p.ndfl * 100, PayCalc.net(p, day.earnings)))
            binding.textDetailTotals.text = totals.toString()
        }

        val lines = if (day != null) db.getDayWorks(day.id) else emptyList()

        binding.recyclerDetail.layoutManager = LinearLayoutManager(this)
        binding.recyclerDetail.adapter = LinesAdapter(lines)

        binding.buttonEditDay.setOnClickListener {
            val intent = Intent(this, MainActivity::class.java)
            intent.putExtra("edit_date", date)
            intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP
            startActivity(intent)
            finish()
        }

        binding.buttonCopyReport.setOnClickListener {
            if (lines.isEmpty()) {
                Toast.makeText(this, "В дне нет работ", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val sb = StringBuilder()
            sb.append("Отчёт за ").append(Fmt.dateRu(date)).append("\n")
            lines.forEach { line ->
                sb.append("• ")
                    .append(line.work.code)
                    .append(" ")
                    .append(line.work.name)
                    .append(" — ")
                    .append(formatQty(line.qty))
                    .append(if (line.qty % 1.0 == 0.0) "  " else "  ")
                if (line.comment.isNotBlank()) {
                    sb.append("\n   Комментарий: ").append(line.comment)
                }
                sb.append("\n")
            }

            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Отчёт", sb.toString()))
            Toast.makeText(this, "Отчёт скопирован", Toast.LENGTH_SHORT).show()
        }

        binding.buttonDeleteDay.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Удалить день")
                .setMessage("Удалить все записи за ${Fmt.dateRu(date)}?")
                .setPositiveButton("Удалить") { _, _ ->
                    db.deleteDay(date)
                    Toast.makeText(this, "День удалён", Toast.LENGTH_SHORT).show()
                    finish()
                }
                .setNegativeButton("Отмена", null)
                .show()
        }
    }

    private fun pay(): PayCalc.Params =
        PayCalc.fromPrefs(getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE))

    private fun formatHours(value: Double): String {
        val loc = Locale.forLanguageTag("ru")
        return if (value % 1.0 == 0.0) value.toInt().toString()
        else String.format(loc, "%.2f", value)
    }

    private fun formatQty(value: Double): String {
        val loc = Locale.forLanguageTag("ru")
        return if (value % 1.0 == 0.0) value.toInt().toString()
        else String.format(loc, "%.1f", value)
    }

    // Обновленный адаптер под ViewBinding
    class LinesAdapter(items: List<DayWorkLine>) :
        ListAdapter<DayWorkLine, LinesAdapter.LineHolder>(LineDiffCallback) {

        init {
            submitList(items)
        }

        class LineHolder(val binding: ItemDayWorkBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LineHolder {
            val binding = ItemDayWorkBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return LineHolder(binding)
        }

        override fun onBindViewHolder(holder: LineHolder, position: Int) {
            val item = getItem(position)
            val loc = Locale.forLanguageTag("ru")
            holder.binding.textLineCode.text = item.work.code
            holder.binding.textLineName.text = item.work.name
            holder.binding.textLineResult.text = String.format(
                loc, "×%s = %.2f ч",
                if (item.qty % 1.0 == 0.0) item.qty.toInt().toString()
                else String.format(loc, "%.1f", item.qty),
                item.work.hours * item.qty
            )
            if (item.comment.isNotBlank()) {
                holder.binding.textLineComment.visibility = View.VISIBLE
                holder.binding.textLineComment.text = item.comment
            } else {
                holder.binding.textLineComment.visibility = View.GONE
            }
        }

        object LineDiffCallback : DiffUtil.ItemCallback<DayWorkLine>() {
            override fun areItemsTheSame(oldItem: DayWorkLine, newItem: DayWorkLine): Boolean {
                return oldItem.work.id == newItem.work.id
            }

            override fun areContentsTheSame(oldItem: DayWorkLine, newItem: DayWorkLine): Boolean {
                return oldItem == newItem
            }
        }
    }
}