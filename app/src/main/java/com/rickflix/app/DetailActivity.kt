package com.rickflix.app

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.bumptech.glide.Glide

class DetailActivity : AppCompatActivity() {

    private lateinit var repo: Repo
    private lateinit var item: Item

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_detail)
        repo = Repo(this)
        val found = repo.items().firstOrNull { it.id == intent.getStringExtra("id") }
        if (found == null) { finish(); return }
        item = found

        findViewById<TextView>(R.id.title).text = item.title
        findViewById<TextView>(R.id.meta).text =
            listOf(Types.label(item.type), item.category, item.year).filter { it.isNotBlank() }.joinToString(" • ")
        findViewById<TextView>(R.id.desc).text = item.description
        val poster = findViewById<ImageView>(R.id.poster)
        if (item.poster.isNotBlank()) Glide.with(this).load(item.poster).centerCrop().into(poster)
        else poster.setImageResource(R.drawable.ic_launcher)

        val fav = findViewById<Button>(R.id.fav)
        fun refreshFav() { fav.text = if (repo.isFav(item.id)) "★ Nos favoritos" else "☆ Favoritar" }
        refreshFav()
        fav.setOnClickListener { repo.toggleFav(item.id); refreshFav() }

        val play = findViewById<Button>(R.id.play)
        play.requestFocus()

        if (item.type == Types.SERIES && item.episodes.isNotEmpty()) {
            findViewById<View>(R.id.epHeader).visibility = View.VISIBLE
            val box = findViewById<LinearLayout>(R.id.episodes)
            val sorted = item.episodes.sortedWith(compareBy({ it.season }, { it.number }))
            sorted.forEach { ep ->
                val label = "T${ep.season} E${ep.number}" + if (ep.title.isNotBlank()) " – ${ep.title}" else ""
                box.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    text = label
                    isAllCaps = false
                    textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                    setOnClickListener { playEpisode(ep) }
                })
            }
            // "Assistir" continua do último episódio visto, ou começa pelo primeiro
            play.setOnClickListener {
                val last = repo.history().firstOrNull { it.itemId == item.id }
                val ep = sorted.firstOrNull { it.url == last?.streamUrl } ?: sorted.first()
                playEpisode(ep)
            }
        } else {
            play.setOnClickListener { PlayerActivity.start(this, item.id, item.url, item.title) }
        }
    }

    private fun playEpisode(ep: Episode) =
        PlayerActivity.start(this, item.id, ep.url, "${item.title} – T${ep.season} E${ep.number}")
}
