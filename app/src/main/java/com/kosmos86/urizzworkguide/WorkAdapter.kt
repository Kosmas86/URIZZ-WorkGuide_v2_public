package com.kosmos86.urizzworkguide

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.kosmos86.urizzworkguide.databinding.ItemAddWorkBinding
import com.kosmos86.urizzworkguide.databinding.ItemGroupHeaderBinding
import com.kosmos86.urizzworkguide.databinding.ItemWorkBinding
import java.util.Locale

// Модель строки списка (без изменений)
sealed class Row {
    data class Header(val title: String) : Row()
    data class WorkRow(val work: Work, val qty: Double, val comment: String = "") : Row()
    data object AddWork : Row()
}

class WorkAdapter(private val listener: Listener) :
    RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    interface Listener {
        fun onQtyClicked(workId: Long, delta: Int)
        fun onFavoriteClicked(workId: Long)
        fun onInfoClicked(workId: Long)
        fun onCommentClicked(workId: Long)
        fun onAddWorkClicked()
    }

    private val rows = mutableListOf<Row>()

    fun submit(newRows: List<Row>) {
        rows.clear()
        rows.addAll(newRows)
        notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int) = when (rows[position]) {
        is Row.Header -> 0
        is Row.WorkRow -> 1
        is Row.AddWork -> 2
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            0 -> HeaderHolder(ItemGroupHeaderBinding.inflate(inflater, parent, false))
            1 -> WorkHolder(ItemWorkBinding.inflate(inflater, parent, false))
            else -> AddWorkHolder(ItemAddWorkBinding.inflate(inflater, parent, false))
        }
    }

    override fun getItemCount() = rows.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.Header -> (holder as HeaderHolder).bind(row)
            is Row.WorkRow -> (holder as WorkHolder).bind(row, listener)
            is Row.AddWork -> (holder as AddWorkHolder).bind(listener)
        }
    }

    // Холдер для заголовка группы (★ ИЗБРАННЫЕ, Юридические лица и т.д.)
    class HeaderHolder(val binding: ItemGroupHeaderBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(header: Row.Header) {
            // В item_group_header.xml корневой элемент — TextView
            (binding.root as android.widget.TextView).text = header.title
        }
    }

    // Холдер для кнопки "Добавить работу"
    class AddWorkHolder(val binding: ItemAddWorkBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(listener: Listener) {
            // В item_add_work.xml корневой элемент — TextView
            binding.root.setOnClickListener { listener.onAddWorkClicked() }
        }
    }

    // Холдер для самой строки работы
    class WorkHolder(val binding: ItemWorkBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(row: Row.WorkRow, listener: Listener) {
            binding.textCode.text = String.format(
                Locale.forLanguageTag("ru"), "%s · %.2f ч", row.work.code, row.work.hours
            )
            binding.textWorkName.text = row.work.name
            binding.buttonStar.setImageResource(
                if (row.work.isFavorite) R.drawable.ic_star_filled else R.drawable.ic_star_empty
            )
            binding.textQty.text = Fmt.qty(row.qty)

            // Обработчики нажатий
            binding.textWorkName.setOnClickListener {
                listener.onQtyClicked(row.work.id, +1)
            }
            binding.textMinus.setOnClickListener {
                listener.onQtyClicked(row.work.id, -1)
            }
            binding.textInfo.setOnClickListener { listener.onInfoClicked(row.work.id) }
            binding.buttonStar.setOnClickListener { listener.onFavoriteClicked(row.work.id) }

            // Управление видимостью и прозрачностью иконки комментария
            // binding.textComment.visibility = if (row.qty > 0) View.VISIBLE else View.GONE
            // binding.textComment.alpha = if (row.comment.isBlank()) 0.4f else 1.0f
            binding.textComment.setOnClickListener { listener.onCommentClicked(row.work.id) }
        }
    }
}