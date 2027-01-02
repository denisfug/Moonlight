package com.moonlight.android.data

import android.content.Context
import com.moonlight.android.data.online.OnlineTrack
import com.moonlight.android.data.online.Vibe
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.random.Random

/** Músicas que combinam com uma playlist e ainda não estão nela. */
object Recommend {
    /** [round] muda a cada "Trocar": parte de outras músicas da playlist. Vazia = parte do gosto da pessoa. */
    suspend fun forPlaylist(context: Context, items: List<PlaylistItemEntity>, round: Int): List<OnlineTrack> = coroutineScope {
        val from = items.map { Loved(it.title, it.artist, it.uri, it.albumArtUri) }.ifEmpty { Taste.loved(context) }
        val seeds = TasteMath.seeds(from.shuffled(Random(round)), 5, Random(round))
        val have = items.map { Vibe.song(it.title) }.toSet()
        val lists = seeds.map { s -> async { Vibe.like(s.uri, s.title, s.artist, emptySet(), have) } }.awaitAll()
        rank(lists, have)
    }

    /** A que aparece perto de mais de uma música da playlist vem antes. No máximo duas por artista. */
    fun rank(lists: List<List<OnlineTrack>>, have: Set<String>, max: Int = 30): List<OnlineTrack> {
        val score = LinkedHashMap<String, Pair<OnlineTrack, Double>>()
        lists.forEach { l -> l.forEachIndexed { i, t ->
            val k = Vibe.song(t.title) + "|" + Vibe.who(t.artist)
            if (Vibe.song(t.title) !in have) score[k] = t to ((score[k]?.second ?: 0.0) + 1.0 / (i + 4))
        } }
        val per = HashMap<String, Int>()
        return score.values.sortedByDescending { it.second }.map { it.first }.filter { t -> per.merge(Vibe.who(t.artist), 1, Int::plus)!! <= 2 }.take(max)
    }
}
