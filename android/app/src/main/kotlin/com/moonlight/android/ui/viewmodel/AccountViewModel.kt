package com.moonlight.android.ui.viewmodel

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.moonlight.android.data.AccountRepository
import com.moonlight.android.data.GoogleAuth
import com.moonlight.android.data.MoonlightAccountEntity
import com.moonlight.android.data.YouTubePlaylist
import com.moonlight.android.data.YouTubePlaylistsApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed class GoogleLinkState {
    object Disconnected : GoogleLinkState()
    object Connecting : GoogleLinkState()
    data class Connected(val email: String) : GoogleLinkState()
    data class Error(val message: String) : GoogleLinkState()
}

class AccountViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = AccountRepository.get(application)
    private val app get() = getApplication<Application>()

    val account: StateFlow<MoonlightAccountEntity?> = repo.account
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _linkState = MutableStateFlow<GoogleLinkState>(GoogleLinkState.Disconnected)
    val linkState: StateFlow<GoogleLinkState> = _linkState

    private val _playlists = MutableStateFlow<List<YouTubePlaylist>>(emptyList())
    val playlists: StateFlow<List<YouTubePlaylist>> = _playlists

    init {
        viewModelScope.launch {
            repo.ensureInitialized()
            // Reflete o estado REAL da sessão Google do sistema, não um valor fixo.
            GoogleAuth.lastSignedInAccount(app)?.let { acc ->
                if (acc.email != null) _linkState.value = GoogleLinkState.Connected(acc.email!!)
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
                _linkState.value = GoogleLinkState.Error("Falha no login Google (código ${e.statusCode})")
            }
        }
    }

    private suspend fun loadPlaylists(account: com.google.android.gms.auth.api.signin.GoogleSignInAccount) {
        val tokenResult = GoogleAuth.fetchAccessToken(app, account)
        tokenResult.onSuccess { token ->
            YouTubePlaylistsApi(token).myPlaylists().onSuccess { list ->
                _playlists.value = list
            }
        }
    }

    fun disconnectGoogle() {
        viewModelScope.launch {
            GoogleAuth.revokeAccess(app)
            GoogleAuth.signOut(app)
            repo.unlinkGoogle()
            _linkState.value = GoogleLinkState.Disconnected
            _playlists.value = emptyList()
        }
    }

    fun setDisplayName(name: String) {
        viewModelScope.launch { repo.setDisplayName(name) }
    }
}
