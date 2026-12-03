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

    // ---------- Resolver de links do Internet Archive ----------
    /** "archive:ID" ou "archive:ID#n" vira o link direto do n-ésimo vídeo MP4 do item. Chamar fora da thread principal. */
    fun resolve(url: String): String {
        if (!url.startsWith("archive:")) return url
        val ref = url.removePrefix("archive:")
        val id = ref.substringBefore("#")
        val index = ref.substringAfter("#", "0").toIntOrNull() ?: 0
        val files = JSONObject(download("https://archive.org/metadata/$id")).optJSONArray("files") ?: JSONArray()
        val names = (0 until files.length()).map { files.getJSONObject(it).optString("name") }
            .filter { it.endsWith(".mp4", true) }
        // Agrupa versões do mesmo vídeo; prefere a versão leve (_512kb) para streaming
        val groups = names.groupBy { it.replace("_512kb", "") }.toSortedMap()
        val chosen = groups.values.toList().getOrNull(index)?.let { g -> g.firstOrNull { "_512kb" in it } ?: g.first() }
            ?: throw IllegalStateException("Vídeo não encontrado")
        val path = chosen.split("/").joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return "https://archive.org/download/$id/$path"
    }

    // ---------- Catálogo padrão: obras em domínio público / licença livre ----------
    fun defaultItems(): List<Item> = parseCatalog(sampleCatalog())

    /** Canais abertos brasileiros (lista do projeto IPTV-com, embutida no app). */
    private fun channels(): List<Item> = try {
        val text = ctx.assets.open("canais.m3u").bufferedReader().use { it.readText() }
        parseM3u(text, Types.CHANNEL).map {
            it.copy(id = "canal-" + it.url.hashCode(), title = it.title.replace(Regex("\\s*[\\(\\[].*$"), "").trim())
        }
    } catch (e: Exception) { emptyList() }

    private fun sampleCatalog(): String {
        val g = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample"
        fun img(id: String) = "https://archive.org/services/img/$id"
        fun film(id: String, t: String, y: String, c: String, d: String) =
            Item(title = t, type = Types.MOVIE, category = c, year = y, poster = img(id), url = "archive:$id", description = d)
        val list = listOf(
            film("his_girl_friday", "Jejum de Amor", "1940", "Comédia", "Editor de jornal tenta impedir que a ex-esposa e melhor repórter se case de novo. Com Cary Grant."),
            film("my_favorite_brunette", "Minha Morena Favorita", "1947", "Comédia", "Bob Hope é um fotógrafo confundido com detetive particular."),
            film("TheFlyingDeuces", "O Gordo e o Magro: Os Aviadores", "1939", "Comédia", "Laurel e Hardy se alistam na Legião Estrangeira."),
            film("house_on_haunted_hill_ipod", "A Casa dos Maus Espíritos", "1959", "Terror", "Milionário oferece dinheiro a quem passar a noite numa casa assombrada. Com Vincent Price."),
            film("CarnivalofSouls", "Carnaval das Almas", "1962", "Terror", "Após um acidente, uma mulher é atraída por um parque abandonado."),
            film("Horror_Express", "Expresso do Horror", "1972", "Terror", "Uma criatura pré-histórica desperta num trem transiberiano."),
            film("ThePhantomoftheOpera", "O Fantasma da Ópera", "1925", "Terror", "Clássico mudo com Lon Chaney na Ópera de Paris."),
            film("DasKabinettdesDoktorCaligariTheCabinetofDrCaligari", "O Gabinete do Dr. Caligari", "1920", "Terror", "Marco do expressionismo alemão."),
            film("ScarletStreet", "Almas Perversas", "1945", "Suspense", "Noir de Fritz Lang sobre um pintor envolvido com uma golpista."),
            film("TheStranger_0", "O Estranho", "1946", "Suspense", "Orson Welles caça um criminoso de guerra escondido numa cidade americana."),
            film("suddenly", "De Repente", "1954", "Suspense", "Frank Sinatra como assassino que planeja atacar o presidente."),
            film("impact", "Impacto", "1949", "Suspense", "Empresário sobrevive à trama da esposa e recomeça a vida."),
            film("JungleBook", "O Livro da Selva", "1942", "Aventura", "Mogli, criado por lobos, volta ao convívio humano."),
            film("lost_world", "O Mundo Perdido", "1925", "Aventura", "Expedição encontra dinossauros num platô isolado."),
            film("20000LeaguesUndertheSea", "20.000 Léguas Submarinas", "1916", "Aventura", "O capitão Nemo e o submarino Nautilus."),
            film("tarzans_revenge", "A Vingança de Tarzan", "1938", "Aventura", "Tarzan protege uma jovem durante um safári."),
            film("mclintok_widescreen", "Quando um Homem é Homem (McLintock!)", "1963", "Faroeste", "John Wayne como rancheiro poderoso em comédia de faroeste."),
            film("meet_john_doe", "Adorável Vagabundo", "1941", "Drama", "Frank Capra dirige Gary Cooper como herói fabricado pela imprensa."),
            film("Cyrano_DeBergerac", "Cyrano de Bergerac", "1950", "Drama", "O poeta de nariz enorme e amor secreto. Oscar para José Ferrer."),
            film("abraham_lincoln", "Abraham Lincoln", "1930", "Drama", "D. W. Griffith retrata a vida do presidente americano."),
            film("royal_wedding", "Núpcias Reais", "1951", "Musical", "Fred Astaire dança nas paredes e no teto."),
            film("little_princess", "A Princesinha", "1939", "Família", "Shirley Temple como menina rica que perde tudo num internato."),
            film("gullivers_travels1939", "As Viagens de Gulliver", "1939", "Animação", "Animação dos estúdios Fleischer sobre Gulliver em Lilliput."),
            film("Sita_Sings_the_Blues", "Sita Canta Blues", "2008", "Animação", "Animação musical baseada no Ramayana, com licença livre."),
            film("Killers_from_space", "Assassinos do Espaço", "1954", "Ficção científica", "Cientista é sequestrado por alienígenas de olhos esbugalhados."),
            Item(title = "Big Buck Bunny", type = Types.MOVIE, category = "Animação", year = "2008",
                poster = "$g/images/BigBuckBunny.jpg", url = "$g/BigBuckBunny.mp4", description = "Curta aberto da Blender Foundation."),
            Item(title = "Sintel", type = Types.MOVIE, category = "Animação", year = "2010",
                poster = "$g/images/Sintel.jpg", url = "$g/Sintel.mp4", description = "Curta de fantasia aberto da Blender Foundation."),
            Item(title = "Tears of Steel", type = Types.MOVIE, category = "Ficção científica", year = "2012",
                poster = "$g/images/TearsOfSteel.jpg", url = "$g/TearsOfSteel.mp4", description = "Curta aberto da Blender Foundation."),

            Item(title = "Os Três Patetas", type = Types.SERIES, category = "Comédia", year = "1930s", poster = img("3stooges"),
                description = "Curtas clássicos de Moe, Larry e Curly.",
                episodes = (0..3).map { Episode(1, it + 1, "Curta ${it + 1}", "archive:3stooges#$it") }),
            Item(title = "Superman (Fleischer)", type = Types.SERIES, category = "Animação", year = "1941",
                poster = img("superman_the_mechanical_monsters"), description = "Os desenhos clássicos do Superman dos estúdios Fleischer.",
                episodes = listOf(
                    Episode(1, 1, "Os Monstros Mecânicos", "archive:superman_the_mechanical_monsters"),
                    Episode(1, 2, "Terremoto Elétrico", "archive:superman_electric_earthquake"),
                    Episode(1, 3, "A Décima Primeira Hora", "archive:superman_eleventh_hour"))),
            Item(title = "Carlitos (Charlie Chaplin)", type = Types.SERIES, category = "Comédia", year = "1915",
                poster = img("CC_1916_10_02_ThePawnshop"), description = "Curtas mudos de Charlie Chaplin.",
                episodes = listOf(
                    Episode(1, 1, "O Novo Emprego", "archive:HisNewJobCharlesChaplin-1915"),
                    Episode(1, 2, "A Casa de Penhores", "archive:CC_1916_10_02_ThePawnshop"))),

        ) + channels()
        return exportJson(list)
    }
}
