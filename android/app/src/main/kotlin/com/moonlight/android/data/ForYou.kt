package com.moonlight.android.data

import android.content.Context
import com.moonlight.android.data.online.CardKind
import com.moonlight.android.data.online.CatalogCard
import com.moonlight.android.data.online.MusicCatalog
import com.moonlight.android.data.online.OnlineTrack
import com.moonlight.android.data.online.Vibe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import kotlin.random.Random

@Serializable data class Tune(val title: String, val artist: String, val uri: String, val cover: String? = null, val ms: Long = 0) {
    fun track() = OnlineTrack(title, artist, uri, cover, ms)
}
@Serializable data class Mix(val id: String, val title: String, val about: String, val tunes: List<Tune>) {
    val covers get() = tunes.mapNotNull { it.cover }.distinct()
}
@Serializable data class ForYouPage(val day: String = "", val mixes: List<Mix> = emptyList(), val ready: List<ReadyList> = emptyList())
/** Playlist pronta do YouTube Music que tem a ver com os artistas da pessoa. */
@Serializable data class ReadyList(val id: String, val title: String, val subtitle: String, val cover: String?) {
    fun card() = CatalogCard(CardKind.PLAYLIST, id, null, title, subtitle, cover)
}

/** Playlists e sugestões montadas do gosto da pessoa, novas a cada dia. */
object ForYou {
    const val NEW = "novas"; const val LOVED = "amadas"
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private val _page = MutableStateFlow(ForYouPage())
    val page: StateFlow<ForYouPage> = _page
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private fun file(c: Context) = File(c.filesDir, "para-voce.json")

    suspend fun load(context: Context, fresh: Boolean = false) = lock.withLock {
        val c = context.applicationContext
        val today = LocalDate.now().toString()
        if (_page.value.day.isEmpty()) withContext(Dispatchers.IO) { runCatching { _page.value = json.decodeFromString(ForYouPage.serializer(), file(c).readText()) } }
        if (!fresh && _page.value.day == today && _page.value.mixes.size > 1) return@withLock
        _busy.value = true
        try {
            val made = withContext(Dispatchers.Default) { build(c, today, fresh) }
            // Sem internet não apaga as de ontem.
            if (made.mixes.size > 1 || _page.value.mixes.isEmpty()) {
                _page.value = made
                withContext(Dispatchers.IO) { runCatching { file(c).writeText(json.encodeToString(ForYouPage.serializer(), made)) } }
            }
        } finally { _busy.value = false }
    }

    private suspend fun build(c: Context, day: String, fresh: Boolean): ForYouPage = coroutineScope {
        val loved = Taste.loved(c, fresh)
        if (loved.size < 3) return@coroutineScope ForYouPage(day)
        val random = Random(if (fresh) System.nanoTime() else day.hashCode().toLong())
        val seeds = TasteMath.seeds(loved, 6, random)
        val radios = seeds.map { s -> async { s to Vibe.like(s.uri, s.title, s.artist) } }.awaitAll().filter { it.second.isNotEmpty() }
        val names = seeds.map { it.artist }.filterNot { TrackMeta.isUnknown(it) }.take(3)
        val ready = names.map { n -> async { runCatching { MusicCatalog.artistByName(n) }.getOrNull()?.shelves?.flatMap { it.cards }.orEmpty().filter { it.kind == CardKind.PLAYLIST } } }.awaitAll()
        ForYouPage(day, mixes(loved, radios, random), interleave(ready).distinctBy { it.id }.take(12).map { ReadyList(it.id, it.title, it.subtitle, it.cover) })
    }

    private fun <T> interleave(l: List<List<T>>): List<T> = (0 until (l.maxOfOrNull { it.size } ?: 0)).flatMap { i -> l.mapNotNull { it.getOrNull(i) } }

    /** Monta as playlists. Sem rede, para testar. */
    fun mixes(loved: List<Loved>, radios: List<Pair<Loved, List<OnlineTrack>>>, random: Random): List<Mix> {
        val known = loved.map { Vibe.song(it.title) }.toSet()
        val love = TasteMath.artists(loved)
        val out = ArrayList<Mix>()
        // Descobertas: quem aparece perto de várias das preferidas sobe; o que já conhece sai.
        val score = LinkedHashMap<String, Pair<OnlineTrack, Double>>()
        radios.forEach { (_, l) ->
            l.forEachIndexed { i, t ->
                val k = Vibe.song(t.title)
                if (k !in known) score[k] = t to (score[k]?.second ?: 0.0) + (1 - i / 60.0) * (1 + 0.6 * (love[Vibe.who(t.artist)] ?: 0.0))
            }
        }
        val fresh = score.values.sortedByDescending { it.second }.take(40).map { it.first }
        if (fresh.size >= 8) out += Mix(NEW, "Novas para você", "Músicas que você ainda não ouviu aqui, perto do que você gosta", fresh.map { it.tune() })
        radios.take(5).forEach { (seed, l) ->
            val tunes = TasteMath.blend(seed, l.take(40), loved, random).distinctBy { Vibe.song(it.title) }
            val name = if (TrackMeta.isUnknown(seed.artist)) seed.title else com.moonlight.android.data.online.MusicParser.mainArtist(seed.artist)
            if (tunes.size >= 8) out += Mix("mix-${Vibe.who(name)}", "Mix $name", l.map { it.artist.substringBefore(",").trim() }.distinct().filter { it != name }.take(3).joinToString(", "), tunes.map { it.tune() })
        }
        if (loved.size >= 8) out += Mix(LOVED, "Suas preferidas", "As que você mais ouve e curte", loved.take(60).map { it.track().tune() })
        return out
    }

    private fun OnlineTrack.tune() = Tune(title, artist, uri, coverUrl, durationMs)

    private val lastSeeds = ArrayDeque<String>()

    /**
     * Aleatório inteligente: sorteia uma das suas e segue na vibe dela, com outras suas no meio.
     * [spare] são músicas do aparelho, para quem ainda não tem gosto anotado. Vazio = sem internet.
     */
    suspend fun shuffle(context: Context, spare: List<Loved>): List<OnlineTrack> {
        val loved = Taste.loved(context).ifEmpty { spare }
        for (seed in TasteMath.seeds(loved.filter { it.uri !in lastSeeds }.ifEmpty { loved }, 3, Random.Default)) {
            val like = Vibe.like(seed.uri, seed.title, seed.artist)
            if (like.size < 5) continue
            lastSeeds.addLast(seed.uri); while (lastSeeds.size > 12) lastSeeds.removeFirst()
            return TasteMath.blend(seed, like.take(30), loved, Random.Default).distinctBy { Vibe.song(it.title) }
        }
        return emptyList()
    }
}
