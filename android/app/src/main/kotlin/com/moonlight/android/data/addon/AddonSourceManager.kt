package com.moonlight.android.data.addon

import android.content.Context
import androidx.room.*
import com.moonlight.android.data.MoonlightDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Gerencia os addons de catálogo (filmes/séries) que o usuário adiciona pela
 * URL do manifest.json — porte Kotlin de src/addons/source_manager.hpp/.cpp.
 *
 * Nada aqui baixa, armazena ou executa conteúdo do addon além de dados JSON.
 * Streams do tipo torrent (P2P) e YouTube são reconhecidos mas nunca
 * reproduzidos (ver Stremio.Stream.playableHere), igual ao Desktop.
 */
@Entity(tableName = "addon_source")
data class AddonSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val manifestUrl: String,
    val enabled: Boolean = true,
    val manifestJson: String = "",   // manifest validado, cacheado localmente
    val name: String = "",
    val lastError: String = "",
    val updatedAt: Long = 0
)

@Dao
interface AddonSourceDao {
    @Query("SELECT * FROM addon_source ORDER BY id ASC")
    fun observeAll(): Flow<List<AddonSourceEntity>>

    @Query("SELECT * FROM addon_source WHERE enabled = 1 ORDER BY id ASC")
    suspend fun enabled(): List<AddonSourceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(source: AddonSourceEntity): Long

    @Delete
    suspend fun delete(source: AddonSourceEntity)

    @Query("SELECT * FROM addon_source WHERE manifestUrl = :url LIMIT 1")
    suspend fun byUrl(url: String): AddonSourceEntity?

    @Query("SELECT * FROM addon_source WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): AddonSourceEntity?
}

class AddonSourceManager(
    private val dao: AddonSourceDao,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
) {
    val sources: Flow<List<AddonSourceEntity>> = dao.observeAll()

    /** Busca e valida o manifest de verdade antes de adicionar — nunca aceita cegamente. */
    suspend fun add(manifestUrl: String): Result<AddonSourceEntity> = withContext(Dispatchers.IO) {
        val normalized = Stremio.manifestUrl(manifestUrl)
        try {
            dao.byUrl(normalized)?.let { return@withContext Result.success(it) }
            val req = Request.Builder().url(normalized).build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException(
                        if (resp.code == 404) "não existe addon em $normalized. Confira o link."
                        else "o site do addon respondeu com erro ${resp.code}. Tente mais tarde."))
                }
                val body = resp.body?.string().orEmpty()
                val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrElse {
                    return@withContext Result.failure(IllegalStateException("esse link abre um site, não um addon."))
                }
                val manifest = Stremio.parseManifest(root).getOrElse {
                    return@withContext Result.failure(it)
                }
                val entity = AddonSourceEntity(
                    manifestUrl = normalized, manifestJson = body, name = manifest.name,
                    updatedAt = System.currentTimeMillis()
                )
                val id = dao.upsert(entity)
                Result.success(entity.copy(id = id))
            }
        } catch (e: Exception) {
            Result.failure(if (e is java.net.UnknownHostException) IllegalStateException("não achei o site ${e.message?.substringAfter('"')?.substringBefore('"')}. Confira o link e a internet.") else e)
        }
    }

    suspend fun remove(source: AddonSourceEntity) = dao.delete(source)

    suspend fun setEnabled(source: AddonSourceEntity, enabled: Boolean) {
        dao.upsert(source.copy(enabled = enabled))
    }

    private fun manifestOf(entity: AddonSourceEntity): Stremio.Manifest? =
        try {
            Json.parseToJsonElement(entity.manifestJson).jsonObject
                .let { Stremio.parseManifest(it).getOrNull() }
        } catch (e: Exception) { null }

    /** Catálogos navegáveis (sem campo extra obrigatório) de todas as fontes habilitadas. */
    suspend fun browsableCatalogs(type: String = ""): List<Pair<AddonSourceEntity, Stremio.CatalogDecl>> =
        withContext(Dispatchers.IO) {
            dao.enabled().flatMap { source ->
                val manifest = manifestOf(source) ?: return@flatMap emptyList()
                manifest.catalogs
                    .filter { !it.requiresExtra() && (type.isBlank() || it.type == type) }
                    .map { source to it }
            }
        }

    suspend fun fetchCatalog(
        source: AddonSourceEntity, catalog: Stremio.CatalogDecl
    ): Result<List<Stremio.MetaPreview>> = withContext(Dispatchers.IO) {
        try {
            val base = Stremio.baseFromManifestUrl(source.manifestUrl)
            val url = base + Stremio.resourcePath("catalog", catalog.type, catalog.id)
            val req = Request.Builder().url(url).build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                val body = resp.body?.string().orEmpty()
                Stremio.parseCatalog(Json.parseToJsonElement(body).jsonObject)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Busca o meta completo por sourceId salvo (ex.: vindo de CatalogRow/navegação
     * direta do catálogo). Se sourceId <= 0 (ex.: vindo de um item de
     * Favoritos/Continuar assistindo salvo no Room, que não guarda de qual
     * addon o item veio), tenta cada fonte habilitada até uma responder —
     * evita precisar migrar o schema do LibraryItem só para isso.
     */
    suspend fun fetchMetaById(sourceId: Long, type: String, id: String): Result<Stremio.MetaDetail> {
        if (sourceId > 0) {
            val source = dao.byId(sourceId)
            if (source != null) {
                val r = fetchMeta(source, type, id)
                if (r.isSuccess) return r
            }
        }
        return fetchMetaAnySource(type, id)
    }

    private suspend fun fetchMetaAnySource(type: String, id: String): Result<Stremio.MetaDetail> =
        withContext(Dispatchers.IO) {
            for (source in dao.enabled()) {
                val manifest = manifestOf(source) ?: continue
                if (!manifest.supports("meta", type, id)) continue
                val r = fetchMeta(source, type, id)
                if (r.isSuccess) return@withContext r
            }
            Result.failure(IllegalStateException("Nenhuma fonte habilitada respondeu para este item"))
        }

    suspend fun fetchMeta(
        source: AddonSourceEntity, type: String, id: String
    ): Result<Stremio.MetaDetail> = withContext(Dispatchers.IO) {
        try {
            val base = Stremio.baseFromManifestUrl(source.manifestUrl)
            val url = base + Stremio.resourcePath("meta", type, id)
            val req = Request.Builder().url(url).build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                val body = resp.body?.string().orEmpty()
                Stremio.parseMeta(Json.parseToJsonElement(body).jsonObject)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Agrega streams reproduzíveis (kind=URL) de todas as fontes habilitadas que suportam o id. */
    suspend fun fetchPlayableStreams(type: String, id: String): List<Stremio.Stream> =
        withContext(Dispatchers.IO) {
            dao.enabled().flatMap { source ->
                val manifest = manifestOf(source) ?: return@flatMap emptyList()
                if (!manifest.supports("stream", type, id)) return@flatMap emptyList()
                try {
                    val base = Stremio.baseFromManifestUrl(source.manifestUrl)
                    val url = base + Stremio.resourcePath("stream", type, id)
                    val req = Request.Builder().url(url).build()
                    http.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@flatMap emptyList()
                        val body = resp.body?.string().orEmpty()
                        Stremio.parseStreams(Json.parseToJsonElement(body).jsonObject)
                            .getOrNull()?.filter { it.playableHere } ?: emptyList()
                    }
                } catch (e: Exception) {
                    emptyList()
                }
            }
        }

    companion object {
        fun get(context: Context): AddonSourceManager =
            AddonSourceManager(MoonlightDatabase.get(context).addonSourceDao())
    }
}
