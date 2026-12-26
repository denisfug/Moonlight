package com.moonlight.android.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

/**
 * Fontes de música que a pessoa liga na loja. Todas têm API aberta: quem busca e
 * toca é data/online/MusicSources.kt. YOUTUBE ficou só para ler bancos antigos.
 */
enum class SourceType { SUBSONIC, INTERNET_ARCHIVE, AUDIUS, YOUTUBE, RADIO }

class SourceTypeConverter {
    @TypeConverter
    fun fromSourceType(value: SourceType): String = value.name

    @TypeConverter
    fun toSourceType(value: String): SourceType = SourceType.valueOf(value)
}

@Entity(tableName = "stream_source")
data class StreamSource(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: SourceType,
    val label: String,          // nome dado pelo usuário
    val baseUrl: String = "",   // Subsonic: URL do servidor
    val username: String = "",  // Subsonic: usuário
    val password: String = "",  // Subsonic: senha (armazenada só localmente)
    val apiKey: String = "",    // YouTube: chave de API do usuário (console.cloud.google.com)
    val enabled: Boolean = true,
    val lastTestOk: Boolean? = null,
    val lastTestMessage: String = "",
    val lastTestedAt: Long = 0
)

@Dao
interface StreamSourceDao {
    @Query("SELECT * FROM stream_source ORDER BY id ASC")
    fun observeAll(): Flow<List<StreamSource>>

    @Query("SELECT * FROM stream_source ORDER BY id ASC")
    suspend fun all(): List<StreamSource>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(source: StreamSource): Long

    @Delete
    suspend fun delete(source: StreamSource)

    @Query("UPDATE stream_source SET lastTestOk = :ok, lastTestMessage = :message, lastTestedAt = :at WHERE id = :id")
    suspend fun updateTestResult(id: Long, ok: Boolean, message: String, at: Long)
}
