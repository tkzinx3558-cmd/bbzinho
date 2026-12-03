package com.rickflix.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide

class PosterAdapter(
    private val items: List<Item>,
    private val subtitle: (Item) -> String? = { null },
    private val onClick: (Item) -> Unit
) : RecyclerView.Adapter<PosterAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val poster: ImageView = v.findViewById(R.id.poster)
        val title: TextView = v.findViewById(R.id.title)
    }

    override fun onCreateViewHolder(p: ViewGroup, t: Int) =
        VH(LayoutInflater.from(p.context).inflate(R.layout.item_poster, p, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val it = items[pos]
        val sub = subtitle(it)
        h.title.text = if (sub != null) "${it.title}\n$sub" else it.title
        if (it.poster.isNotBlank()) {
            Glide.with(h.poster).load(it.poster).centerCrop().into(h.poster)
        } else {
            Glide.with(h.poster).clear(h.poster)
            h.poster.setImageResource(R.drawable.ic_launcher)
        }
        h.itemView.setOnClickListener { _ -> onClick(it) }
        h.itemView.setOnFocusChangeListener { v, f ->
            v.animate().scaleX(if (f) 1.08f else 1f).scaleY(if (f) 1.08f else 1f).setDuration(120).start()
        }
    }
}

data class Row(val title: String, val items: List<Item>)

class RowAdapter(
    private val rows: List<Row>,
    private val subtitle: (Item) -> String? = { null },
    private val onClick: (Item) -> Unit
) : RecyclerView.Adapter<RowAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.rowTitle)
        val list: RecyclerView = v.findViewById(R.id.rowList)
    }

    override fun onCreateViewHolder(p: ViewGroup, t: Int) =
        VH(LayoutInflater.from(p.context).inflate(R.layout.item_row, p, false)).also {
            it.list.layoutManager = LinearLayoutManager(p.context, LinearLayoutManager.HORIZONTAL, false)
        }

    override fun getItemCount() = rows.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val r = rows[pos]
        h.title.text = "${r.title}  (${r.items.size})"
        h.list.adapter = PosterAdapter(r.items, subtitle, onClick)
    }
}
