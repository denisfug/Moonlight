package com.moonlight.android.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

// ──────────────────────────────────────────────────────────────
// Fontes de streaming — modelo real (persistido), sem stub.
//
// Cada fonte usa SOMENTE API pública/autorizada do próprio serviço:
//   - Subsonic/Navidrome: API Subsonic aberta (servidor do próprio usuário).
//   - Internet Archive:   API pública archive.org (sem chave).
//   - Audius:             API pública Audius (sem chave).
//   - YouTube:            YouTube Data API v3 oficial — metadados apenas
//                         (busca/capa/duração). NÃO fornece stream de áudio:
//                         extração de stream do YouTube é proibida pelos
//                         Termos de Serviço do YouTube e pelas políticas da
//                         API — não implementada aqui nem em nenhum lugar
//                         do projeto.
// ──────────────────────────────────────────────────────────────

enum class SourceType { SUBSONIC, INTERNET_ARCHIVE, AUDIUS, YOUTUBE }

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

// Resultado de um teste de conexão real (não simulado).
sealed class SourceTestResult {
    data class Ok(val message: String) : SourceTestResult()
    data class Fail(val message: String) : SourceTestResult()
}

class SourceRepository(
    private val dao: StreamSourceDao,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()
) {
    val sources: Flow<List<StreamSource>> = dao.observeAll()

    suspend fun add(source: StreamSource): Long = dao.upsert(source)
    suspend fun remove(source: StreamSource) = dao.delete(source)

    /**
     * Testa a fonte de verdade fazendo uma requisição real ao serviço.
     * Não há simulação: se o servidor não responder, o teste falha.
     */
    suspend fun test(source: StreamSource): SourceTestResult = withContext(Dispatchers.IO) {
        try {
            when (source.type) {
                SourceType.SUBSONIC -> testSubsonic(source)
                SourceType.INTERNET_ARCHIVE -> testInternetArchive()
                SourceType.AUDIUS -> testAudius()
                SourceType.YOUTUBE -> testYouTube(source)
            }
        } catch (e: Exception) {
            SourceTestResult.Fail(e.message ?: "Erro de conexão")
        }
    }

    suspend fun testAndPersist(source: StreamSource): SourceTestResult {
        val result = test(source)
        if (source.id != 0L) {
            val ok = result is SourceTestResult.Ok
            val msg = when (result) {
                is SourceTestResult.Ok -> result.message
                is SourceTestResult.Fail -> result.message
            }
            dao.updateTestResult(source.id, ok, msg, System.currentTimeMillis())
        }
        return result
    }

    // Subsonic/Navidrome: endpoint ping.view — API Subsonic pública, servidor do próprio usuário.
    private fun testSubsonic(source: StreamSource): SourceTestResult {
        if (source.baseUrl.isBlank()) return SourceTestResult.Fail("URL do servidor vazia")
        val base = source.baseUrl.trimEnd('/')
        val url = "$base/rest/ping.view?u=${source.username}&p=${source.password}" +
            "&v=1.16.1&c=MoonlightHB&f=json"
        val req = Request.Builder().url(url).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return SourceTestResult.Fail("HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            val root = Json.parseToJsonElement(body).jsonObject
            val subsonicResponse = root["subsonic-response"]?.jsonObject
            val status = subsonicResponse?.get("status")?.jsonPrimitive?.content
            return if (status == "ok") SourceTestResult.Ok("Conectado ao servidor Subsonic/Navidrome")
            else SourceTestResult.Fail("Servidor recusou: ${subsonicResponse?.get("error")?.jsonObject?.get("message")?.jsonPrimitive?.content ?: "credenciais inválidas"}")
        }
    }

    // Internet Archive: API pública de busca — sem chave.
    private fun testInternetArchive(): SourceTestResult {
        val url = "https://archive.org/advancedsearch.php?q=mediatype:audio&rows=1&output=json"
        val req = Request.Builder().url(url).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return SourceTestResult.Fail("HTTP ${resp.code}")
            return SourceTestResult.Ok("Internet Archive respondendo normalmente")
        }
    }

    // Audius: API pública (precisa descobrir um host de discovery node ativo).
    private fun testAudius(): SourceTestResult {
        val req = Request.Builder().url("https://api.audius.co").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return SourceTestResult.Fail("HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            val list = Json.parseToJsonElement(body).jsonObject["data"]?.jsonArray
            val host = list?.firstOrNull()?.jsonPrimitive?.content
            return if (host != null) SourceTestResult.Ok("Audius: nó $host disponível")
            else SourceTestResult.Fail("Nenhum nó Audius disponível no momento")
        }
    }

    // YouTube Data API v3 — oficial, metadados apenas. Exige chave do usuário
    // (console.cloud.google.com → APIs & Services → Credentials → API Key,
    // com "YouTube Data API v3" ativada no projeto).
    private fun testYouTube(source: StreamSource): SourceTestResult {
        if (source.apiKey.isBlank()) {
            return SourceTestResult.Fail(
                "Informe uma chave de API do YouTube Data API v3 (console.cloud.google.com)"
            )
        }
        val url = "https://www.googleapis.com/youtube/v3/search" +
            "?part=snippet&q=test&type=video&maxResults=1&key=${source.apiKey}"
        val req = Request.Builder().url(url).build()
        http.newCall(req).execute().use { resp ->
            return when {
                resp.isSuccessful -> SourceTestResult.Ok("Chave válida — YouTube Data API v3 respondendo")
                resp.code == 403 -> SourceTestResult.Fail(
                    "Chave inválida, API não ativada no projeto, ou cota excedida (HTTP 403)"
                )
                else -> SourceTestResult.Fail("HTTP ${resp.code}")
            }
        }
    }

    companion object {
        fun get(context: Context): SourceRepository =
            SourceRepository(MoonlightDatabase.get(context).sourceDao())
    }
}
