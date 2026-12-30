package com.moonlight.android.data.addon

import com.moonlight.android.data.LibraryDao
import com.moonlight.android.data.LibraryItem
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/** Uma fileira de recomendação. */
data class FilmPick(val title: String, val items: List<Stremio.MetaPreview>)

/** Recomenda filmes e séries pelo que a pessoa viu e favoritou, com os catálogos que ela já tem. */
class FilmTaste(private val manager: AddonSourceManager, private val dao: LibraryDao) {
    suspend fun picks(type: String): List<FilmPick> = coroutineScope {
        val all = dao.all().filter { it.type == "movie" || it.type == "series" }
        if (all.isEmpty()) return@coroutineScope emptyList()
        val taken = all.map { it.id }.toSet()
        val last = all.groupBy { it.id }.values.map { l -> l.maxBy { it.updatedAt } to l.maxOf(::weight) }.filter { it.second > 0 }.sortedByDescending { it.first.updatedAt }.take(10)
        val known = last.map { (item, w) -> async { withTimeoutOrNull(10_000) { manager.fetchMetaById(0, item.type, item.id).getOrNull() }?.let { Triple(item, it.preview.genres, w) } } }.awaitAll().filterNotNull()
        val genres = genreScores(known.map { it.second to it.third })
        val shelves = manager.browsableCatalogs(type)
        // Os três gêneros preferidos mais os do último visto.
        val recent = known.firstOrNull { it.first.type == type }
        val wanted = (genres.entries.sortedByDescending { it.value }.take(3).map { it.key } + recent?.second.orEmpty().take(2)).distinct()
        val found = wanted.flatMap { g ->
            shelves.filter { (_, c) -> c.extra.any { e -> e.name == "genre" && e.options.any { it.equals(g, true) } } }.take(2).map { (s, c) ->
                async { withTimeoutOrNull(12_000) { manager.fetchCatalog(s, c, extra = listOf("genre" to g)).getOrNull() }.orEmpty().map { m -> if (m.genres.isEmpty()) m.copy(genres = listOf(g)) else m } }
            }
        }.awaitAll().flatten().filter { it.id !in taken && it.poster.isNotBlank() }.distinctBy { it.id }
        rows(found, genres, recent?.let { it.first.name to it.second })
    }

    companion object {
        /** Favorito e filme visto até o fim dizem mais que um começado; largar nos primeiros minutos não conta. */
        fun weight(i: LibraryItem) = if (i.isFavorite) 2.0 else if (i.isFinished) 1.6 else if (i.progress > 0.15) 1.0 else 0.0

        fun genreScores(seen: List<Pair<List<String>, Double>>): Map<String, Double> {
            val sum = HashMap<String, Double>()
            seen.forEach { (g, w) -> g.take(4).forEachIndexed { i, name -> sum[name] = (sum[name] ?: 0.0) + w / (1 + i * 0.4) } }
            val top = sum.values.maxOrNull() ?: return emptyMap()
            return sum.mapValues { it.value / top }
        }

        private fun note(m: Stremio.MetaPreview) = (m.imdbRating.toDoubleOrNull() ?: 6.0) / 10

        fun rows(found: List<Stremio.MetaPreview>, genres: Map<String, Double>, last: Pair<String, List<String>>?): List<FilmPick> {
            val out = ArrayList<FilmPick>()
            val best = found.sortedByDescending { m -> m.genres.sumOf { genres[it] ?: -0.15 } + 1.5 * note(m) }.take(30)
            if (best.size >= 4) out += FilmPick("Recomendados para você", best)
            if (last != null && last.second.isNotEmpty()) {
                val shown = best.take(6).map { it.id }.toSet()
                val near = found.filter { it.id !in shown }.map { it to it.genres.count { g -> g in last.second } }.filter { it.second >= minOf(2, last.second.size) }
                    .sortedByDescending { (m, n) -> n + note(m) }.map { it.first }.take(20)
                if (near.size >= 4) out += FilmPick("Porque você viu ${last.first}", near)
            }
            return out
        }
    }
}
