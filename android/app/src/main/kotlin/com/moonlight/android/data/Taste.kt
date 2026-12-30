package com.moonlight.android.data

import android.content.Context
import com.moonlight.android.data.online.OnlineTrack
import com.moonlight.android.data.online.SpotifyRepository
import com.moonlight.android.data.online.StatsFm
import com.moonlight.android.data.online.Vibe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.pow
import kotlin.random.Random

/** Uma música de que a pessoa gosta, e quanto. */
@Serializable
data class Loved(val title: String, val artist: String, val uri: String, val cover: String? = null, val weight: Double = 1.0)

/** De onde veio o gosto. [count] = músicas lidas; [problem] = por que não deu, em português. */
data class TasteSource(val name: String, val connected: Boolean, val count: Int, val problem: String? = null)

/** Contas sobre o gosto, sem rede e sem Android. */
object TasteMath {
    private fun key(l: Loved) = Vibe.song(l.title) + "|" + Vibe.who(l.artist)

    /** Junta as fontes: a mesma música vinda de duas pesa mais. */
    fun merge(all: List<Loved>): List<Loved> = all.filter { it.title.isNotBlank() }.groupBy(::key).values.map { g ->
        // O arquivo do aparelho toca sem internet; o id exato do YouTube vale mais que uma busca.
        val best = g.minBy { if (it.uri.startsWith("content:") || it.uri.startsWith("file:")) 0 else if (it.uri.startsWith("youtube:")) 1 else 2 }
        best.copy(cover = best.cover ?: g.firstNotNullOfOrNull { it.cover }, weight = g.sumOf { it.weight })
    }.filter { it.weight > 0.2 }.sortedByDescending { it.weight }

    /** Quanto a pessoa gosta de cada artista, de 0 a 1. */
    fun artists(loved: List<Loved>): Map<String, Double> {
        val sum = HashMap<String, Double>()
        // A raiz impede que uma playlist enorme de um artista só tome conta de tudo.
        loved.filterNot { TrackMeta.isUnknown(it.artist) }.groupBy { Vibe.who(it.artist) }.forEach { (a, l) -> sum[a] = l.sumOf { it.weight }.pow(0.6) }
        val top = sum.values.maxOrNull() ?: return emptyMap()
        return sum.mapValues { it.value / top }
    }

    /** Sorteia pontos de partida: quem pesa mais sai mais vezes, e um artista só entra uma vez. */
    fun seeds(loved: List<Loved>, n: Int, random: Random): List<Loved> {
        val pool = loved.take(200).toMutableList(); val out = ArrayList<Loved>(); val used = HashSet<String>()
        while (out.size < n && pool.isNotEmpty()) {
            var at = random.nextDouble() * pool.sumOf { it.weight }
            val i = pool.indexOfFirst { at -= it.weight; at <= 0 }.let { if (it < 0) pool.lastIndex else it }
            val s = pool.removeAt(i)
            if (used.add(Vibe.who(s.artist))) out += s
        }
        return out
    }

    /** Põe as conhecidas no meio das parecidas, só as de artistas que combinam com elas. */
    fun blend(seed: Loved, like: List<OnlineTrack>, loved: List<Loved>, random: Random): List<OnlineTrack> {
        val around = like.map { Vibe.who(it.artist) }.toSet() + Vibe.who(seed.artist)
        val there = like.map { Vibe.song(it.title) }.toSet() + Vibe.song(seed.title)
        val mine = loved.filter { Vibe.who(it.artist) in around && Vibe.song(it.title) !in there }.take(24).shuffled(random).take(10).iterator()
        val out = arrayListOf(seed.track())
        like.forEachIndexed { i, t -> out += t; if (i % 2 == 1 && mine.hasNext()) out += mine.next().track() }
        return out
    }
}

fun Loved.track() = OnlineTrack(title, artist, uri, cover)

/**
 * O gosto da pessoa, juntado do que ela ouve no app, das playlists e das contas que ela
 * ligar (curtidas de música do YouTube, Spotify, stats.fm). Fica só no aparelho.
 */
object Taste {
    @Serializable private data class Saved(val at: Long = 0, val lists: Map<String, List<Loved>> = emptyMap())

    const val YOUTUBE = "YouTube"; const val SPOTIFY = "Spotify"; const val STATS = "stats.fm"
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private var saved: Saved? = null
    private const val AGE = 12 * 60 * 60 * 1000L

