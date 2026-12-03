package com.rickflix.app

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import kotlin.concurrent.thread

/** Painel do administrador: só abre com senha. Gerencia o catálogo que os usuários veem. */
class AdminActivity : AppCompatActivity() {

    private lateinit var repo: Repo
    private lateinit var list: RecyclerView
    private lateinit var count: TextView
    private var items = mutableListOf<Item>()

    private val saveFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            contentResolver.openOutputStream(uri)?.use { it.write(repo.exportJson(items).toByteArray()) }
            toast("Catálogo exportado")
        }
    }

    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            val parsed = if (text.trimStart().startsWith("#EXTM3U")) repo.parseM3u(text, Types.CHANNEL) else repo.parseCatalog(text)
            if (parsed.isEmpty()) toast("Arquivo sem itens válidos") else confirmImport(parsed)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_admin)
        repo = Repo(this)
        list = findViewById(R.id.list)
        count = findViewById(R.id.count)
        list.layoutManager = LinearLayoutManager(this)

        val bar = findViewById<LinearLayout>(R.id.actions)
        fun action(label: String, fn: () -> Unit) {
            bar.addView(MaterialButton(this).apply {
                text = label; isAllCaps = false
                setOnClickListener { fn() }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = 12 })
        }
        action("+ Adicionar") { editDialog(null) }
        action("Importar M3U (link)") { importM3uUrl() }
        action("Importar arquivo") { openFile.launch(arrayOf("*/*")) }
        action("Exportar catálogo") { saveFile.launch("catalog.json") }
        action("Link do catálogo") { catalogUrlDialog() }
        action("Trocar senha") { passwordDialog() }
        action("Catálogo padrão") {
            confirm("Adicionar os filmes e séries do catálogo padrão?") {
                val have = items.map { it.title }.toSet()
                items.addAll(repo.defaultItems().filter { it.title !in have }); persist()
            }
        }
        action("Apagar tudo") {
            confirm("Apagar todo o catálogo?") { items.clear(); persist() }
        }
        reload()
    }

    private fun reload() {
        items = repo.items().toMutableList()
        refresh()
    }

    private fun persist() {
        repo.saveItems(items)
        refresh()
    }

    private fun refresh() {
        val c = items.groupingBy { it.type }.eachCount()
        count.text = "${items.size} itens • ${c[Types.MOVIE] ?: 0} filmes • ${c[Types.SERIES] ?: 0} séries • ${c[Types.CHANNEL] ?: 0} canais\n" +
            "Toque para editar • Toque longo para excluir"
        list.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = items.size
            override fun onCreateViewHolder(p: ViewGroup, t: Int) = object : RecyclerView.ViewHolder(
                TextView(p.context).apply {
                    layoutParams = RecyclerView.LayoutParams(-1, -2)
                    setPadding(40, 28, 40, 28)
                    setTextColor(getColor(R.color.text))
                    isFocusable = true; isClickable = true
                    setBackgroundResource(R.drawable.card_bg)
                }) {}
            override fun onBindViewHolder(h: RecyclerView.ViewHolder, pos: Int) {
                val it = items[pos]
                (h.itemView as TextView).text = "${it.title}\n${Types.label(it.type)} • ${it.category}" +
                    if (it.type == Types.SERIES) " • ${it.episodes.size} episódios" else ""
                h.itemView.setOnClickListener { _ -> editDialog(it) }
                h.itemView.setOnLongClickListener { _ ->
                    confirm("Excluir \"${it.title}\"?") { items.removeAll { x -> x.id == it.id }; persist() }; true
                }
            }
        }
    }

    // ---------- Formulário de item ----------
    private fun editDialog(orig: Item?) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 16, 48, 0) }
        fun field(hint: String, value: String, lines: Int = 1): EditText = EditText(this).apply {
            this.hint = hint; setText(value)
            if (lines > 1) { minLines = lines; gravity = Gravity.TOP; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE }
            else setSingleLine(true)
            box.addView(this)
        }
        val title = field("Título", orig?.title ?: "")
        val type = Spinner(this).apply {
            adapter = ArrayAdapter(this@AdminActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Filme", "Série", "Canal"))
            setSelection(Types.ALL.indexOf(orig?.type ?: Types.MOVIE).coerceAtLeast(0))
            box.addView(this)
        }
        val category = field("Categoria (ex: Ação, Comédia, Esportes)", orig?.category ?: "")
        val year = field("Ano", orig?.year ?: "")
        val poster = field("Link da capa (imagem)", orig?.poster ?: "")
        val url = field("Link do vídeo / stream (mp4, m3u8…)", orig?.url ?: "")
        val desc = field("Sinopse", orig?.description ?: "", 3)
        val eps = field("Episódios (séries) — um por linha:\ntemporada|episódio|título|link",
            orig?.episodes?.joinToString("\n") { "${it.season}|${it.number}|${it.title}|${it.url}" } ?: "", 4)

        AlertDialog.Builder(this)
            .setTitle(if (orig == null) "Novo título" else "Editar título")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Salvar") { _, _ ->
                if (title.text.isBlank()) { toast("Informe o título"); return@setPositiveButton }
                val episodes = eps.text.lines().mapNotNull { line ->
                    val p = line.split("|").map { it.trim() }
                    if (p.size >= 4 && p[3].isNotBlank()) Episode(p[0].toIntOrNull() ?: 1, p[1].toIntOrNull() ?: 1, p[2], p.drop(3).joinToString("|"))
                    else null
                }
                val item = Item(
                    id = orig?.id ?: java.util.UUID.randomUUID().toString(),
                    title = title.text.toString().trim(),
                    type = Types.ALL[type.selectedItemPosition],
                    category = category.text.toString().trim().ifBlank { "Geral" },
                    year = year.text.toString().trim(),
                    poster = poster.text.toString().trim(),
                    url = url.text.toString().trim(),
                    description = desc.text.toString().trim(),
                    episodes = episodes
                )
                val idx = items.indexOfFirst { it.id == item.id }
                if (idx >= 0) items[idx] = item else items.add(0, item)
                persist()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------- Importação ----------
    private fun importM3uUrl() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 16, 48, 0) }
        val link = EditText(this).apply { hint = "Link da lista .m3u"; setSingleLine(true) }
        val type = Spinner(this).apply {
            adapter = ArrayAdapter(this@AdminActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Importar como Canais", "Importar como Filmes"))
        }
        box.addView(link); box.addView(type)
        AlertDialog.Builder(this).setTitle("Importar lista M3U").setView(box)
            .setPositiveButton("Baixar") { _, _ ->
                val u = link.text.toString().trim()
                val t = if (type.selectedItemPosition == 0) Types.CHANNEL else Types.MOVIE
                toast("Baixando…")
                thread {
                    val parsed = try { repo.parseM3u(repo.download(u), t) } catch (e: Exception) { emptyList() }
                    runOnUiThread { if (parsed.isEmpty()) toast("Não foi possível ler a lista") else confirmImport(parsed) }
                }
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun confirmImport(newItems: List<Item>) {
        AlertDialog.Builder(this)
            .setTitle("${newItems.size} itens encontrados")
            .setMessage("Adicionar ao catálogo atual ou substituir tudo?")
            .setPositiveButton("Adicionar") { _, _ -> items.addAll(newItems); persist() }
            .setNeutralButton("Substituir") { _, _ -> items = newItems.toMutableList(); persist() }
            .setNegativeButton("Cancelar", null).show()
    }

    // ---------- Catálogo online ----------
    private fun catalogUrlDialog() {
        val input = EditText(this).apply {
            hint = "https://…/catalog.json"; setSingleLine(true); setText(repo.catalogUrl)
        }
        AlertDialog.Builder(this).setTitle("Link do catálogo online")
            .setMessage("Os aparelhos baixam este arquivo ao abrir o app. Deixe vazio para usar só o catálogo deste aparelho.")
            .setView(input)
            .setPositiveButton("Salvar e sincronizar") { _, _ ->
                repo.catalogUrl = input.text.toString()
                if (repo.catalogUrl.isBlank()) return@setPositiveButton
                thread {
                    val n = repo.syncRemote()
                    runOnUiThread { toast(if (n != null) "$n itens sincronizados" else "Falha ao baixar o catálogo"); reload() }
                }
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun passwordDialog() {
        val input = EditText(this).apply {
            hint = "Nova senha (mín. 4 caracteres)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this).setTitle("Trocar senha do admin").setView(input)
            .setPositiveButton("Salvar") { _, _ ->
                val p = input.text.toString()
                if (p.length < 4) toast("Senha muito curta") else { repo.setAdminPassword(p); toast("Senha alterada") }
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun confirm(msg: String, ok: () -> Unit) {
        AlertDialog.Builder(this).setMessage(msg)
            .setPositiveButton("Sim") { _, _ -> ok() }
            .setNegativeButton("Não", null).show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
