package com.kosmos86.urizzworkguide

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.kosmos86.urizzworkguide.databinding.ItemCalendarCellBinding
import java.time.LocalDate
import androidx.appcompat.R as AppCompatR
import com.google.android.material.R as MaterialR

// Модель ячейки календаря
sealed class CalendarCell {
    data object Empty : CalendarCell()
    data class Day(val date: LocalDate, val state: Int) : CalendarCell()
}

class CalendarAdapter(
    private val onDayClick: (LocalDate, Int) -> Unit
) : ListAdapter<CalendarCell, CalendarAdapter.CellHolder>(CellHolder.CalendarDiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CellHolder {
        val binding = ItemCalendarCellBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return CellHolder(binding)
    }

    override fun onBindViewHolder(holder: CellHolder, position: Int) {
        when (val cell = getItem(position)) {
            is CalendarCell.Empty -> holder.bindEmpty()
            is CalendarCell.Day -> holder.bindDay(cell, onDayClick)
        }
    }

    class CellHolder(val binding: ItemCalendarCellBinding) : RecyclerView.ViewHolder(binding.root) {

        fun bindEmpty() {
            binding.root.text = ""
            binding.root.background = null
            binding.root.setOnClickListener(null)
        }

        fun bindDay(cell: CalendarCell.Day, onClick: (LocalDate, Int) -> Unit) {
            binding.root.text = cell.date.dayOfMonth.toString()

            val accent = MaterialColors.getColor(binding.root, AppCompatR.attr.colorPrimary, 0)
            val accentText = MaterialColors.getColor(binding.root, MaterialR.attr.colorOnPrimary, 0)
            val textSecondary = MaterialColors.getColor(binding.root, MaterialR.attr.colorOnSurfaceVariant, 0)
            val tile = MaterialColors.getColor(binding.root, R.attr.tileBg, 0)
            val markedText = MaterialColors.getColor(binding.root, R.attr.absenceText, 0)
            val sick = MaterialColors.getColor(binding.root, R.attr.absence, 0)
            val shadow = MaterialColors.getColor(binding.root, R.attr.shadowColor, 0)

            val fill: Int
            val text: Int
            when (cell.state) {
                2 -> { fill = sick; text = markedText }
                1 -> { fill = accent; text = accentText }
                else -> { fill = tile; text = textSecondary }
            }

            binding.root.background = CellBackgrounds.dayCell(binding.root.context, fill, shadow)
            binding.root.setTextColor(text)
            binding.root.setTypeface(null, if (cell.state == 0) Typeface.NORMAL else Typeface.BOLD)

            binding.root.setOnClickListener { onClick(cell.date, cell.state) }
        }


        object CalendarDiffCallback : DiffUtil.ItemCallback<CalendarCell>() {
            override fun areItemsTheSame(oldItem: CalendarCell, newItem: CalendarCell): Boolean {
                return when {
                    oldItem is CalendarCell.Empty && newItem is CalendarCell.Empty -> true
                    oldItem is CalendarCell.Day && newItem is CalendarCell.Day -> oldItem.date == newItem.date
                    else -> false
                }
            }

            override fun areContentsTheSame(oldItem: CalendarCell, newItem: CalendarCell): Boolean {
                return oldItem == newItem
            }
        }
    }
}
