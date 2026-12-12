package com.kosmos86.urizzworkguide

import android.content.Context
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
) : ListAdapter<CalendarCell, CalendarAdapter.CellHolder>(CalendarDiffCallback) {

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
            binding.root.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            binding.root.setOnClickListener(null)
        }

        fun bindDay(cell: CalendarCell.Day, onClick: (LocalDate, Int) -> Unit) {
            val context = binding.root.context
            binding.root.text = cell.date.dayOfMonth.toString()

            val accent = MaterialColors.getColor(binding.root, AppCompatR.attr.colorPrimary, 0)
            val accentText = MaterialColors.getColor(binding.root, MaterialR.attr.colorOnPrimary, 0)
            val textSecondary = MaterialColors.getColor(binding.root, MaterialR.attr.colorOnSurfaceVariant, 0)
            val tile = context.getColor(R.color.tile_bg)
            val markedText = context.getColor(R.color.absence_text)
            val sick = context.getColor(R.color.absence)

            when (cell.state) {
                2 -> {
                    binding.root.setBackgroundColor(sick)
                    binding.root.setTextColor(markedText)
                    binding.root.setTypeface(null, Typeface.BOLD)
                }
                1 -> {
                    binding.root.setBackgroundColor(accent)
                    binding.root.setTextColor(accentText)
                    binding.root.setTypeface(null, Typeface.BOLD)
                }
                else -> {
                    binding.root.setBackgroundColor(tile)
                    binding.root.setTextColor(textSecondary)
                    binding.root.setTypeface(null, Typeface.NORMAL)
                }
            }

            binding.root.setOnClickListener { onClick(cell.date, cell.state) }
        }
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