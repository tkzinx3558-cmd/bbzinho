package com.rickflix.app

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.Normalizer
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var repo: Repo
    private lateinit var list: RecyclerView
    private lateinit var empty: TextView
    private lateinit var search: EditText
    private val tabViews = mutableListOf<TextView>()
    private var tab = 0
    private var logoTaps = 0
    private var lastTap = 0L

    private val tabs = listOf("Início", "Filmes", "Séries", "Canais", "Favoritos", "Histórico")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        repo = Repo(this)
        list = findViewById(R.id.list)
        empty = findViewById(R.id.empty)
        search = findViewById(R.id.search)

        val tabBar = findViewById<LinearLayout>(R.id.tabs)
        val d = resources.displayMetrics.density
        tabs.forEachIndexed { i, name ->
            val tv = TextView(this).apply {
                text = name
                setTextColor(getColor(R.color.text))
                textSize = 14f
                setBackgroundResource(R.drawable.chip_bg)
                setPadding((16 * d).toInt(), (8 * d).toInt(), (16 * d).toInt(), (8 * d).toInt())
                isFocusable = true; isClickable = true
                gravity = Gravity.CENTER
                setOnClickListener { selectTab(i) }
            }
            val lp = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = (8 * d).toInt() }
            tabBar.addView(tv, lp)
            tabViews += tv
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { render() }
        })

        // Entrada secreta do admin: tocar 5 vezes seguidas no logo "RICKFLIX"
        findViewById<View>(R.id.logo).setOnClickListener {
            val now = System.currentTimeMillis()
            logoTaps = if (now - lastTap < 800) logoTaps + 1 else 1
            lastTap = now
            if (logoTaps >= 5) { logoTaps = 0; askAdminPassword() }
        }

        selectTab(0)
        syncInBackground()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    /** Controle remoto de TV: tecla MENU abre o login do admin. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU && event?.isLongPress == false) { askAdminPassword(); return true }
        return super.onKeyDown(keyCode, event)
    }

    private fun syncInBackground() {
        if (repo.catalogUrl.isBlank()) return
        thread {
            val n = repo.syncRemote()
            if (n != null) runOnUiThread { render() }
        }
    }

    private fun selectTab(i: Int) {
        tab = i
        tabViews.forEachIndexed { idx, v -> v.isSelected = idx == i }
        render()
    }

    private fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")

    private fun render() {
        val all = repo.items()
        val query = norm(search.text.toString().trim())

        if (query.isNotEmpty()) {
            val found = all.filter { norm(it.title).contains(query) || norm(it.category).contains(query) }
            showGrid(found, "Nenhum título encontrado para \"${search.text}\".")
            return
        }

        when (tab) {
            0 -> {
                val rows = mutableListOf<Row>()
                val hist = continueWatching(all)
                if (hist.isNotEmpty()) rows += Row("Continuar assistindo", hist)
                val favs = repo.favorites()
                all.filter { it.id in favs }.takeIf { it.isNotEmpty() }?.let { rows += Row("Meus favoritos", it) }
                Types.ALL.forEach { t ->
                    all.filter { it.type == t }.takeIf { it.isNotEmpty() }?.let {
                        rows += Row(when (t) { Types.MOVIE -> "Filmes"; Types.SERIES -> "Séries"; else -> "Canais" }, it)
                    }
                }
                showRows(rows, "O catálogo está vazio. Entre no painel admin para adicionar conteúdo.")
            }
            1 -> showRows(byCategory(all.filter { it.type == Types.MOVIE }), "Nenhum filme cadastrado.")
            2 -> showRows(byCategory(all.filter { it.type == Types.SERIES }), "Nenhuma série cadastrada.")
            3 -> showRows(byCategory(all.filter { it.type == Types.CHANNEL }), "Nenhum canal cadastrado.")
            4 -> {
                val favs = repo.favorites()
                showGrid(all.filter { it.id in favs }, "Você ainda não tem favoritos.\nAbra um título e toque em ☆ Favoritar.")
            }
            5 -> showGrid(continueWatching(all), "Nada assistido ainda.")
        }
    }

    private fun continueWatching(all: List<Item>): List<Item> {
        val byId = all.associateBy { it.id }
        return repo.history().mapNotNull { byId[it.itemId] }.distinctBy { it.id }
    }

    private fun byCategory(items: List<Item>) =
        items.groupBy { it.category.ifBlank { "Geral" } }.toSortedMap().map { Row(it.key, it.value) }

    private fun showRows(rows: List<Row>, emptyMsg: String) {
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = RowAdapter(rows, { sub(it) }) { open(it) }
        setEmpty(rows.isEmpty(), emptyMsg)
    }

    private fun showGrid(items: List<Item>, emptyMsg: String) {
        val cols = maxOf(3, (resources.displayMetrics.widthPixels / resources.displayMetrics.density / 130).toInt())
        list.layoutManager = GridLayoutManager(this, cols)
        list.adapter = PosterAdapter(items, { sub(it) }) { open(it) }
        setEmpty(items.isEmpty(), emptyMsg)
    }

    private fun sub(it: Item): String? = if (it.type == Types.CHANNEL) "● Ao vivo" else it.year.ifBlank { null }

    private fun setEmpty(isEmpty: Boolean, msg: String) {
        empty.text = msg
        empty.visibility = if (isEmpty) View.VISIBLE else View.GONE
    }

    private fun open(item: Item) {
        if (item.type == Types.CHANNEL) {
            PlayerActivity.start(this, item.id, item.url, item.title)
        } else {
            startActivity(Intent(this, DetailActivity::class.java).putExtra("id", item.id))
        }
    }

    private fun askAdminPassword() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = "Senha do administrador"
        }
        AlertDialog.Builder(this)
            .setTitle("Acesso restrito")
            .setView(input)
            .setPositiveButton("Entrar") { _, _ ->
                if (repo.checkAdmin(input.text.toString())) {
                    startActivity(Intent(this, AdminActivity::class.java))
                } else Toast.makeText(this, "Senha incorreta", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
