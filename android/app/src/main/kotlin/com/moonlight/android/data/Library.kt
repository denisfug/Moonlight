package com.moonlight.android.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// ──────────────────────────────────────────────────────────────
// Data model — mirrors LibraryItem in the C++ core (src/library/library.hpp)
// ──────────────────────────────────────────────────────────────

@Serializable
@Entity(tableName = "library_item")
data class LibraryItem(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val id: String = "",             // meta id (movie/series/channel)
    val type: String = "",           // movie | series | tv | channel
    val name: String = "",
    val poster: String = "",
    val videoId: String = "",        // episode id for series progress
    val season: Int = 0,
    val episode: Int = 0,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val updatedAt: Long = 0,
    val isFavorite: Boolean = false
) {
    val progress: Double get() = if (durationMs > 0) positionMs.toDouble() / durationMs else 0.0
    val isFinished: Boolean get() = progress >= 0.92
}

// ──────────────────────────────────────────────────────────────
// Room DAO
// ──────────────────────────────────────────────────────────────

@Dao
interface LibraryDao {
    @Query("SELECT * FROM library_item WHERE isFavorite = 1 ORDER BY updatedAt DESC")
    fun favorites(): Flow<List<LibraryItem>>

    @Query("SELECT * FROM library_item WHERE positionMs > 0 AND (CAST(positionMs AS REAL)/durationMs) < 0.92 ORDER BY updatedAt DESC LIMIT :max")
    fun continueWatching(max: Int = 20): Flow<List<LibraryItem>>

    @Query("SELECT * FROM library_item ORDER BY updatedAt DESC LIMIT :max")
    fun history(max: Int = 300): Flow<List<LibraryItem>>

    @Query("SELECT * FROM library_item WHERE id = :id AND isFavorite = 1 LIMIT 1")
    suspend fun findFavorite(id: String): LibraryItem?

    @Query("SELECT * FROM library_item WHERE id = :id AND videoId = :videoId ORDER BY (positionMs > 0) DESC, updatedAt DESC LIMIT 1")
    suspend fun findProgress(id: String, videoId: String): LibraryItem?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: LibraryItem)

    @Query("UPDATE library_item SET isFavorite = 0 WHERE id = :id")
    suspend fun removeFavorite(id: String)

    /** Versões até a 01.82 criavam uma linha nova a cada 5 s de vídeo: sobra só a mais recente de cada. */
    @Query("DELETE FROM library_item WHERE isFavorite = 0 AND rowId NOT IN (SELECT MAX(rowId) FROM library_item WHERE isFavorite = 0 GROUP BY id, videoId)")
    suspend fun dropCopies()

    @Query("SELECT * FROM library_item")
    suspend fun all(): List<LibraryItem>
}

// ──────────────────────────────────────────────────────────────
// Room Database
// ──────────────────────────────────────────────────────────────

@Database(
    entities = [
        LibraryItem::class, StreamSource::class, MoonlightAccountEntity::class,
        com.moonlight.android.data.addon.AddonSourceEntity::class,
        MusicHistoryEntry::class,
        PlaylistEntity::class, PlaylistItemEntity::class
    ],
    version = 9,  // v9: playlists que acompanham o YouTube
    //  // v8: tempo ouvido no histórico de música
    //  // v7: descrição da playlist
    //  // v6: PlaylistEntity/PlaylistItemEntity (playlists de usuário, ver docs/MOCHY_MUSIC_COMPARISON.md)
    exportSchema = false
)
@TypeConverters(SourceTypeConverter::class)
abstract class MoonlightDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun sourceDao(): StreamSourceDao
    abstract fun accountDao(): AccountDao
    abstract fun addonSourceDao(): com.moonlight.android.data.addon.AddonSourceDao
    abstract fun musicHistoryDao(): MusicHistoryDao
    abstract fun playlistDao(): PlaylistDao

    companion object {
        private val V6_TO_V7 = object : androidx.room.migration.Migration(6, 7) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlist ADD COLUMN about TEXT NOT NULL DEFAULT ''")
            }
        }
        private val V7_TO_V8 = object : androidx.room.migration.Migration(7, 8) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE music_history_entry ADD COLUMN listenedMs INTEGER NOT NULL DEFAULT -1")
            }
        }
        private val V8_TO_V9 = object : androidx.room.migration.Migration(8, 9) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlist ADD COLUMN source TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE playlist ADD COLUMN hidden TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE playlist_item ADD COLUMN synced INTEGER NOT NULL DEFAULT 0")
            }
        }
        @Volatile private var INSTANCE: MoonlightDatabase? = null
        fun get(context: Context): MoonlightDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext,
                MoonlightDatabase::class.java,
                "moonlight.db"
            )
                .addMigrations(V6_TO_V7, V7_TO_V8, V8_TO_V9)
                // Só para bancos anteriores à v6. Daqui em diante toda mudança leva migração: aqui moram as playlists da pessoa.
                .fallbackToDestructiveMigrationFrom(1, 2, 3, 4, 5)
                .build().also { INSTANCE = it }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Repository — same semantics as Library C++ (last-write-wins by updatedAt)
// ──────────────────────────────────────────────────────────────

class LibraryRepository(private val dao: LibraryDao) {

    val favorites: Flow<List<LibraryItem>> = dao.favorites()
    val continueWatching: Flow<List<LibraryItem>> = dao.continueWatching()
    val history: Flow<List<LibraryItem>> = dao.history()

    suspend fun toggleFavorite(item: LibraryItem, now: Long = System.currentTimeMillis()) {
        val existing = dao.findFavorite(item.id)
        if (existing != null) {
            dao.removeFavorite(item.id)
        } else {
            dao.upsert(item.copy(isFavorite = true, updatedAt = now))
        }
    }

    suspend fun updateProgress(item: LibraryItem, now: Long = System.currentTimeMillis()) {
        val existing = dao.findProgress(item.id, item.videoId)
        if (existing == null || now > existing.updatedAt) {
            // Mesma linha, não uma nova: repetido em "Continuar assistindo" derrubava a aba Filmes.
            dao.upsert(item.copy(rowId = existing?.rowId ?: 0, isFavorite = existing?.isFavorite ?: false, updatedAt = now))
        }
    }

    // ── Device sync — mirrors Library::exportJson() / mergeFrom() ──

    @Serializable
    private data class SyncPayload(val version: Int, val favorites: List<LibraryItem>, val history: List<LibraryItem>)

    suspend fun exportJson(): String {
        val all = dao.all()
        val favs = all.filter { it.isFavorite }
        val hist = all.sortedByDescending { it.updatedAt }
        return Json.encodeToString(SyncPayload.serializer(), SyncPayload(1, favs, hist))
    }

    suspend fun mergeFrom(json: String, now: Long = System.currentTimeMillis()): Boolean {
        return try {
            val payload = Json.decodeFromString(SyncPayload.serializer(), json)
            // Favorites: union by id
            for (remote in payload.favorites) {
                if (dao.findFavorite(remote.id) == null) {
                    dao.upsert(remote.copy(rowId = 0, isFavorite = true,
                        updatedAt = if (remote.updatedAt > 0) remote.updatedAt else now))
                }
            }
            // History: last-write-wins by updatedAt per (id, videoId)
            for (remote in payload.history) {
                val local = dao.findProgress(remote.id, remote.videoId)
                if (local == null || remote.updatedAt > local.updatedAt) {
                    dao.upsert(remote.copy(rowId = local?.rowId ?: 0))
                }
            }
            true
        } catch (e: Exception) {
            false
        }
    }
}
