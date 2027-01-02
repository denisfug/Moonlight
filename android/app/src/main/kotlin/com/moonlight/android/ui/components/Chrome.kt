package com.moonlight.android.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.OnColor
import com.moonlight.android.ui.theme.Yellow
import com.moonlight.android.ui.viewmodel.PlaybackState
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.hazeChild
import kotlinx.coroutines.flow.StateFlow

private data class Tab(val label: String, val icon: ImageVector, val route: String)

private val tabs = listOf(
    Tab("Música", Icons.Filled.MusicNote, "music"),
    Tab("Buscar", Icons.Filled.Search, "search"),
    Tab("Filmes", Icons.Filled.Movie, "movies"),
    Tab("Séries", Icons.Filled.Tv, "series"),
    Tab("Conta", Icons.Filled.Person, "account"),
)

/** Altura ocupada pela barra (e mini-player): as listas deixam esse espaço no fim. */
val LocalChromeHeight = compositionLocalOf { 0.dp }

@Composable
fun ChromeSpacer(extra: Dp = 0.dp) = Spacer(Modifier.height(LocalChromeHeight.current + extra))

/** Barra e mini-player num painel só. [haze] = desfocado, [liquid] = líquido, nenhum dos dois = liso. */
@Composable
fun BottomChrome(
    haze: HazeState?, liquid: GlassSource?, route: String?, state: PlaybackState, position: StateFlow<Long>, modifier: Modifier = Modifier,
    onTab: (String) -> Unit, onOpenPlayer: () -> Unit, onToggle: () -> Unit, onNext: () -> Unit
) {
    val r = LocalRetro.current
    val corner = if (liquid != null) 32.dp else 26.dp
    val shape = RoundedCornerShape(corner)
    val line = if (liquid != null) Color.White.copy(alpha = if (r.dark) 0.22f else 0.65f) else r.ink
    // O desfoque só se refaz quando algo atrás muda. Com a música pausada e a tela parada ele
    // ficava sem desenhar na abertura: uma mudança mínima no raio pede o desenho de novo.
    var nudge by remember { mutableIntStateOf(0) }
    if (haze != null) LaunchedEffect(state.hasTrack) { for (wait in longArrayOf(300, 700, 1500, 2500)) { kotlinx.coroutines.delay(wait); nudge++ } }
    Column(
        modifier.padding(horizontal = 14.dp).navigationBarsPadding().padding(bottom = 10.dp).fillMaxWidth()
            .clip(shape)
            .then(
                if (liquid != null && android.os.Build.VERSION.SDK_INT >= 33) Modifier.liquidGlass(liquid, corner, r.card.copy(alpha = if (r.dark) 0.46f else 0.54f))
                else if (haze != null) Modifier.hazeChild(haze, shape, HazeStyle(tint = r.glass, blurRadius = if (nudge % 2 == 0) 18.dp else 18.2.dp, noiseFactor = 0f))
                else Modifier.background(r.card)
            )
            .border(if (liquid != null) 1.dp else 2.dp, line, shape)
    ) {
        // Cada parte tem a sua camada: mexer nela não refaz o vidro que está atrás.
        if (state.hasTrack) {
            MiniPlayer(state, position, onOpenPlayer, onToggle, onNext)
            HorizontalDivider(thickness = if (liquid != null) 1.dp else 2.dp, color = if (liquid != null) r.ink.copy(alpha = 0.16f) else r.ink)
        }
        TabRow(route, liquid != null || haze != null, onTab)
    }
}

