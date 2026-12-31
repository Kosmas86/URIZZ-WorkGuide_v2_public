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
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.kosmos86.urizzworkguide.databinding.ActivityDayDetailBinding
import com.kosmos86.urizzworkguide.databinding.ItemDayWorkBinding
import java.time.LocalDate
import java.util.Locale

class DayDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_DATE = "date"
    }

    private lateinit var binding: ActivityDayDetailBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeApplier.apply(this)
        super.onCreate(savedInstanceState)
        binding = ActivityDayDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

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

        setTitle("День")
        val date = intent.getStringExtra(EXTRA_DATE) ?: ""
        val db = DbHelper.get(this)
        val day = db.getDay(date)
        binding.textDetailDate.text = Fmt.dateRu(date)

        if (day != null) {
            val p = pay(date)
            val loc = Locale.forLanguageTag("ru")
            val inNorm = minOf(day.totalHours, p.shiftHours)
            val over = (day.totalHours - p.shiftHours).coerceAtLeast(0.0)
            val deficit = (p.shiftHours - day.totalHours).coerceAtLeast(0.0)

            val totals = StringBuilder()
            totals.append(String.format(loc, "Часы: %.2f", day.totalHours))
            totals.append(String.format(loc, "\nНорма: %.2f ч из %s — %,.2f ₽", inNorm, Fmt.hours(p.shiftHours), inNorm * PayCalc.normHour(p)))
            if (over > 0) totals.append(String.format(loc, "\nПереработка: %.2f ч — +%,.2f ₽", over, over * PayCalc.overHour(p)))
            if (deficit > 0) totals.append(String.format(loc, "\nНедобор: %.2f ч — −%,.2f ₽", deficit, deficit * PayCalc.normHour(p)))

            // Зачёт закрытого месяца: сколько часов добрано из переработки,
            // сколько недобора осталось непокрытым и итог дня после зачёта
            val dayDate = Fmt.parse(date) ?: LocalDate.now()
            val closed = MonthSettle.isClosed(dayDate.year, dayDate.monthValue, LocalDate.now())
            var shownEarnings = day.earnings
            if (closed) {
                val monthDays = db.getDaysBetween(
                    dayDate.withDayOfMonth(1).toString(),
                    dayDate.withDayOfMonth(dayDate.lengthOfMonth()).toString()
                )
                val s = MonthSettle.settle(monthDays, p, LocalDate.now())
                val covered = s.coveredByDay[day.id]
                val uncovered = s.uncoveredByDay[day.id]
                if (covered != null) {
                    totals.append(String.format(loc, "\nДобрано из переработки: %.2f ч — день учтён как полная смена", covered))
                }
                if (uncovered != null) {
                    totals.append(String.format(loc, "\nНедобор не покрыт переработкой: %.2f ч — −%,.2f ₽ (справочно, уже не в итогах)", uncovered, uncovered * PayCalc.normHour(p)))
                }
                shownEarnings = s.adjustments[day.id] ?: day.earnings
            }

            totals.append(String.format(loc, "\nИтого начислено: %,.2f ₽", shownEarnings))
            totals.append(String.format(loc, "\nНа руки (−%.0f%%): %,.2f ₽", p.ndfl * 100, PayCalc.net(p, shownEarnings)))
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
                sb.append("• ").append(line.work.code).append(" ").append(line.work.name).append(" — ")
                    .append(Fmt.qty(line.qty)).append("")
                if (line.comment.isNotBlank()) sb.append("\n   Комментарий: ").append(line.comment)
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
                .setNegativeButton("Отмена", null).show()
        }
    }

    // Настройки берутся на дату просматриваемого дня (settings_history),
    // а не текущие prefs — редактирование прошлого месяца не завязано на новые оклады
    private fun pay(date: String): PayCalc.Params =
        PayCalc.paramsForDate(
            DbHelper.get(this),
            getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE),
            Fmt.parse(date) ?: LocalDate.now()
        )

    // ==========================================
    // АДАПТЕР СПИСКА РАБОТ ДНЯ (ListAdapter + DiffUtil)
    // ==========================================
    class LinesAdapter(items: List<DayWorkLine>) :
        ListAdapter<DayWorkLine, LinesAdapter.LineHolder>(LineDiffCallback) {

        init {
            submitList(items)
        }

        class LineHolder(val binding: ItemDayWorkBinding) :
            RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LineHolder {
            val binding = ItemDayWorkBinding.inflate(
                LayoutInflater.from(parent.context), parent, false
            )
            return LineHolder(binding)
        }

        override fun onBindViewHolder(holder: LineHolder, position: Int) {
            val item = getItem(position)
            val loc = Locale.forLanguageTag("ru")
            holder.binding.textLineCode.text = item.work.code
            holder.binding.textLineName.text = item.work.name
            holder.binding.textLineResult.text = String.format(
                loc, "×%s = %.2f ч",
                item.qty.toInt().toString(),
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
