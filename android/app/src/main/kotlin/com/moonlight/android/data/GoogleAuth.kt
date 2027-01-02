package com.moonlight.android.data

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "Conectar com Google" — OAuth 2.0 oficial via Google Sign-In.
 *
 * Escopo solicitado: https://www.googleapis.com/auth/youtube.readonly
 * (somente leitura). O de escrita (.../auth/youtube) só é pedido se a pessoa
 * ligar "Mudar também no YouTube".
 *
 * Isto é LOGIN + LEITURA DE METADADOS, diferente de reprodução de
 * conteúdo do YouTube (que este projeto não implementa) e diferente de
 * acesso à biblioteca do YouTube Music (API privada, não usada aqui).
 *
 * PRÉ-REQUISITO (o usuário precisa fazer uma vez, fora deste código):
 *   1. console.cloud.google.com → criar projeto (ou usar existente).
 *   2. Ativar "YouTube Data API v3".
 *   3. Credentials → Create OAuth Client ID → tipo "Android".
 *      - Package name: com.moonlight.android (ou com.moonlight.android.debug p/ build debug)
 *      - SHA-1: o do keystore de assinatura usado para gerar o APK/AAB.
 *   4. Não é necessário colar nenhum client ID no código — o Google Sign-In
 *      no Android identifica o app pelo (package name + SHA-1) registrados
 *      no passo 3, não por um client ID embutido.
 *
 * Sem esse cadastro no Google Cloud Console, o botão "Conectar com Google"
 * mostra a tela de login normalmente, mas a concessão do escopo YouTube
 * falha com erro de autorização — isso é esperado até o cadastro ser feito.
 */
object GoogleAuth {
    private const val SCOPE_YOUTUBE_READONLY = "https://www.googleapis.com/auth/youtube.readonly"

    private const val SCOPE_YOUTUBE_WRITE = "https://www.googleapis.com/auth/youtube"

    /** Login pedindo também permissão para mudar as playlists. */
    fun writeIntent(context: Context): Intent = GoogleSignIn.getClient(context, GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
        .requestEmail().requestScopes(Scope(SCOPE_YOUTUBE_READONLY), Scope(SCOPE_YOUTUBE_WRITE)).build()).signInIntent

    fun mayWrite(context: Context): Boolean = lastSignedInAccount(context)?.let { GoogleSignIn.hasPermissions(it, Scope(SCOPE_YOUTUBE_WRITE)) } == true

    /** Permissão dada e chave ligada. */
    fun writes(context: Context): Boolean = context.getSharedPreferences("youtube", 0).getBoolean("escrever", false) && mayWrite(context)
    fun setWrites(context: Context, on: Boolean) { context.getSharedPreferences("youtube", 0).edit().putBoolean("escrever", on).apply() }

    suspend fun writeToken(context: Context): String = withContext(Dispatchers.IO) { GoogleAuthUtil.getToken(context, lastSignedInAccount(context)?.account ?: error("sem conta"), "oauth2:$SCOPE_YOUTUBE_WRITE") }
    suspend fun forget(context: Context, token: String) = withContext(Dispatchers.IO) { runCatching { GoogleAuthUtil.clearToken(context, token) }; Unit }

    fun client(context: Context): GoogleSignInClient {
        val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(SCOPE_YOUTUBE_READONLY))
            .build()
        return GoogleSignIn.getClient(context, options)
    }

    fun signInIntent(context: Context): Intent = client(context).signInIntent

    fun lastSignedInAccount(context: Context): GoogleSignInAccount? =
        GoogleSignIn.getLastSignedInAccount(context)

    fun hasYouTubeScope(account: GoogleSignInAccount): Boolean =
        GoogleSignIn.hasPermissions(account, Scope(SCOPE_YOUTUBE_READONLY))

    suspend fun signOut(context: Context) = withContext(Dispatchers.IO) {
        try {
            com.google.android.gms.tasks.Tasks.await(client(context).signOut())
        } catch (_: Exception) { /* já deslogado */ }
    }

    suspend fun revokeAccess(context: Context) = withContext(Dispatchers.IO) {
        try {
            com.google.android.gms.tasks.Tasks.await(client(context).revokeAccess())
        } catch (_: Exception) { /* já revogado */ }
    }

    /**
     * Obtém um access token OAuth2 real para o escopo youtube.readonly,
     * usável como "Authorization: Bearer <token>" nas chamadas oficiais
     * playlists.list / playlistItems.list da YouTube Data API v3.
     * Deve ser chamado fora da thread principal.
     */
    suspend fun fetchAccessToken(context: Context, account: GoogleSignInAccount): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val email = account.account ?: return@withContext Result.failure(
                    IllegalStateException("Conta Google sem identificador de sistema")
                )
                val scope = "oauth2:$SCOPE_YOUTUBE_READONLY"
                val token = GoogleAuthUtil.getToken(context, email, scope)
                Result.success(token)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
}