    private val _sources = MutableStateFlow<List<TasteSource>>(emptyList())
    val sources: StateFlow<List<TasteSource>> = _sources

    /** Artistas de 0 a 1, da última conta feita. Serve para ordenar sem esperar. */
    @Volatile var artists: Map<String, Double> = emptyMap(); private set

    private fun file(c: Context) = File(c.filesDir, "gosto.json")

    /** Tudo de que a pessoa gosta, do que mais para o que menos. Nunca lança. */
    suspend fun loved(context: Context, fresh: Boolean = false): List<Loved> = lock.withLock {
        withContext(Dispatchers.IO) {
            val c = context.applicationContext
            var s = saved ?: runCatching { json.decodeFromString(Saved.serializer(), file(c).readText()) }.getOrDefault(Saved())
            val problems = HashMap<String, String>()
            val linked = linked(c)
            if (fresh || System.currentTimeMillis() - s.at > AGE || linked.any { it !in s.lists }) {
                val got = coroutineScope { linked.map { name -> async { name to runCatching { read(c, name) } } }.awaitAll() }
                // Falhou agora: continua valendo o que veio da última vez.
                val lists = got.mapNotNull { (name, r) ->
                    r.exceptionOrNull()?.let { problems[name] = it.message ?: "não respondeu" }
                    (r.getOrNull() ?: s.lists[name])?.let { name to it }
                }.toMap()
                s = Saved(System.currentTimeMillis(), lists)
                runCatching { file(c).writeText(json.encodeToString(Saved.serializer(), s)) }
            }
            saved = s
            _sources.value = listOf(YOUTUBE, SPOTIFY, STATS).map { TasteSource(it, it in linked, s.lists[it]?.size ?: 0, problems[it]) }
            TasteMath.merge(here(c) + s.lists.filterKeys { it in linked }.values.flatten()).also { artists = TasteMath.artists(it) }
        }
    }

    private suspend fun linked(c: Context) = buildList {
        if (GoogleAuth.lastSignedInAccount(c)?.let { GoogleAuth.hasYouTubeScope(it) } == true) add(YOUTUBE)
        if (SpotifyRepository(c).account.first().connected) add(SPOTIFY)
        if (StatsFm.user(c).isNotBlank()) add(STATS)
    }

    private suspend fun read(c: Context, name: String): List<Loved> = when (name) {
        YOUTUBE -> {
            val acc = GoogleAuth.lastSignedInAccount(c) ?: error("sem conta")
            val list = YouTubePlaylistsApi(GoogleAuth.fetchAccessToken(c, acc).getOrThrow()).likedMusic().getOrThrow()
            list.mapIndexed { i, t -> Loved(t.title, t.artist, t.metadataRef, t.thumbnailUrl.ifBlank { null }, 1.8 - i.toDouble() / list.size) }
        }
        SPOTIFY -> ranked(SpotifyRepository(c).favorites())
        else -> ranked(listOf(StatsFm.WEEKS to 2.4, StatsFm.MONTHS to 1.8, StatsFm.ALWAYS to 1.2).map { (range, w) -> StatsFm.tracks(StatsFm.user(c), range) to w })
    }

    private fun ranked(lists: List<Pair<List<OnlineTrack>, Double>>) = lists.flatMap { (l, w) -> l.mapIndexed { i, t -> Loved(t.title, t.artist, t.uri, t.coverUrl, w * (1 - 0.7 * i / l.size)) } }

    /** O que o próprio app sabe: ouvidas (as recentes pesam mais; pulada desconta) e playlists. */
    private suspend fun here(c: Context): List<Loved> {
        val db = MoonlightDatabase.get(c); val now = System.currentTimeMillis()
        val heard = db.musicHistoryDao().plays(now - 180L * 86_400_000).filterNot { it.artist.startsWith("Ao vivo") }.map {
            val days = (now - it.playedAt) / 86_400_000.0
            val w = if (it.listenedMs == -1L || it.listenedMs >= 30_000) 1.0 else if (it.listenedMs in 1..14_999) -0.5 else 0.0
            Loved(it.title, it.artist, it.uri, it.albumArtUri, w * 0.5.pow(days / 45))
        }
        return heard + db.playlistDao().allItems().map { Loved(it.title, it.artist, it.uri, it.albumArtUri, 0.5) }
    }
}
