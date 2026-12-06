package com.kosmos86.urizzworkguide

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale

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
            0 -> HeaderHolder(inflater.inflate(R.layout.item_group_header, parent, false))
            1 -> WorkHolder(inflater.inflate(R.layout.item_work, parent, false))
            else -> AddWorkHolder(inflater.inflate(R.layout.item_add_work, parent, false))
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


    class HeaderHolder(view: View) : RecyclerView.ViewHolder(view) {
        fun bind(header: Row.Header) {
            (itemView as TextView).text = header.title
        }
    }
    class AddWorkHolder(view: View) : RecyclerView.ViewHolder(view) {
        fun bind(listener: Listener) {
            itemView.setOnClickListener { listener.onAddWorkClicked() }
        }
    }


    class WorkHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val code: TextView = view.findViewById(R.id.text_code)
        private val name: TextView = view.findViewById(R.id.text_work_name)
        private val star: ImageButton = view.findViewById(R.id.button_star)
        private val qty: TextView = view.findViewById(R.id.text_qty)
        private val info: TextView = view.findViewById(R.id.text_info)
        private val minus: TextView = view.findViewById(R.id.text_minus)
        private val comment: TextView = view.findViewById(R.id.text_comment)

        fun bind(row: Row.WorkRow, listener: Listener) {
            code.text = String.format(
                Locale.forLanguageTag("ru"), "%s · %.2f ч", row.work.code, row.work.hours
            )
            name.text = row.work.name
            star.setImageResource(
                if (row.work.isFavorite) R.drawable.ic_star_filled else R.drawable.ic_star_empty
            )
            qty.text = formatQty(row.qty)

            // Тап по названию добавляет одну работу
            name.setOnClickListener {
                listener.onQtyClicked(row.work.id, +1)
            }
            minus.setOnClickListener {
                listener.onQtyClicked(row.work.id, -1)
            }
            info.setOnClickListener { listener.onInfoClicked(row.work.id) }
            star.setOnClickListener { listener.onFavoriteClicked(row.work.id) }
            comment.visibility = if (row.qty > 0) View.VISIBLE else View.GONE
            comment.alpha = if (row.comment.isBlank()) 0.4f else 1.0f
            comment.setOnClickListener { listener.onCommentClicked(row.work.id) }

        }
    }
}

private fun formatQty(value: Double): String {
    return if (value % 1.0 == 0.0) {
        value.toInt().toString()
    } else {
        String.format(Locale.forLanguageTag("ru"), "%.1f", value)
    }
}


