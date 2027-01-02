package com.moonlight.android.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Histórico de reprodução musical — gap identificado no estudo do Mochy
 * Music (docs/MOCHY_MUSIC_COMPARISON.md): o Moonlight Android não tinha
 * nenhum histórico dedicado, apenas a fila nativa do ExoPlayer (perdida ao
 * trocar de faixa). Implementação própria, independente do Mochy.
 */
@Entity(tableName = "music_history_entry")
data class MusicHistoryEntry(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val title: String,
    val artist: String,
    val uri: String,
    val albumArtUri: String? = null,
    val playedAt: Long,
    /** Quanto tocou de verdade. -1 = anotado por uma versão que ainda não media. */
    @androidx.room.ColumnInfo(defaultValue = "-1") val listenedMs: Long = -1
)

data class TopSong(val title: String, val artist: String, val uri: String, val cover: String?, val plays: Int, val ms: Long)
data class TopArtist(val artist: String, val cover: String?, val plays: Int, val ms: Long)
data class Totals(val plays: Int, val songs: Int, val artists: Int, val ms: Long)

/** Conta como ouvida a partir de 30 segundos, a mesma régua dos outros serviços. Rádio ao vivo não é música nem artista. */
private const val HEARD = "playedAt >= :since AND playedAt < :until AND (listenedMs >= 30000 OR listenedMs = -1) AND artist NOT LIKE 'Ao vivo%'"

@Dao
interface MusicHistoryDao {
    @Insert
    suspend fun insert(entry: MusicHistoryEntry): Long

    @Insert
    suspend fun insertAll(entries: List<MusicHistoryEntry>)

    @Query("UPDATE music_history_entry SET listenedMs = :ms WHERE rowId = :id")
    suspend fun setListened(id: Long, ms: Long)

    @Query("SELECT title, artist, MAX(uri) AS uri, MAX(albumArtUri) AS cover, COUNT(*) AS plays, SUM(MAX(listenedMs, 0)) AS ms FROM music_history_entry WHERE $HEARD GROUP BY title, artist ORDER BY plays DESC, ms DESC LIMIT 10")
    suspend fun topSongs(since: Long, until: Long): List<TopSong>

    @Query("SELECT artist, MAX(albumArtUri) AS cover, COUNT(*) AS plays, SUM(MAX(listenedMs, 0)) AS ms FROM music_history_entry WHERE $HEARD AND artist != '' GROUP BY artist ORDER BY plays DESC, ms DESC LIMIT 5")
    suspend fun topArtists(since: Long, until: Long): List<TopArtist>

    @Query("SELECT playedAt FROM music_history_entry WHERE $HEARD")
    suspend fun heardAt(since: Long, until: Long): List<Long>

    @Query("SELECT COUNT(*) AS plays, COUNT(DISTINCT title || artist) AS songs, COUNT(DISTINCT artist) AS artists, COALESCE(SUM(MAX(listenedMs, 0)), 0) AS ms FROM music_history_entry WHERE $HEARD")
    suspend fun totals(since: Long, until: Long): Totals

    @Query("SELECT * FROM music_history_entry WHERE playedAt >= :since ORDER BY playedAt DESC LIMIT 300")
    suspend fun since(since: Long): List<MusicHistoryEntry>

    @Query("SELECT * FROM music_history_entry WHERE playedAt >= :since ORDER BY playedAt DESC LIMIT 4000")
    suspend fun plays(since: Long): List<MusicHistoryEntry>

    @Query("SELECT * FROM music_history_entry ORDER BY playedAt")
    suspend fun all(): List<MusicHistoryEntry>

    // Lista deduplicada por faixa (uri), mostrando só a reprodução mais recente de cada uma.
    @Query(
        """
        SELECT * FROM music_history_entry
        WHERE rowId IN (
            SELECT MAX(rowId) FROM music_history_entry GROUP BY uri
        )
        ORDER BY playedAt DESC
        LIMIT :max
        """
    )
    fun recent(max: Int = 50): Flow<List<MusicHistoryEntry>>

    @Query("DELETE FROM music_history_entry")
    suspend fun clear()
}

class MusicHistoryRepository(private val dao: MusicHistoryDao) {
    val recent: Flow<List<MusicHistoryEntry>> = dao.recent()

    suspend fun clear() = dao.clear()
}
