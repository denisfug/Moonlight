package com.moonlight.android.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Playlists de usuário — gap identificado no estudo do Mochy Music
 * (docs/MOCHY_MUSIC_COMPARISON.md): o Moonlight só tinha favoritos
 * (LibraryItem.isFavorite), não playlists nomeadas com várias faixas.
 * Implementação própria, local (Room), sem nenhuma dependência externa ou
 * de licença — não há nada equivalente ao código do Mochy aqui.
 */
@Entity(tableName = "playlist")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    @androidx.room.ColumnInfo(defaultValue = "") val about: String = "",
    /** De onde a playlist é acompanhada: "yt:ID" (link público) ou "ytme:ID" (da conta). Vazio = só do app. */
    @androidx.room.ColumnInfo(defaultValue = "") val source: String = "",
    /** Músicas tiradas aqui no app, uma por linha: não voltam na próxima conferida. */
    @androidx.room.ColumnInfo(defaultValue = "") val hidden: String = ""
)

@Entity(tableName = "playlist_item")
data class PlaylistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val title: String,
    val artist: String,
    val uri: String,
    val albumArtUri: String? = null,
    val position: Int = 0,
    val addedAt: Long = System.currentTimeMillis(),
    /** Veio da playlist acompanhada. O que a pessoa pôs aqui à mão nunca sai sozinho. */
    @androidx.room.ColumnInfo(defaultValue = "0") val synced: Boolean = false
)

data class PlaylistWithCount(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val about: String,
    val source: String,
    val trackCount: Int,
    /** Capas das primeiras músicas, separadas por quebra de linha. */
    val covers: String?
)

@Dao
interface PlaylistDao {
    @Query(
        """
        SELECT p.id as id, p.name as name, p.createdAt as createdAt, p.about as about, p.source as source,
               (SELECT COUNT(*) FROM playlist_item i WHERE i.playlistId = p.id) as trackCount,
               (SELECT GROUP_CONCAT(art, char(10)) FROM (SELECT DISTINCT albumArtUri as art FROM playlist_item i
                 WHERE i.playlistId = p.id AND albumArtUri IS NOT NULL ORDER BY position LIMIT 4)) as covers
        FROM playlist p
        ORDER BY p.createdAt DESC
        """
    )
    fun playlists(): Flow<List<PlaylistWithCount>>

    @Query("SELECT * FROM playlist_item WHERE playlistId = :playlistId ORDER BY position ASC, addedAt ASC")
    fun itemsOf(playlistId: Long): Flow<List<PlaylistItemEntity>>

    @Query("SELECT name FROM playlist WHERE id = :playlistId LIMIT 1")
    suspend fun nameOf(playlistId: Long): String?

    @Query("SELECT id FROM playlist WHERE name = :name LIMIT 1")
    suspend fun idByName(name: String): Long?

    @Query("SELECT * FROM playlist WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): PlaylistEntity?

    @Query("SELECT id FROM playlist WHERE source != ''")
    suspend fun followed(): List<Long>

    @Query("SELECT * FROM playlist_item WHERE playlistId = :playlistId")
    suspend fun itemsNow(playlistId: Long): List<PlaylistItemEntity>

    @Query("SELECT * FROM playlist_item ORDER BY addedAt DESC LIMIT 2000")
    suspend fun allItems(): List<PlaylistItemEntity>

    @Query("UPDATE playlist SET source = :source WHERE id = :id")
    suspend fun setSource(id: Long, source: String)

    @Query("UPDATE playlist SET hidden = :hidden WHERE id = :id")
    suspend fun setHidden(id: Long, hidden: String)

    @Query("UPDATE playlist_item SET synced = 1 WHERE playlistId = :playlistId AND uri = :uri")
    suspend fun markSynced(playlistId: Long, uri: String)

    @Insert
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("DELETE FROM playlist WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query("UPDATE playlist SET name = :name, about = :about WHERE id = :playlistId")
    suspend fun editPlaylist(playlistId: Long, name: String, about: String)

    @Query("DELETE FROM playlist_item WHERE playlistId = :playlistId")
    suspend fun deleteItemsOf(playlistId: Long)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_item WHERE playlistId = :playlistId")
    suspend fun nextPosition(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItem(item: PlaylistItemEntity)

    @Query("DELETE FROM playlist_item WHERE id = :itemId")
    suspend fun removeItem(itemId: Long)

    @Update
    suspend fun updateItem(item: PlaylistItemEntity)

    @Query("SELECT EXISTS(SELECT 1 FROM playlist_item WHERE playlistId = :playlistId AND uri = :uri)")
    suspend fun containsUri(playlistId: Long, uri: String): Boolean

    @Transaction
    suspend fun deletePlaylistWithItems(playlistId: Long) {
        deleteItemsOf(playlistId)
        deletePlaylist(playlistId)
    }
}

class PlaylistRepository(private val dao: PlaylistDao) {
    val playlists: Flow<List<PlaylistWithCount>> = dao.playlists()

    fun itemsOf(playlistId: Long): Flow<List<PlaylistItemEntity>> = dao.itemsOf(playlistId)

    suspend fun create(name: String, about: String = ""): Long = dao.insertPlaylist(PlaylistEntity(name = name, about = about))

    /** Usa a playlist existente com esse nome exato, ou cria uma nova. Usado pela importação
     * (ver [MochyImport]) para ser seguro rodar mais de uma vez sem duplicar playlists. */
    suspend fun findOrCreate(name: String): Long = dao.idByName(name) ?: dao.insertPlaylist(PlaylistEntity(name = name))

    suspend fun delete(playlistId: Long) = dao.deletePlaylistWithItems(playlistId)

    suspend fun edit(playlistId: Long, name: String, about: String) {
        if (name.isBlank()) return
        dao.editPlaylist(playlistId, name.trim(), about.trim())
    }

    /** Adiciona a faixa se ainda não estiver na playlist (evita duplicatas). */
    suspend fun addTrack(playlistId: Long, title: String, artist: String, uri: String, albumArtUri: String?): Boolean {
        if (dao.containsUri(playlistId, uri)) return false
        val position = dao.nextPosition(playlistId)
        dao.insertItem(
            PlaylistItemEntity(
                playlistId = playlistId, title = title, artist = artist,
                uri = uri, albumArtUri = albumArtUri, position = position
            )
        )
        return true
    }

    suspend fun removeItem(item: PlaylistItemEntity) {
        dao.removeItem(item.id)
        val p = dao.byId(item.playlistId) ?: return
        if (item.synced && p.source.isNotBlank()) dao.setHidden(p.id, (p.hidden.lines() + item.uri).filter { it.isNotBlank() }.distinct().joinToString("\n"))
    }

    /** Desfaz uma remoção, no mesmo lugar da lista. */
    suspend fun putBack(item: PlaylistItemEntity) {
        dao.insertItem(item.copy(id = 0))
        dao.byId(item.playlistId)?.let { p -> dao.setHidden(p.id, p.hidden.lines().filter { it.isNotBlank() && it != item.uri }.joinToString("\n")) }
    }

    /** Troca a posição de duas faixas (usado por "mover para cima/baixo" na UI). */
    suspend fun swapPositions(a: PlaylistItemEntity, b: PlaylistItemEntity) {
        dao.updateItem(a.copy(position = b.position))
        dao.updateItem(b.copy(position = a.position))
    }

    suspend fun nameOf(playlistId: Long): String? = dao.nameOf(playlistId)
}