/** As abas, com uma pílula só, que desliza. Segurando e arrastando, ela acompanha o dedo e abre a aba onde parar. */
@Composable
private fun TabRow(route: String?, glass: Boolean, onTab: (String) -> Unit) {
    val r = LocalRetro.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val here = tabs.indexOfFirst { it.route == route }
    val at = remember { Animatable(here.coerceAtLeast(0).toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    var finger by remember { mutableFloatStateOf(0f) }
    fun spotNow() = if (dragging) finger else at.value
    // A mola passa do ponto (1,03 ou -0,03). No tamanho é o charme; numa cor, o Android recusa e o app fecha.
    val grow by animateFloatAsState(if (dragging) 1f else 0f, spring(0.6f, 500f), label = "pilula")
    val fade by remember { derivedStateOf { grow.coerceIn(0f, 1f) } }
    val open by rememberUpdatedState(onTab)
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(here, dragging) { if (here >= 0 && !dragging) at.animateTo(here.toFloat(), spring(0.72f, 420f)) }
    val near by remember { derivedStateOf { spotNow().roundToInt().coerceIn(tabs.indices) } }
    LaunchedEffect(near) { if (dragging) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }

    BoxWithConstraints(
        Modifier.fillMaxWidth().height(66.dp).graphicsLayer().padding(horizontal = 6.dp).pointerInput(Unit) {
            fun spot(x: Float) = (x / size.width.coerceAtLeast(1) * tabs.size - 0.5f).coerceIn(0f, tabs.size - 1f)
            detectHorizontalDragGestures(
                onDragStart = { p -> finger = spot(p.x); dragging = true; com.moonlight.android.data.Falls.barTouched(context) },
                onDragEnd = { val to = finger.roundToInt().coerceIn(tabs.indices); scope.launch { at.snapTo(finger); dragging = false; open(tabs[to].route) } },
                onDragCancel = { dragging = false }
            ) { c, _ -> c.consume(); finger = spot(c.position.x) }
        }
    ) {
        val cell = maxWidth / tabs.size
        if (here >= 0 || dragging) Box(
            Modifier.offset { with(density) { IntOffset((cell * spotNow() + (cell - 46.dp) / 2).roundToPx(), 9.dp.roundToPx()) } }
                .graphicsLayer { scaleX = 1f + 0.34f * grow; scaleY = 1f + 0.3f * grow }
                .size(46.dp, 28.dp).clip(PillShape)
                .background(Yellow.copy(alpha = if (glass) 1f - 0.35f * fade else 1f)).border(2.dp, OnColor, PillShape)
        )
        Row(Modifier.fillMaxSize()) {
            tabs.forEachIndexed { i, t ->
                val on = (here >= 0 || dragging) && near == i
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).clickable(role = Role.Tab) { onTab(t.route) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                ) {
                    Box(Modifier.size(46.dp, 28.dp), Alignment.Center) { Icon(t.icon, null, Modifier.size(19.dp), tint = if (on) OnColor else r.ink) }
                    Text(t.label, style = MaterialTheme.typography.labelSmall, color = r.ink, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun MiniPlayer(s: PlaybackState, position: StateFlow<Long>, onOpen: () -> Unit, onToggle: () -> Unit, onNext: () -> Unit) {
    val r = LocalRetro.current
    Box(Modifier.fillMaxWidth().height(60.dp).graphicsLayer().clickable(onClick = onOpen)) {
        Row(Modifier.fillMaxSize().padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(s.albumArtUri, s.title, Modifier.size(42.dp).clip(CircleShape).border(2.dp, r.ink, CircleShape))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(s.title, style = MaterialTheme.typography.titleSmall, color = r.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.error ?: s.artist, style = MaterialTheme.typography.bodySmall, color = r.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onToggle) {
                if (s.isLoading) Spinner(Modifier.size(22.dp), strokeWidth = 3.dp, color = r.ink)
                else Icon(if (s.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (s.isPlaying) "Pausar" else "Tocar", tint = r.ink)
            }
            IconButton(onClick = onNext) { Icon(Icons.Filled.SkipNext, "Próxima", tint = r.ink) }
        }
        val now = position.collectAsStateWithLifecycle()
        // Lê a posição só ao desenhar: a barra anda sem refazer a tela.
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).drawBehind {
            if (s.durationMs > 0) drawRect(Yellow, size = Size(size.width * (now.value.toFloat() / s.durationMs).coerceIn(0f, 1f), size.height))
        })
    }
}
