package com.kosmos86.urizzworkguide

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat



class DayDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_DATE = "date"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeApplier.apply(this)
        setContentView(R.layout.activity_day_detail)

        // Отступ под статус-бар, вырез и нижнюю панель жестов.
        // На Android 15+ setDecorFitsSystemWindows игнорируется, применяем отступы вручную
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
        findViewById<TextView>(R.id.text_detail_date).text = date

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
            findViewById<TextView>(R.id.text_detail_totals).text = totals.toString()

        }

        val lines = if (day != null) db.getDayWorks(day.id) else emptyList()
        val recycler = findViewById<RecyclerView>(R.id.recycler_detail)
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = LinesAdapter(lines)

        findViewById<Button>(R.id.button_edit_day).setOnClickListener {
            val intent = Intent(this, MainActivity::class.java)
            intent.putExtra("edit_date", date)
            intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP
            startActivity(intent)
            finish()
        }

        findViewById<Button>(R.id.button_copy_report).setOnClickListener {
            if (lines.isEmpty()) {
                Toast.makeText(this, "В дне нет работ", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val sb = StringBuilder()
            sb.append("Отчёт за ").append(date).append("\n")
            lines.forEach { line ->
                sb.append("• ")
                    .append(line.work.code)
                    .append(" ")
                    .append(line.work.name)
                    .append(" — ")
                    .append(formatQty(line.qty))
                    .append(if (line.qty % 1.0 == 0.0) " шт." else " вып.")
                if (line.comment.isNotBlank()) {
                    sb.append("\n   Комментарий: ").append(line.comment)
                }
                sb.append("\n")
            }

            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Отчёт", sb.toString()))
            Toast.makeText(this, "Отчёт скопирован", Toast.LENGTH_SHORT).show()
        }



        findViewById<Button>(R.id.button_delete_day).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Удалить день")
                .setMessage("Удалить все записи за $date?")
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
        PayCalc.fromPrefs(getSharedPreferences(SettingsFragment.PREFS_NAME, Context.MODE_PRIVATE))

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

    class LinesAdapter(private val items: List<DayWorkLine>) :
        RecyclerView.Adapter<LinesAdapter.LineHolder>() {

        class LineHolder(view: View) : RecyclerView.ViewHolder(view) {
            val code: TextView = view.findViewById(R.id.text_line_code)
            val name: TextView = view.findViewById(R.id.text_line_name)
            val comment: TextView = view.findViewById(R.id.text_line_comment)
            val result: TextView = view.findViewById(R.id.text_line_result)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LineHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_day_work, parent, false)
            return LineHolder(view)
        }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: LineHolder, position: Int) {
            val item = items[position]
            val loc = Locale.forLanguageTag("ru")
            holder.code.text = item.work.code
            holder.name.text = item.work.name
            holder.result.text = String.format(
                loc, "×%s = %.2f ч",
                if (item.qty % 1.0 == 0.0) item.qty.toInt().toString()
                else String.format(loc, "%.1f", item.qty),
                item.work.hours * item.qty
            )
            if (item.comment.isNotBlank()) {
                holder.comment.visibility = View.VISIBLE
                holder.comment.text = item.comment
            } else {
                holder.comment.visibility = View.GONE
            }

        }
    }
}
