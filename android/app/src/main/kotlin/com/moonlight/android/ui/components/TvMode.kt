package com.moonlight.android.ui.components

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.ripple.LocalRippleTheme
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material.ripple.RippleTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.OnColor
import com.moonlight.android.ui.theme.Yellow
import com.moonlight.android.ui.viewmodel.PlaybackState
import kotlinx.coroutines.delay

/** App aberto numa televisão, com controle remoto em vez de toque. */
val LocalTv = staticCompositionLocalOf { false }

fun Context.isTv(): Boolean =
    (getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        packageManager.hasSystemFeature("android.software.leanback")

/** O que está escolhido pelo controle precisa aparecer do sofá: os botões comuns ganham um brilho forte. */
private object TvRipple : RippleTheme {
    @Composable override fun defaultColor() = Yellow
    @Composable override fun rippleAlpha() = RippleAlpha(draggedAlpha = 0.3f, focusedAlpha = 0.55f, hoveredAlpha = 0.2f, pressedAlpha = 0.7f)
}

@Composable
fun TvMode(content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalTv provides true, LocalRippleTheme provides TvRipple, LocalDensity provides Density(d.density * 1.1f, d.fontScale), content = content)
}

/** Segurar o OK do controle, ou a tecla de menu, faz o mesmo que segurar o dedo. */
fun Modifier.tvHold(onHold: () -> Unit): Modifier = composed {
    var held by remember { mutableStateOf(false) }
    onPreviewKeyEvent { e ->
        val n = e.nativeKeyEvent
        val ok = n.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || n.keyCode == android.view.KeyEvent.KEYCODE_ENTER
        // O soltar da vez anterior pode ter ido para o menu que abriu: cada aperto começa do zero.
        if (ok && n.action == android.view.KeyEvent.ACTION_DOWN && n.repeatCount == 0) held = false
        when {
            n.keyCode == android.view.KeyEvent.KEYCODE_MENU && n.action == android.view.KeyEvent.ACTION_UP -> { onHold(); true }
            ok && n.action == android.view.KeyEvent.ACTION_DOWN && n.repeatCount > 0 -> { if (!held && n.isLongPress) { held = true; onHold() }; true }
            ok && n.action == android.view.KeyEvent.ACTION_UP && held -> { held = false; true }
            else -> false
        }
    }
}

/** Num campo de texto, cima e baixo saem dele em vez de ficarem presos no cursor. */
fun Modifier.tvField(): Modifier = composed {
    if (!LocalTv.current) return@composed this
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    onPreviewKeyEvent { e ->
        val n = e.nativeKeyEvent
        val to = when (n.keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_UP -> androidx.compose.ui.focus.FocusDirection.Up
            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> androidx.compose.ui.focus.FocusDirection.Down
            else -> return@onPreviewKeyEvent false
        }
        if (n.action == android.view.KeyEvent.ACTION_DOWN) focus.moveFocus(to)
        true
    }
}

private class Stop(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val route: String)
private val stops = listOf(
    Stop("Música", Icons.Filled.MusicNote, "music"), Stop("Buscar", Icons.Filled.Search, "search"),
    Stop("Playlists", Icons.Filled.QueueMusic, "playlists"), Stop("Filmes", Icons.Filled.Movie, "movies"),
    Stop("Séries", Icons.Filled.Tv, "series"), Stop("TV ao vivo", Icons.Filled.LiveTv, "tv"), Stop("Conta", Icons.Filled.Person, "account"),
    Stop("Celular", Icons.Filled.PhoneAndroid, "connect")
)
val tvTabs = stops.map { it.route }.toSet()

/** Menu na lateral, com o que está tocando embaixo. */
@Composable
fun TvRail(route: String?, state: PlaybackState, onTab: (String) -> Unit, onOpenPlayer: () -> Unit) {
    val r = LocalRetro.current
    Column(Modifier.width(176.dp).fillMaxHeight().background(r.card).focusGroup().padding(start = 18.dp, end = 12.dp, top = 22.dp, bottom = 20.dp)) {
        Text("Moonlight", Modifier.padding(start = 6.dp, bottom = 10.dp), style = MaterialTheme.typography.titleLarge)
        stops.forEach { s ->
            val on = s.route == route
            RetroCard(Modifier.fillMaxWidth().padding(vertical = 2.dp), RoundedCornerShape(50), if (on) Yellow else r.card, lift = 0.dp, line = on, onClick = { onTab(s.route) }) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(s.icon, null, Modifier.size(20.dp), tint = if (on) OnColor else r.ink)
                    Text(s.label, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleSmall, color = if (on) OnColor else r.ink, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        if (state.hasTrack) RetroCard(Modifier.fillMaxWidth(), lift = 3.dp, onClick = onOpenPlayer) {
            Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(state.albumArtUri, state.title, Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)))
                Column(Modifier.padding(start = 8.dp)) {
                    Text(state.title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (state.isPlaying) "Tocando" else "Pausada", style = MaterialTheme.typography.labelSmall, color = r.inkSoft, maxLines = 1)
                }
            }
        }
    }
}

/**
 * Sempre há algo escolhido: sem isso o controle parece morto. Vale ao abrir uma tela,
 * quando o conteúdo chega da internet e quando o que estava escolhido some.
 * Trocou de tela ([screen]), a escolha vai para dentro dela. [watch] falso = outra coisa cuida das teclas (abertura, vídeo).
 */
@Composable
fun TvFocus(screen: Any?, watch: Boolean, modifier: Modifier, rail: @Composable RowScope.() -> Unit, content: @Composable () -> Unit) {
    val here = remember { FocusRequester() }
    var any by remember { mutableStateOf(false) }
    var inside by remember { mutableStateOf(false) }
    Row(modifier.onFocusChanged { any = it.hasFocus }) {
        rail()
        Box(Modifier.weight(1f).fillMaxHeight().onFocusChanged { inside = it.hasFocus }.focusRequester(here).focusGroup()) { content() }
    }
    LaunchedEffect(screen, watch) { if (watch) { delay(200); repeat(40) { if (inside) return@LaunchedEffect; runCatching { here.requestFocus() }; delay(200) } } }
    LaunchedEffect(watch) { while (watch) { delay(220); if (!any) runCatching { here.requestFocus() } } }
}
