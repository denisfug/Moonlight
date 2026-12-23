package com.moonlight.android.data

/**
 * Arquivos baixados costumam vir sem tag de artista ("<unknown>") e com tudo
 * no título: "Alee - TUDO DE NOVO (Lyrics)". Separa artista e título para a
 * lista ficar legível e para a busca de letra e o scrobble acertarem.
 */
object TrackMeta {
    private val NOISE = Regex(
        """\s*[(\[](?:official\s*)?(?:lyrics?|lyric video|letra|legendado|tradu[cç][aã]o|clipe oficial|[aá]udio oficial|audio|official(?: music)? video|official audio|visualizer|hd|4k)[^)\]]*[)\]]""",
        RegexOption.IGNORE_CASE
    )

    fun isUnknown(artist: String?) =
        artist.isNullOrBlank() || artist == "<unknown>" || artist == "Artista desconhecido"

    fun clean(title: String, artist: String?): Pair<String, String> {
        val t = title.replace(NOISE, "").trim().trimEnd('_').trim().ifBlank { title }
        if (!isUnknown(artist)) return t to artist!!
        val cut = t.indexOf(" - ")
        if (cut <= 0 || cut >= t.length - 3) return t to "Artista desconhecido"
        val a = t.substring(0, cut).trim().removePrefix("@")
        val name = t.substring(cut + 3).trim()
        return if (a.isBlank() || name.isBlank()) t to "Artista desconhecido" else name to a
    }
}
