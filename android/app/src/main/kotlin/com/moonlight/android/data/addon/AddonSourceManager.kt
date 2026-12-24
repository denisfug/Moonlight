package com.moonlight.android.data.addon

import android.content.Context
import androidx.room.*
import com.moonlight.android.data.MoonlightDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

/** Resultado de um link: adicionado ([name]) ou o motivo de não ter dado ([error]). */
data class AddResult(val link: String, val name: String = "", val error: String = "", val setupUrl: String? = null) {
    val ok get() = error.isBlank()
}

/** [torrents]: opções que existem mas o Moonlight não toca. [asked]: quantas fontes foram consultadas. */
data class StreamResult(val streams: List<Stremio.Stream>, val torrents: Int, val asked: Int, val done: Boolean)

class AddonSourceManager(
    private val dao: AddonSourceDao,
    private val http: OkHttpClient = HTTP
) {
    val sources: Flow<List<AddonSourceEntity>> = dao.observeAll()

    /**
     * Busca e valida o manifest antes de adicionar. Se o link for a página do
     * addon em um site, procura o manifest dentro dela.
     */
    suspend fun add(link: String): AddResult = withContext(Dispatchers.IO) {
        val url = Stremio.manifestUrl(link)
        val direct = addManifest(link, url)
        if (direct.ok || direct.setupUrl != null || link.contains("manifest.json", true)) return@withContext direct
        val page = runCatching { get(if (link.contains("://")) link.replaceFirst("stremio://", "https://") else "https://$link") }.getOrNull()
        val found = page?.let { Stremio.linksInPage(it) }.orEmpty()
        when {
            found.size in 1..5 -> addManifest(link, found.first())
            found.isNotEmpty() -> AddResult(link, error = "essa página lista ${found.size} addons. Abra o que você quer e copie o link dele.")
            page != null -> AddResult(link, error = "essa página não mostra o link do addon. No site, toque em Install e escolha o Moonlight.")
            else -> direct
        }
    }

    private suspend fun addManifest(link: String, url: String): AddResult {
        dao.byUrl(url)?.let { return AddResult(link, name = it.name) }
        return try {
            val body = get(url)
            val root = runCatching { Json.parseToJsonElement(body.trim().removePrefix("\uFEFF")).jsonObject }.getOrNull()
                ?: return AddResult(link, error = "esse link abre um site, não um addon.")
            val m = Stremio.parseManifest(root).getOrElse { return AddResult(link, error = it.message.orEmpty()) }
            if (m.needsSetup) return AddResult(link, error = "${m.name} precisa ser configurado no site dele. No fim, toque em Install e escolha o Moonlight.",
                setupUrl = Stremio.baseFromManifestUrl(url) + "/configure")
            dao.upsert(AddonSourceEntity(manifestUrl = url, manifestJson = body, name = m.name, updatedAt = System.currentTimeMillis()))
            AddResult(link, name = m.name)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: HttpError) {
            AddResult(link, error = when (e.code) {
                404 -> "não existe addon nesse endereço."
                401, 403 -> "o site recusou o acesso (${e.code})."
                else -> "o site do addon está com problema (${e.code})."
            })
        } catch (e: java.net.UnknownHostException) {
            AddResult(link, error = "esse site não existe ou você está sem internet.")
        } catch (e: java.net.SocketTimeoutException) {
            AddResult(link, error = "o addon demorou demais para responder. Tente de novo.")
        } catch (e: java.net.UnknownServiceException) {
            AddResult(link, error = "o endereço usa http, sem proteção, e o app só aceita https.")
        } catch (e: Exception) {
            AddResult(link, error = "não consegui abrir: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private class HttpError(val code: Int) : java.io.IOException("HTTP $code")

    private fun get(url: String): String = http.newCall(Request.Builder().url(url).build()).execute().use {
        if (!it.isSuccessful) throw HttpError(it.code)
        it.body?.string().orEmpty()
    }

    suspend fun remove(source: AddonSourceEntity) = dao.delete(source)

    suspend fun setEnabled(source: AddonSourceEntity, enabled: Boolean) {
        dao.upsert(source.copy(enabled = enabled))
    }

    fun manifestOf(entity: AddonSourceEntity): Stremio.Manifest? =
        try {
            Json.parseToJsonElement(entity.manifestJson).jsonObject
                .let { Stremio.parseManifest(it).getOrNull() }
        } catch (e: Exception) { null }

    /** Catálogos que aceitam busca por texto e não exigem mais nada. */
    suspend fun searchableCatalogs(type: String): List<Pair<AddonSourceEntity, Stremio.CatalogDecl>> = withContext(Dispatchers.IO) {
        dao.enabled().flatMap { source ->
            manifestOf(source)?.catalogs.orEmpty()
                .filter { c -> c.type == type && c.extra.any { it.name == "search" } && c.extra.none { it.isRequired && it.name != "search" } }
                .map { source to it }
        }
    }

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

    /** Guarda a resposta no aparelho por 6 h: a aba abre com os pôsteres na hora. [fresh] busca de novo. */
    suspend fun fetchCatalog(
        source: AddonSourceEntity, catalog: Stremio.CatalogDecl, fresh: Boolean = false,
        extra: List<Pair<String, String>> = emptyList()
    ): Result<List<Stremio.MetaPreview>> = withContext(Dispatchers.IO) {
        try {
            val base = Stremio.baseFromManifestUrl(source.manifestUrl)
            val url = base + Stremio.resourcePath("catalog", catalog.type, catalog.id, extra)
            val req = Request.Builder().url(url).header(KEEP, "1").apply { if (fresh) cacheControl(okhttp3.CacheControl.FORCE_NETWORK) }.build()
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

    /** Opções de vídeo de todas as fontes ligadas, consultadas ao mesmo tempo e entregues conforme respondem. */
    fun streams(type: String, id: String): Flow<StreamResult> = channelFlow {
        val asked = dao.enabled().filter { manifestOf(it)?.supports("stream", type, id) == true }
        val got = arrayOfNulls<List<Stremio.Stream>>(asked.size)
        val lock = Mutex()
        fun now(done: Boolean): StreamResult {
            val all = got.filterNotNull().flatten()
            return StreamResult(all.filter { it.playableHere } + all.filter { it.opensOutside },
                all.count { it.kind == Stremio.StreamKind.TORRENT }, asked.size, done)
        }
        send(now(asked.isEmpty()))
        asked.mapIndexed { i, s ->
            launch(Dispatchers.IO) {
                val list = runCatching {
                    val url = Stremio.baseFromManifestUrl(s.manifestUrl) + Stremio.resourcePath("stream", type, id)
                    Stremio.parseStreams(Json.parseToJsonElement(get(url)).jsonObject).getOrThrow()
                        .map { if (it.name.isBlank()) it.copy(name = s.name) else it }
                }.getOrDefault(emptyList())
                lock.withLock { got[i] = list; send(now(got.all { it != null })) }
            }
        }
    }

    companion object {
        // Um cliente só. Alguns sites barram quem não se identifica como navegador; servidor grátis demora a acordar.
        private const val KEEP = "X-Moonlight-Keep"
        private var HTTP = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(35, TimeUnit.SECONDS)
            .addInterceptor { c ->
                c.proceed(c.request().newBuilder().header("Accept", "application/json, text/html;q=0.9, */*;q=0.8")
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36 Moonlight").build())
            }
            .addNetworkInterceptor { c ->
                val keep = c.request().header(KEEP) != null
                val resp = c.proceed(c.request().newBuilder().removeHeader(KEEP).build())
                if (keep && resp.isSuccessful) resp.newBuilder().removeHeader("Pragma").removeHeader("Vary").header("Cache-Control", "public, max-age=21600").build()
                else resp
            }.build()

        @Synchronized
        fun get(context: Context): AddonSourceManager {
            if (HTTP.cache == null) HTTP = HTTP.newBuilder()
                .cache(okhttp3.Cache(context.cacheDir.resolve("catalogs"), 40L * 1024 * 1024)).build()
            return AddonSourceManager(MoonlightDatabase.get(context).addonSourceDao(), HTTP)
        }
    }
}
