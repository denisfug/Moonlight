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
    val playedAt: Long
)

@Dao
interface MusicHistoryDao {
    @Insert
    suspend fun insert(entry: MusicHistoryEntry)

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

    suspend fun record(title: String, artist: String, uri: String, albumArtUri: String?, now: Long = System.currentTimeMillis()) {
        if (title.isBlank()) return
        dao.insert(MusicHistoryEntry(title = title, artist = artist, uri = uri, albumArtUri = albumArtUri, playedAt = now))
    }

    suspend fun clear() = dao.clear()
}
