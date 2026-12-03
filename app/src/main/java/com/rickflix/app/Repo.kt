package com.rickflix.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID

/** Endereço do catálogo publicado pelo admin (JSON). Deixe vazio para usar só o catálogo local. */
object Config {
    const val DEFAULT_CATALOG_URL = ""
    const val DEFAULT_ADMIN_PASSWORD = "admin123"
}

object Types {
    const val MOVIE = "filme"
    const val SERIES = "serie"
    const val CHANNEL = "canal"
    val ALL = listOf(MOVIE, SERIES, CHANNEL)
    fun label(t: String) = when (t) { MOVIE -> "Filme"; SERIES -> "Série"; else -> "Canal" }
}

data class Episode(val season: Int, val number: Int, val title: String, val url: String) {
    fun toJson() = JSONObject().put("season", season).put("number", number).put("title", title).put("url", url)
    companion object {
        fun from(o: JSONObject) = Episode(
            o.optInt("season", 1), o.optInt("number", 1), o.optString("title"), o.optString("url")
        )
    }
}

data class Item(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val type: String,
    val category: String,
    val poster: String = "",
    val url: String = "",
    val description: String = "",
    val year: String = "",
    val episodes: List<Episode> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("type", type).put("category", category)
        .put("poster", poster).put("url", url).put("description", description).put("year", year)
        .put("episodes", JSONArray().apply { episodes.forEach { put(it.toJson()) } })

    companion object {
        fun from(o: JSONObject): Item {
            val eps = o.optJSONArray("episodes")
            return Item(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                title = o.optString("title"),
                type = o.optString("type", Types.MOVIE),
                category = o.optString("category", "Geral"),
                poster = o.optString("poster"),
                url = o.optString("url"),
                description = o.optString("description"),
                year = o.optString("year"),
                episodes = if (eps == null) emptyList() else (0 until eps.length()).map { Episode.from(eps.getJSONObject(it)) }
            )
        }
    }
}

data class HistoryEntry(val itemId: String, val streamUrl: String, val label: String, val position: Long, val duration: Long, val time: Long)

