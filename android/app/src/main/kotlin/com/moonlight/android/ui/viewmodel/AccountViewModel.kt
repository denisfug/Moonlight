package com.moonlight.android.ui.viewmodel

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.GoogleAuthException
import com.google.android.gms.auth.UserRecoverableAuthException
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.moonlight.android.data.AccountRepository
import com.moonlight.android.data.GoogleAuth
import com.moonlight.android.data.MoonlightAccountEntity
import com.moonlight.android.data.MoonlightDatabase
import com.moonlight.android.data.PlaylistRepository
import com.moonlight.android.data.YouTubePlaylist
import com.moonlight.android.data.YouTubePlaylistsApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Estado da CONTA GOOGLE em si (login) — não implica que as playlists do
 * YouTube estejam acessíveis. Ver [PlaylistsState] para essa parte, que é
 * uma capacidade separada (auditoria YouTube Music, dez/2026): o app já
 * mostrou "Connected" para a conta Google mesmo quando o escopo do YouTube
 * nunca tinha sido concedido ou o token nunca pôde ser trocado.
 */
sealed class GoogleLinkState {
    object Disconnected : GoogleLinkState()
    object Connecting : GoogleLinkState()
    data class Connected(val email: String) : GoogleLinkState()
    data class Error(val message: String) : GoogleLinkState()
}

/**
 * Estado específico do acesso às PLAYLISTS do YouTube (YouTube Data API v3,
 * `playlists.list?mine=true`) — nunca a biblioteca do YouTube Music em si,
 * que não tem API pública. Mantido separado de [GoogleLinkState] para que a
 * UI nunca diga "conectado" quando só o login Google funcionou.
 */
sealed class PlaylistsState {
    object Idle : PlaylistsState()
    object Loading : PlaylistsState()
    data class Loaded(val playlists: List<YouTubePlaylist>, val lastSyncAtMillis: Long) : PlaylistsState()
    /** Veio um UserRecoverableAuthException: falta o usuário aprovar a tela de consentimento do escopo. */
    data class NeedsConsent(val intent: Intent) : PlaylistsState()
    data class Error(val message: String) : PlaylistsState()
}

class AccountViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = AccountRepository.get(application)
    private val app get() = getApplication<Application>()

    val account: StateFlow<MoonlightAccountEntity?> = repo.account
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _linkState = MutableStateFlow<GoogleLinkState>(GoogleLinkState.Disconnected)
    val linkState: StateFlow<GoogleLinkState> = _linkState

    private val _playlistsState = MutableStateFlow<PlaylistsState>(PlaylistsState.Idle)
    val playlistsState: StateFlow<PlaylistsState> = _playlistsState

    init {
        viewModelScope.launch {
            repo.ensureInitialized()
            // Reflete o estado REAL da sessão Google do sistema, não um valor fixo.
            // Auditoria (achado real): antes, isto só atualizava _linkState e NUNCA
            // chamava loadPlaylists() de novo — depois de reiniciar o app, a conta
            // aparecia "Connected" mas a seção de playlists ficava vazia para sempre,
            // sem nenhuma indicação do motivo. Agora a sessão restaurada também
            // dispara a releitura das playlists, igual a um login novo.
            GoogleAuth.lastSignedInAccount(app)?.let { acc ->
                if (acc.email != null) {
                    _linkState.value = GoogleLinkState.Connected(acc.email!!)
                    loadPlaylists(acc)
                }
            }
        }
    }

    fun signInIntent(): Intent = GoogleAuth.signInIntent(app)

    /** Chamar a partir de onActivityResult/ActivityResultLauncher com o Intent de resultado. */
    fun handleSignInResult(data: Intent?) {
        viewModelScope.launch {
            _linkState.value = GoogleLinkState.Connecting
            try {
                val task = GoogleSignIn.getSignedInAccountFromIntent(data)
                val account = task.getResult(com.google.android.gms.common.api.ApiException::class.java)
                val email = account.email
                if (email == null) {
                    _linkState.value = GoogleLinkState.Error("Login não retornou e-mail")
                    return@launch
                }
                repo.linkGoogle(email)
                _linkState.value = GoogleLinkState.Connected(email)
                loadPlaylists(account)
            } catch (e: com.google.android.gms.common.api.ApiException) {
                _linkState.value = GoogleLinkState.Error(
                    when (e.statusCode) {
                        10 -> "O Google ainda não conhece este app. Falta cadastrar no Google Cloud (passo a passo abaixo)."
                        7 -> "Sem internet."
                        12501 -> "Login cancelado."
                        else -> "Falha no login Google (código ${e.statusCode})"
                    }
                )
            }
        }
    }

    /**
     * Chamar a partir do segundo ActivityResultLauncher (tela de consentimento do
     * escopo YouTube, aberta a partir de [PlaylistsState.NeedsConsent].intent) depois
     * que o usuário aprova ou recusa. O resultado em si não importa — só tentamos de
     * novo buscar o token; se o usuário recusou, cairemos em NeedsConsent de novo.
     */
    fun retryAfterConsent() {
        val acc = GoogleAuth.lastSignedInAccount(app) ?: return
        viewModelScope.launch { loadPlaylists(acc) }
    }

    private suspend fun loadPlaylists(account: GoogleSignInAccount) {
        // Auditoria (achado real): hasYouTubeScope() existia mas nunca era chamado —
        // nada no app distinguia "conta Google logada" de "escopo YouTube concedido".
        if (!GoogleAuth.hasYouTubeScope(account)) {
            // Ainda não autorizado (ou revogado externamente) — não tenta a API,
            // já que ela falharia; a UI deve oferecer "conceder acesso" explicitamente.
            val consentIntent = GoogleAuth.signInIntent(app)
            _playlistsState.value = PlaylistsState.NeedsConsent(consentIntent)
            return
        }

        _playlistsState.value = PlaylistsState.Loading
        val tokenResult = GoogleAuth.fetchAccessToken(app, account)
        tokenResult.onFailure { e ->
            // Auditoria (achado real, bug principal): antes, uma falha aqui não
            // fazia NADA — _playlistsState (antes _playlists) ficava parado vazio
            // para sempre, sem erro visível. UserRecoverableAuthException em
            // especial era descartado como uma falha genérica, embora seja
            // exatamente o sinal de "mostre a tela de consentimento" — nunca
            // tratado em lugar nenhum do app.
            if (e is UserRecoverableAuthException) {
                // e.intent é Intent? nesta versão do Play Services — nulo seria raro
                // (o próprio Android não conseguiu montar a tela de consentimento),
                // mas precisa de um fallback para não quebrar o build nem crashar.
                _playlistsState.value = e.intent?.let { PlaylistsState.NeedsConsent(it) }
                    ?: PlaylistsState.Error("É necessário autorizar o acesso, mas o Android não forneceu a tela de consentimento.")
            } else {
                val msg = if (e is GoogleAuthException) "Falha de autorização Google: ${e.message}"
                           else "Não foi possível obter token de acesso: ${e.message ?: e.javaClass.simpleName}"
                _playlistsState.value = PlaylistsState.Error(msg)
            }
        }
        tokenResult.onSuccess { token ->
            YouTubePlaylistsApi(token).myPlaylists()
                .onSuccess { list ->
                    _playlistsState.value = PlaylistsState.Loaded(list, System.currentTimeMillis())
                }
                .onFailure { e ->
                    _playlistsState.value = PlaylistsState.Error(
                        e.message ?: "Falha ao carregar playlists do YouTube"
                    )
                }
        }
    }

    private val _importMessage = MutableStateFlow<String?>(null)
    val importMessage: StateFlow<String?> = _importMessage

    /** Copia uma playlist da conta (inclusive privada) para as playlists do app. */
    fun importPlaylist(pl: YouTubePlaylist) {
        val acc = GoogleAuth.lastSignedInAccount(app) ?: return
        viewModelScope.launch {
            _importMessage.value = "Importando \"${pl.title}\"..."
            val result = GoogleAuth.fetchAccessToken(app, acc).mapCatching { YouTubePlaylistsApi(it).items(pl.id).getOrThrow() }
            result.onSuccess { list ->
                val repo = PlaylistRepository(MoonlightDatabase.get(app).playlistDao())
                val id = repo.findOrCreate(pl.title)
                val added = list.count { repo.addTrack(id, it.title, it.artist, it.metadataRef, it.thumbnailUrl) }
                com.moonlight.android.data.PlaylistSync.follow(app, id, "ytme:${pl.id}", list.map { it.metadataRef })
                _importMessage.value = "\"${pl.title}\": $added músicas em Playlists. O que mudar no YouTube muda aqui"
            }.onFailure { _importMessage.value = "Não deu para importar: ${it.message}" }
        }
    }

    fun disconnectGoogle() {
        viewModelScope.launch {
            GoogleAuth.revokeAccess(app)
            GoogleAuth.signOut(app)
            repo.unlinkGoogle()
            _linkState.value = GoogleLinkState.Disconnected
            _playlistsState.value = PlaylistsState.Idle
        }
    }

    fun setDisplayName(name: String) {
        viewModelScope.launch { repo.setDisplayName(name) }
    }
}
