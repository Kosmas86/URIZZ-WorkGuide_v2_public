package com.kosmos86.urizzworkguide

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.kosmos86.urizzworkguide.databinding.ItemDayBinding
import java.util.Locale

// ==========================================
// АДАПТЕР ДЛЯ СПИСКА ДНЕЙ (ListAdapter + DiffUtil)
// Живой месяц: +переработка / −недобор как дельта к начислению.
// Закрытый месяц: строка дня показывает начисление ПОСЛЕ зачёта
// (день мог быть добан переработкой — см. MonthSettle).
// ==========================================
class DayAdapter(
    private val onClick: (DayRecord) -> Unit,
    private val overtimeEarning: (DayRecord) -> Double,
    private val normHours: () -> Double
) : ListAdapter<DayRecord, DayAdapter.DayHolder>(DayDiffCallback) {

    // Информация о днях от ViewModel (зачёт закрытых месяцев)
    private var info: Map<Long, DayCardInfo> = emptyMap()

    fun submitDays(days: List<DayRecord>, newInfo: Map<Long, DayCardInfo>) {
        info = newInfo
        submitList(days)
        notifyDataSetChanged()
    }

    class DayHolder(val binding: ItemDayBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DayHolder {
        val binding = ItemDayBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return DayHolder(binding)
    }

    override fun onBindViewHolder(holder: DayHolder, position: Int) {
        val day = currentList[position]
        val loc = Locale.forLanguageTag("ru")
        val card = info[day.id] ?: DayCardInfo()

        holder.binding.textDayDate.text = Fmt.dateRu(day.date)

        holder.binding.textDaySummary.text = when {
            // Закрытый месяц: день добит переработкой до полной нормы
            card.coveredHours != null ->
                String.format(loc, "Часы: %.2f · Добрано переработкой: %.2f ч", day.totalHours, card.coveredHours)
            // Закрытый месяц: переработка дня изъята зачётом на покрытие недобора
            card.strippedHours != null ->
                String.format(loc, "Часы: %.2f · Переработка учтена зачётом: %.2f ч", day.totalHours, card.strippedHours)
            // Закрытый месяц: недобор остался непокрытым
            card.closedMonth && card.uncoveredHours != null ->
                String.format(loc, "Часы: %.2f · Недобор: %.2f ч", day.totalHours, card.uncoveredHours)
            day.overtimeHours > 0 ->
                String.format(loc, "Часы: %.2f · Переработка: %.2f ч", day.totalHours, day.overtimeHours)
            else ->
                String.format(loc, "Часы: %.2f", day.totalHours)
        }

        // Цвет часов: зелёный — норма или больше (в т. ч. добранный переработкой день),
        // красный — недобор, нейтральный — день не отмечен (0 часов)
        val norm = normHours()
        val effectiveHours = if (card.coveredHours != null) norm else day.totalHours
        holder.binding.textDaySummary.setTextColor(
            when {
                effectiveHours >= norm -> MaterialColors.getColor(holder.binding.root, R.attr.statusOk)
                day.totalHours > 0.0 -> MaterialColors.getColor(holder.binding.root, R.attr.statusBad)
                else -> MaterialColors.getColor(
                    holder.binding.root,
                    com.google.android.material.R.attr.colorOnSurfaceVariant
                )
            }
        )

        val dayAmount = overtimeEarning(day)
        if (card.closedMonth) {
            // Закрытый месяц: показываем начисление дня ПОСЛЕ зачёта — обычной суммой, без знака
            holder.binding.textDayEarnings.text = "${Fmt.money(dayAmount)} ₽"

            // Цвет суммы: зелёный — день добит зачётом, красный — недобор не покрыт,
            // нейтральный — обычный день (полная смена или без корректировок)
            val earningsColor: Int = when {
                card.coveredHours != null -> MaterialColors.getColor(holder.binding.root, R.attr.statusOk)
                card.uncoveredHours != null -> MaterialColors.getColor(holder.binding.root, R.attr.statusBad)
                else -> MaterialColors.getColor(
                    holder.binding.root,
                    com.google.android.material.R.attr.colorOnSurfaceVariant
                )
            }
            holder.binding.textDayEarnings.setTextColor(earningsColor)
        } else {
            // Живой месяц: дельта к начислению, как раньше
            holder.binding.textDayEarnings.text = when {
                dayAmount > 0 -> "+${Fmt.money(dayAmount)} ₽"
                dayAmount < 0 -> "-${Fmt.money(-dayAmount)} ₽"
                else -> "—"
            }
            // Сумма окрашена в цвет часов: минус (недобор) — красный,
            // плюс (переработка) — свой коричневый absenceText, без суммы — нейтральный
            val deltaColor: Int = when {
                dayAmount > 0 -> MaterialColors.getColor(holder.binding.root, R.attr.absenceText)
                dayAmount < 0 -> MaterialColors.getColor(holder.binding.root, R.attr.statusBad)
                else -> MaterialColors.getColor(
                    holder.binding.root,
                    com.google.android.material.R.attr.colorOnSurfaceVariant
                )
            }
            holder.binding.textDayEarnings.setTextColor(deltaColor)
        }

        holder.binding.root.setOnClickListener { onClick(day) }
    }

    object DayDiffCallback : DiffUtil.ItemCallback<DayRecord>() {
        override fun areItemsTheSame(oldItem: DayRecord, newItem: DayRecord): Boolean =
            oldItem.id == newItem.id
        override fun areContentsTheSame(oldItem: DayRecord, newItem: DayRecord): Boolean =
            oldItem == newItem
    }
}
