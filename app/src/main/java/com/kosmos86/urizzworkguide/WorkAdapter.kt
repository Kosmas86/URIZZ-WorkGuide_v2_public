package com.kosmos86.urizzworkguide

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.kosmos86.urizzworkguide.databinding.ItemAddWorkBinding
import com.kosmos86.urizzworkguide.databinding.ItemEditWorkBinding
import com.kosmos86.urizzworkguide.databinding.ItemGroupHeaderBinding
import com.kosmos86.urizzworkguide.databinding.ItemWorkBinding
import java.util.Locale

sealed class Row {
    data class Header(val title: String) : Row()
    data class WorkRow(val work: Work, val qty: Double, val comment: String = "") : Row()
    data object AddWork : Row()
    data object EditWork : Row()
}

class WorkAdapter(private val listener: Listener) :
    ListAdapter<Row, RecyclerView.ViewHolder>(RowDiffCallback) {

    interface Listener {
        fun onQtyClicked(workId: Long, delta: Int)
        fun onQtyEditClicked(workId: Long)
        fun onFavoriteClicked(workId: Long)
        fun onInfoClicked(workId: Long)
        fun onCommentClicked(workId: Long)
        fun onAddWorkClicked()
        fun onEditWorkClicked()
    }

    override fun getItemViewType(position: Int) = when (getItem(position)) {
        is Row.Header -> 0
        is Row.WorkRow -> 1
        is Row.AddWork -> 2
        is Row.EditWork -> 3
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            0 -> HeaderHolder(ItemGroupHeaderBinding.inflate(inflater, parent, false))
            1 -> WorkHolder(ItemWorkBinding.inflate(inflater, parent, false))
            2 -> AddWorkHolder(ItemAddWorkBinding.inflate(inflater, parent, false))
            else -> EditWorkHolder(ItemEditWorkBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = getItem(position)) {
            is Row.Header -> (holder as HeaderHolder).bind(row)
            is Row.WorkRow -> (holder as WorkHolder).bind(row, listener)
            is Row.AddWork -> (holder as AddWorkHolder).bind(listener)
            is Row.EditWork -> (holder as EditWorkHolder).bind(listener)
        }
    }

    class HeaderHolder(val binding: ItemGroupHeaderBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(header: Row.Header) {
            (binding.root as android.widget.TextView).text = header.title
        }
    }

    class AddWorkHolder(val binding: ItemAddWorkBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(listener: Listener) {
            binding.root.setOnClickListener { listener.onAddWorkClicked() }
        }
    }

    class EditWorkHolder(val binding: ItemEditWorkBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(listener: Listener) {
            binding.root.setOnClickListener { listener.onEditWorkClicked() }
        }
    }

    class WorkHolder(val binding: ItemWorkBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(row: Row.WorkRow, listener: Listener) {
            binding.textCode.text = String.format(Locale.forLanguageTag("ru"), "%s · %.2f ч", row.work.code, row.work.hours)
            binding.textWorkName.text = row.work.name
            binding.buttonStar.setImageResource(if (row.work.isFavorite) R.drawable.ic_star_filled else R.drawable.ic_star_empty)
            // Количество — всегда целое
            binding.textQty.text = row.qty.toInt().toString()

            binding.textWorkName.setOnClickListener { listener.onQtyClicked(row.work.id, +1) }
            binding.textMinus.setOnClickListener { listener.onQtyClicked(row.work.id, -1) }
            // Тап по числу — открыть диалог ввода количества
            binding.textQty.setOnClickListener { listener.onQtyEditClicked(row.work.id) }
            // Значок «i» виден только если у работы есть инструкция
            val hasInfo = row.work.instruction.isNotBlank()
            binding.textInfo.visibility = if (hasInfo) View.VISIBLE else View.GONE
            binding.textInfo.setOnClickListener { listener.onInfoClicked(row.work.id) }

            binding.buttonStar.setOnClickListener { listener.onFavoriteClicked(row.work.id) }

            binding.textComment.visibility = View.VISIBLE
            binding.textComment.alpha = if (row.comment.isBlank()) 0.4f else 1.0f
            binding.textComment.setOnClickListener { listener.onCommentClicked(row.work.id) }
        }
    }

    object RowDiffCallback : DiffUtil.ItemCallback<Row>() {
        override fun areItemsTheSame(oldItem: Row, newItem: Row): Boolean {
            return when {
                oldItem is Row.Header && newItem is Row.Header -> oldItem.title == newItem.title
                oldItem is Row.WorkRow && newItem is Row.WorkRow -> oldItem.work.id == newItem.work.id
                oldItem is Row.AddWork && newItem is Row.AddWork -> true
                oldItem is Row.EditWork && newItem is Row.EditWork -> true
                else -> false
            }
        }

        override fun areContentsTheSame(oldItem: Row, newItem: Row): Boolean = oldItem == newItem
    }
}