/** Guarda catálogo, favoritos, histórico e senha do admin no próprio aparelho. */
class Repo(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("rickflix", Context.MODE_PRIVATE)
    private val catalogFile get() = ctx.filesDir.resolve("catalog.json")

    // ---------- Catálogo ----------
    fun items(): List<Item> {
        val text = if (catalogFile.exists()) catalogFile.readText() else sampleCatalog()
        return parseCatalog(text)
    }

    fun saveItems(list: List<Item>) = catalogFile.writeText(exportJson(list))

    fun exportJson(list: List<Item> = items()): String =
        JSONObject().put("items", JSONArray().apply { list.forEach { put(it.toJson()) } }).toString(2)

    fun parseCatalog(text: String): List<Item> = try {
        val t = text.trim()
        val arr = if (t.startsWith("[")) JSONArray(t) else JSONObject(t).optJSONArray("items") ?: JSONArray()
        (0 until arr.length()).map { Item.from(arr.getJSONObject(it)) }
    } catch (e: Exception) { emptyList() }

    var catalogUrl: String
        get() = prefs.getString("catalog_url", Config.DEFAULT_CATALOG_URL) ?: ""
        set(v) = prefs.edit().putString("catalog_url", v.trim()).apply()

    /** Baixa o catálogo publicado (chamar fora da thread principal). Retorna nº de itens ou null em erro. */
    fun syncRemote(): Int? {
        val url = catalogUrl
        if (url.isBlank()) return null
        return try {
            val list = parseCatalog(download(url))
            if (list.isEmpty()) null else { saveItems(list); list.size }
        } catch (e: Exception) { null }
    }

    fun download(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 30000
        c.setRequestProperty("User-Agent", "Rickflix/1.0")
        return c.inputStream.bufferedReader().use { it.readText() }.also { c.disconnect() }
    }

    /** Converte lista M3U/M3U8 em itens. */
    fun parseM3u(text: String, defaultType: String): List<Item> {
        val out = mutableListOf<Item>()
        var name = ""; var logo = ""; var group = "Geral"
        text.lineSequence().map { it.trim() }.forEach { line ->
            when {
                line.startsWith("#EXTINF", true) -> {
                    name = line.substringAfterLast(",").trim()
                    logo = Regex("tvg-logo=\"([^\"]*)\"").find(line)?.groupValues?.get(1) ?: ""
                    group = Regex("group-title=\"([^\"]*)\"").find(line)?.groupValues?.get(1)?.ifBlank { "Geral" } ?: "Geral"
                }
                line.isNotEmpty() && !line.startsWith("#") -> {
                    out += Item(title = name.ifBlank { "Sem nome" }, type = defaultType, category = group, poster = logo, url = line)
                    name = ""; logo = ""; group = "Geral"
                }
            }
        }
        return out
    }

    // ---------- Favoritos ----------
    fun favorites(): Set<String> = prefs.getStringSet("favs", emptySet())!!.toSet()
    fun isFav(id: String) = id in favorites()
    fun toggleFav(id: String): Boolean {
        val s = favorites().toMutableSet()
        val now = if (!s.remove(id)) { s.add(id); true } else false
        prefs.edit().putStringSet("favs", s).apply()
        return now
    }

    // ---------- Histórico ----------
    fun history(): List<HistoryEntry> {
        val arr = JSONArray(prefs.getString("history", "[]"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            HistoryEntry(o.getString("itemId"), o.getString("streamUrl"), o.optString("label"),
                o.optLong("position"), o.optLong("duration"), o.optLong("time"))
        }.sortedByDescending { it.time }
    }

    fun saveProgress(e: HistoryEntry) {
        val list = history().filterNot { it.streamUrl == e.streamUrl }.toMutableList()
        list.add(0, e)
        val arr = JSONArray()
        list.take(100).forEach {
            arr.put(JSONObject().put("itemId", it.itemId).put("streamUrl", it.streamUrl).put("label", it.label)
                .put("position", it.position).put("duration", it.duration).put("time", it.time))
        }
        prefs.edit().putString("history", arr.toString()).apply()
    }

    fun positionFor(streamUrl: String): Long = history().firstOrNull { it.streamUrl == streamUrl }?.let {
        if (it.duration <= 0 || it.position > it.duration - 30_000) 0 else it.position
    } ?: 0

    fun clearHistory() = prefs.edit().remove("history").apply()

    // ---------- Admin ----------
    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }

    fun checkAdmin(pass: String): Boolean =
        sha(pass) == (prefs.getString("admin_hash", null) ?: sha(Config.DEFAULT_ADMIN_PASSWORD))

    fun setAdminPassword(pass: String) = prefs.edit().putString("admin_hash", sha(pass)).apply()

    // ---------- Exemplo (vídeos de teste de domínio público / streams de demonstração) ----------
    private fun sampleCatalog(): String {
        val g = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample"
        val list = listOf(
            Item(title = "Big Buck Bunny", type = Types.MOVIE, category = "Animação", year = "2008",
                poster = "$g/images/BigBuckBunny.jpg", url = "$g/BigBuckBunny.mp4",
                description = "Curta de animação aberto da Blender Foundation."),
            Item(title = "Sintel", type = Types.MOVIE, category = "Aventura", year = "2010",
                poster = "$g/images/Sintel.jpg", url = "$g/Sintel.mp4",
                description = "Curta de fantasia aberto da Blender Foundation."),
            Item(title = "Tears of Steel", type = Types.MOVIE, category = "Ficção científica", year = "2012",
                poster = "$g/images/TearsOfSteel.jpg", url = "$g/TearsOfSteel.mp4",
                description = "Curta de ficção científica aberto da Blender Foundation."),
            Item(title = "Elephants Dream", type = Types.MOVIE, category = "Animação", year = "2006",
                poster = "$g/images/ElephantsDream.jpg", url = "$g/ElephantsDream.mp4",
                description = "O primeiro filme aberto da Blender Foundation."),
            Item(title = "Série de Demonstração", type = Types.SERIES, category = "Demonstração",
                poster = "$g/images/ForBiggerBlazes.jpg", description = "Exemplo de como uma série aparece com episódios.",
                episodes = listOf(
                    Episode(1, 1, "Episódio 1", "$g/ForBiggerBlazes.mp4"),
                    Episode(1, 2, "Episódio 2", "$g/ForBiggerEscapes.mp4"),
                    Episode(2, 1, "Episódio 1", "$g/ForBiggerFun.mp4")
                )),
            Item(title = "Canal de Teste HLS", type = Types.CHANNEL, category = "Ao vivo",
                url = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
                description = "Stream HLS de teste para validar o player.")
        )
        return exportJson(list)
    }
}
