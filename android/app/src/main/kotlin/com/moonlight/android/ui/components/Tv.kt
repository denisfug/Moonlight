package com.moonlight.android.ui.components

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import com.moonlight.android.data.addon.Stremio
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Usa o receptor padrão do Google: não precisa de app próprio na TV. */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions =
        CastOptions.Builder().setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID).build()
    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

private val castSelector by lazy {
    MediaRouteSelector.Builder()
        .addControlCategory(CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)).build()
}

/** A TV baixa o vídeo sozinha, então precisa saber o tipo. O servidor diz; se não disser, vale o fim do link. */
fun videoMime(s: Stremio.Stream): String {
    val told = runCatching {
        OkHttpClient.Builder().callTimeout(6, TimeUnit.SECONDS).build()
            .newCall(Request.Builder().url(s.url).header("Range", "bytes=0-1").build()).execute().use { it.header("Content-Type") }
    }.getOrNull()?.substringBefore(';')?.trim()?.lowercase()
    if (told != null && (told.startsWith("video/") || "mpegurl" in told || "dash" in told)) return told
    val path = s.url.substringBefore('?').lowercase()
    return when {
        path.endsWith(".m3u8") -> "application/x-mpegurl"
        path.endsWith(".mpd") -> "application/dash+xml"
        path.endsWith(".mkv") || s.filename.lowercase().endsWith(".mkv") -> "video/x-matroska"
        path.endsWith(".webm") -> "video/webm"
        else -> "video/mp4"
    }
}

/** Lista as TVs da rede. O Android procura enquanto a folha está aberta. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvSheet(castReady: Boolean, blocked: String?, casting: Boolean, onStop: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val router = remember { MediaRouter.getInstance(context.applicationContext) }
    var tvs by remember { mutableStateOf(emptyList<MediaRouter.RouteInfo>()) }
    DisposableEffect(router) {
        fun refresh() { tvs = router.routes.filter { !it.isDefault && it.isEnabled && it.matchesSelector(castSelector) }.distinctBy { it.id } }
        val cb = object : MediaRouter.Callback() {
            override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
            override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
            override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        }
        router.addCallback(castSelector, cb, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        refresh()
        onDispose { router.removeCallback(cb) }
    }
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 36.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Ver na TV", style = MaterialTheme.typography.titleLarge)
            if (casting) RetroButton("Voltar para o celular", { onStop(); onClose() })
            else if (blocked != null) Text(blocked, style = MaterialTheme.typography.bodyMedium)
            else {
                tvs.forEach { tv ->
                    ListItem(
                        headlineContent = { Text(tv.name) }, supportingContent = { Text(tv.description ?: "Chromecast") },
                        leadingContent = { Icon(Icons.Filled.Tv, null) }, modifier = Modifier.clickable { tv.select(); onClose() }
                    )
                }
                if (tvs.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    if (castReady) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp); Spacer(Modifier.width(12.dp)) }
                    Text(if (castReady) "Procurando Chromecast e Google TV no seu Wi-Fi..." else "Este celular não tem o serviço de transmissão do Google.", style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (!casting) {
                HorizontalDivider()
                Text("Sua TV não apareceu? Espelhe a tela: funciona com Samsung, LG e outras.", style = MaterialTheme.typography.bodyMedium)
                RetroButton("Espelhar a tela", {
                    runCatching { context.startActivity(Intent(Settings.ACTION_CAST_SETTINGS)) }
                    onClose()
                }, icon = Icons.Filled.ScreenShare)
            }
        }
    }
}
