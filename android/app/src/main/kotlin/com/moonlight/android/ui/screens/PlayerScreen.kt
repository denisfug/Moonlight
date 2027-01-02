package com.moonlight.android.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import androidx.navigation.NavController
import com.moonlight.android.data.*
import com.moonlight.android.data.online.CardKind
import com.moonlight.android.data.online.MusicCatalog
import com.moonlight.android.ui.components.*
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.OnColor
import com.moonlight.android.ui.theme.Pink
import com.moonlight.android.ui.theme.Yellow
import com.moonlight.android.ui.viewmodel.LyricsState
import com.moonlight.android.ui.viewmodel.LyricsViewModel
import com.moonlight.android.ui.viewmodel.PlaybackState
import com.moonlight.android.ui.viewmodel.PlaybackViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Player: a primeira tela muda com o estilo; rolando vêm letra, fila e o artista. */
@Composable
fun PlayerScreen(navController: NavController) {
    val vm = playbackViewModel()
    val s by vm.state.collectAsStateWithLifecycle()
    val look by prefsViewModel().look.collectAsStateWithLifecycle()
    val mood = rememberCoverMood(s.albumArtUri, s.title)
    val p = playerPalette(look, mood.color, LocalRetro.current)
    // Relógio e bateria claros sobre player escuro, e o contrário.
    val window = activity().window
    val clipOn by prefsViewModel().clip.collectAsStateWithLifecycle()
    val clip = rememberClip(clipOn && !s.isRadio && look.style != PlayerStyle.LYRICS, s.title, s.artist, vm::ahead)
    // Sobre o clipe, que costuma ser escuro, relógio claro.
    val lightIcons = clip != null || p.ink.luminance() > 0.5f
    val appDark = LocalRetro.current.dark
    DisposableEffect(lightIcons, appDark) {
        val bars = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        bars.isAppearanceLightStatusBars = !lightIcons
        onDispose { bars.isAppearanceLightStatusBars = !appDark }
    }
    val scroll = rememberScrollState()
    val hold = com.moonlight.android.ui.components.LocalHold.current
    var adding by remember { mutableStateOf(false) }
    if (adding) AddToPlaylistSheet(s.title, s.artist, s.uri, s.albumArtUri) { adding = false }

    CompositionLocalProvider(LocalContentColor provides p.ink) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val page = maxHeight
            PlayerBackdrop(look, mood, p, Modifier.fillMaxSize())
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Hero(vm, s, look, p, page, scroll, clip,
                    onClose = { navController.popBackStack() }, onAdd = { adding = true },
                    onStyle = { navController.navigate("playerstyle") }, onSound = { navController.navigate("sound") },
                    onMore = { hold(com.moonlight.android.ui.components.HeldItem(s.title, s.artist, s.albumArtUri, s.uri)) },
                    onArtist = { if (!TrackMeta.isUnknown(s.artist)) navController.openArtist(s.artist) })
                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (!s.isRadio && s.title.isNotBlank() && look.style != PlayerStyle.LYRICS) PlayerPanel("Letra", look, p) {
                        Lyrics(s, vm.position, p, 300.dp) { vm.seekTo(it) }
                    }
                    UpNext(vm, look, p)
                    if (clip != null) ClipSource(clip, look, p)
                    AboutArtist(s.artist, look, p, navController)
                }
                Spacer(Modifier.navigationBarsPadding().height(28.dp))
            }
        }
    }
}

@Composable
private fun Hero(
    vm: PlaybackViewModel, s: PlaybackState, look: PlayerLook, p: PlayerPalette, page: Dp, scroll: ScrollState, clip: com.moonlight.android.data.online.Clip?,
    onClose: () -> Unit, onAdd: () -> Unit, onStyle: () -> Unit, onSound: () -> Unit, onMore: () -> Unit, onArtist: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Com clipe, ele toma o lugar da capa e ocupa o topo da tela, como no Pôster.
    val poster = look.style == PlayerStyle.POSTER || clip != null
    Box(Modifier.fillMaxWidth().heightIn(min = page)) {
        if (poster) Box(Modifier.fillMaxWidth().height(page * 0.62f)) {
            Cover(s.albumArtUri, s.title, Modifier.fillMaxSize(), LARGE)
            if (clip != null) ClipView(clip.video, s.isPlaying, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.3f to Color.Transparent, 0.6f to p.base.copy(alpha = 0.35f), 1f to p.base)))
        }
        // No pôster o fundo abaixo da imagem precisa da mesma cor em que ela termina.
        if (poster) Box(Modifier.matchParentSize().padding(top = page * 0.62f).background(Brush.verticalGradient(0f to p.base, 1f to p.base.copy(alpha = 0f))))
        Column(
            Modifier.fillMaxWidth().heightIn(min = page).systemBarsPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TopButton(Icons.Filled.KeyboardArrowDown, "Fechar", look, p, onClose)
                Spacer(Modifier.weight(1f))
                TopButton(Icons.Filled.Palette, "Estilo do player", look, p, onStyle)
                Spacer(Modifier.width(8.dp))
                TopButton(Icons.Filled.GraphicEq, "Equalizador e transição", look, p, onSound)
                if (s.uri.isNotBlank() && !s.isRadio) { Spacer(Modifier.width(8.dp)); TopButton(Icons.Filled.MoreVert, "Mais opções", look, p, onMore) }
            }
            val coverMax = page * 0.42f
            if (clip != null) Spacer(Modifier.height(page * 0.42f)) else when (look.style) {
                PlayerStyle.POSTER -> Spacer(Modifier.height(page * 0.30f))
                PlayerStyle.LYRICS -> Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlayerCover(s.albumArtUri, s.title, look.cover, s.isPlaying, Modifier.size(64.dp), CARD)
                    Spacer(Modifier.width(14.dp))
                    Titles(s, p, false, Modifier.weight(1f), onArtist)
                    AddButton(p, s, onAdd)
                }
                PlayerStyle.RETRO -> if (look.cover == CoverShape.DISC) PlayerCover(s.albumArtUri, s.title, look.cover, s.isPlaying, Modifier.heightIn(max = coverMax).aspectRatio(1f))
                    else RetroCard(Modifier.heightIn(max = coverMax).aspectRatio(1f), coverShape(look.cover), lift = 6.dp, clip = true) { Cover(s.albumArtUri, s.title, Modifier.fillMaxSize(), LARGE) }
                else -> {
                    val scale by animateFloatAsState(if (s.isPlaying || look.style != PlayerStyle.GLASS) 1f else 0.84f, spring(0.7f, 300f), label = "capa")
                    PlayerCover(s.albumArtUri, s.title, look.cover, s.isPlaying,
                        Modifier.heightIn(max = coverMax).aspectRatio(1f).graphicsLayer { scaleX = scale; scaleY = scale })
                }
            }
            if (look.style == PlayerStyle.LYRICS) Lyrics(s, vm.position, p, page * 0.46f, big = true) { vm.seekTo(it) }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                when (look.style) {
                    PlayerStyle.RETRO, PlayerStyle.VINYL -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.width(48.dp))
                            Titles(s, p, true, Modifier.weight(1f), onArtist)
                            AddButton(p, s, onAdd)
                        }
                    }
                    PlayerStyle.LYRICS -> Unit
                    else -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Titles(s, p, false, Modifier.weight(1f), onArtist)
                        AddButton(p, s, onAdd)
                    }
                }
                s.error?.let { ErrorCard(it) { vm.retry() } }
                if (s.isRadio) Badge("Ao vivo", Modifier.padding(12.dp), Pink)
                else PlayerBar(look.bar, vm.position, s.durationMs, s.isPlaying, p) { vm.seekTo(it) }
                Controls(s, look.style, p, vm)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Mode(Icons.Filled.Shuffle, "Embaralhar", s.shuffleEnabled, p, vm::toggleShuffle)
                    TextButton(onClick = { scope.launch { scroll.animateScrollTo(with(density) { page.roundToPx() } - 60) } }) {
                        Icon(Icons.Filled.KeyboardArrowDown, null, tint = p.ink)
                        Text(if (look.style == PlayerStyle.LYRICS) "Fila e artista" else "Letra, fila e artista", color = p.ink)
                    }
                    Mode(if (s.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat, "Repetir", s.repeatMode != Player.REPEAT_MODE_OFF, p, vm::cycleRepeatMode)
                }
            }
        }
    }
}

@Composable
private fun TopButton(icon: ImageVector, label: String, look: PlayerLook, p: PlayerPalette, onClick: () -> Unit) {
    if (look.style == PlayerStyle.RETRO) RoundIconButton(icon, label, onClick)
    else Box(Modifier.size(48.dp).clip(CircleShape).background(p.panel).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Icon(icon, label, tint = p.ink) }
}

@Composable
private fun AddButton(p: PlayerPalette, s: PlaybackState, onAdd: () -> Unit) {
    if (s.uri.isNotBlank()) IconButton(onClick = onAdd, modifier = Modifier.size(48.dp).clip(CircleShape).background(p.panel)) { Icon(Icons.Filled.PlaylistAdd, "Adicionar à playlist", tint = p.ink) }
}

@Composable
private fun Titles(s: PlaybackState, p: PlayerPalette, center: Boolean, modifier: Modifier, onArtist: () -> Unit) {
    val align = if (center) TextAlign.Center else TextAlign.Start
    Column(modifier, horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
        Text(s.title.ifBlank { "Nada tocando" }, style = MaterialTheme.typography.headlineSmall, color = p.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = align)
        if (s.artist.isNotBlank()) Text(
            s.artist, style = MaterialTheme.typography.titleMedium, color = p.soft, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Ver artista", onClick = onArtist).padding(vertical = 6.dp)
        )
    }
}

@Composable
private fun ErrorCard(message: String, onRetry: () -> Unit) {
    RetroCard(Modifier.fillMaxWidth().padding(top = 10.dp), fill = Pink) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Não tocou: $message", Modifier.weight(1f).padding(vertical = 12.dp), style = MaterialTheme.typography.bodySmall, color = OnColor)
            TextButton(onClick = onRetry) { Text("Tentar de novo", color = OnColor) }
        }
    }
}

@Composable
private fun Controls(s: PlaybackState, style: PlayerStyle, p: PlayerPalette, vm: PlaybackViewModel) {
    val icon = if (s.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow
    val label = if (s.isPlaying) "Pausar" else "Tocar"
    @Composable fun play(tint: Color, size: Dp) {
        if (s.isLoading) CircularProgressIndicator(Modifier.size(size * 0.75f), color = tint, strokeWidth = 4.dp) else Icon(icon, label, Modifier.size(size), tint = tint)
    }
    if (style == PlayerStyle.TONAL) Row(Modifier.fillMaxWidth().height(84.dp).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // Botão central largo, que fica mais quadrado quando está tocando.
        val corner by animateFloatAsState(if (s.isPlaying) 24f else 40f, label = "botão")
        val side = Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(28.dp)).background(p.ink.copy(alpha = 0.14f))
        Box(side.clickable(onClick = vm::skipPrev), contentAlignment = Alignment.Center) { Icon(Icons.Filled.SkipPrevious, "Anterior", Modifier.size(34.dp), tint = p.ink) }
        Box(Modifier.weight(1.8f).fillMaxHeight().clip(RoundedCornerShape(corner.dp)).background(p.accent).clickable(onClick = vm::togglePause), contentAlignment = Alignment.Center) { play(p.onAccent, 40.dp) }
        Box(side.clickable(onClick = vm::skipNext), contentAlignment = Alignment.Center) { Icon(Icons.Filled.SkipNext, "Próxima", Modifier.size(34.dp), tint = p.ink) }
        return
    }
    val big = style == PlayerStyle.GLASS
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = vm::skipPrev, modifier = Modifier.size(64.dp)) { Icon(if (big) Icons.Filled.FastRewind else Icons.Filled.SkipPrevious, "Anterior", Modifier.size(if (big) 48.dp else 38.dp), tint = p.ink) }
        when {
            style == PlayerStyle.RETRO -> RetroCard(Modifier.size(80.dp), CircleShape, Yellow, 5.dp, onClick = vm::togglePause) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { play(OnColor, 40.dp) } }
            big -> IconButton(onClick = vm::togglePause, modifier = Modifier.size(84.dp)) { play(p.ink, 68.dp) }
            else -> Box(Modifier.size(76.dp).clip(CircleShape).background(p.accent).clickable(onClick = vm::togglePause), contentAlignment = Alignment.Center) { play(p.onAccent, 40.dp) }
        }
        IconButton(onClick = vm::skipNext, modifier = Modifier.size(64.dp)) { Icon(if (big) Icons.Filled.FastForward else Icons.Filled.SkipNext, "Próxima", Modifier.size(if (big) 48.dp else 38.dp), tint = p.ink) }
    }
}

@Composable
private fun Mode(icon: ImageVector, label: String, on: Boolean, p: PlayerPalette, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(if (on) p.accent else Color.Transparent).clickable(onClick = onClick), contentAlignment = Alignment.Center
    ) { Icon(icon, if (on) "$label, ligado" else label, tint = if (on) p.onAccent else p.ink) }
}

@Composable
private fun PlayerPanel(title: String, look: PlayerLook, p: PlayerPalette, content: @Composable ColumnScope.() -> Unit) {
    val body: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = p.ink)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
    if (look.style == PlayerStyle.RETRO) RetroCard(Modifier.fillMaxWidth()) { body() }
    else Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(p.panel)) { body() }
}

@Composable
internal fun Lyrics(s: PlaybackState, position: StateFlow<Long>, p: PlayerPalette, height: Dp, big: Boolean = false, onSeek: (Long) -> Unit) {
    val vm: LyricsViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    // Espera a duração: com ela a LRCLIB acerta a versão certa da música.
    LaunchedEffect(s.title, s.artist, s.durationMs > 0) { if (s.durationMs > 0) vm.loadFor(s.title, s.artist, s.durationMs) }
    Box(Modifier.fillMaxWidth().then(if (big) Modifier.height(height) else Modifier)) {
        when (val l = state) {
            LyricsState.Idle, LyricsState.Loading -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp, color = p.ink)
            LyricsState.NotFound -> Text("Não achei a letra desta música.", style = MaterialTheme.typography.bodyLarge, color = p.soft)
            is LyricsState.PlainOnly -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = height)) { item { Text(l.text, style = MaterialTheme.typography.bodyLarge, color = p.ink) } }
            is LyricsState.Synced -> {
                val now = position.collectAsStateWithLifecycle()
                val active by remember(l) { derivedStateOf { LrcParser.activeLineIndex(l.lines, now.value) } }
                val list = rememberLazyListState()
                LaunchedEffect(active) { if (active >= 0) list.animateScrollToItem((active - 2).coerceAtLeast(0)) }
                LazyColumn(state = list, modifier = Modifier.fillMaxWidth().height(height)) {
                    itemsIndexed(l.lines) { i, line ->
                        Text(
                            line.text.ifBlank { "♪" },
                            style = if (big) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                            color = if (i == active) p.ink else p.ink.copy(alpha = 0.42f),
                            modifier = Modifier.fillMaxWidth().clickable { onSeek(line.timeMs) }.padding(vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

/** De onde vem o vídeo do fundo, com a página do clipe inteiro. */
@Composable
private fun ClipSource(clip: com.moonlight.android.data.online.Clip, look: PlayerLook, p: PlayerPalette) {
    val context = androidx.compose.ui.platform.LocalContext.current
    PlayerPanel("Clipe no fundo", look, p) {
        Text("${clip.title}, ${clip.artist}", style = MaterialTheme.typography.titleSmall, color = p.ink)
        TextButton({ runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(clip.page))) } }) { Text("Ver inteiro na Apple", color = p.ink) }
    }
}

@Composable
private fun UpNext(vm: PlaybackViewModel, look: PlayerLook, p: PlayerPalette) {
    val next by vm.upNext.collectAsStateWithLifecycle()
    val s by vm.state.collectAsStateWithLifecycle()
    val finding by vm.finding.collectAsStateWithLifecycle()
    if (!s.hasTrack || s.isRadio) return
    PlayerPanel("A seguir", look, p) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(p.ink.copy(alpha = 0.12f)).clickable(enabled = !finding, onClick = vm::playSimilar).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (finding) CircularProgressIndicator(Modifier.size(20.dp), color = p.ink, strokeWidth = 3.dp) else Icon(Icons.Filled.AutoAwesome, null, Modifier.size(20.dp), tint = p.ink)
            Spacer(Modifier.width(12.dp))
            Text(if (finding) "Procurando..." else "Seguir na vibe desta música", style = MaterialTheme.typography.titleSmall, color = p.ink)
        }
        Spacer(Modifier.height(8.dp))
        next.take(6).forEach { item ->
            val m = item.mediaMetadata
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { vm.playFromQueue(item) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(m.artworkUri?.toString(), m.title?.toString().orEmpty(), Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(m.title?.toString().orEmpty(), style = MaterialTheme.typography.titleSmall, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(m.artist?.toString().orEmpty(), style = MaterialTheme.typography.bodySmall, color = p.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Quem está cantando: foto, história e álbuns, com a página completa a um toque. */
@Composable
private fun AboutArtist(name: String, look: PlayerLook, p: PlayerPalette, nav: NavController) {
    if (TrackMeta.isUnknown(name)) return
    val (load, _) = rememberLoad(name) { delay(500); MusicCatalog.artistByName(name) }
    val a = (load as? Load.Ok)?.value ?: return
    PlayerPanel("Sobre o artista", look, p) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.7f).clip(RoundedCornerShape(16.dp)).clickable { nav.openArtist(a.name, a.id) }) {
            Cover(a.photo, a.name, Modifier.fillMaxSize(), LARGE)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f))))
            Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                Text(a.name, style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (a.listeners.isNotBlank()) Text(a.listeners, style = MaterialTheme.typography.bodyMedium, color = Color.White)
            }
        }
        if (a.about.isNotBlank()) {
            var open by remember(a.id) { mutableStateOf(false) }
            Text(a.about, style = MaterialTheme.typography.bodyMedium, color = p.ink, maxLines = if (open) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 14.dp).clickable { open = !open })
            TextButton(onClick = { open = !open }) { Text(if (open) "Mostrar menos" else "Ler a história toda", color = p.ink) }
        }
        val albums = a.shelves.firstOrNull { s -> s.cards.all { it.kind == CardKind.ALBUM } }
        if (albums != null) {
            Text(albums.title, style = MaterialTheme.typography.titleMedium, color = p.ink, modifier = Modifier.padding(vertical = 8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(albums.cards) { c ->
                    Column(Modifier.width(104.dp).clickable { nav.openCard(c) }) {
                        Cover(c.cover, c.title, Modifier.size(104.dp).clip(RoundedCornerShape(12.dp)), CARD)
                        Text(c.title, style = MaterialTheme.typography.labelLarge, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        Text(c.subtitle, style = MaterialTheme.typography.labelMedium, color = p.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        RetroButton("Ver página do artista", { nav.openArtist(a.name, a.id) }, Modifier.fillMaxWidth(), Icons.Filled.Person)
    }
}

// ── Escolha do estilo ───────────────────────────────────────────────────

@Composable
fun PlayerStyleScreen(nav: NavController) {
    val prefs = prefsViewModel()
    val look by prefs.look.collectAsStateWithLifecycle()
    val s by playbackViewModel().state.collectAsStateWithLifecycle()
    val title = s.title.ifBlank { "Sua música" }
    val mood = rememberCoverMood(s.albumArtUri, title)
    val r = LocalRetro.current
    val start = rememberLazyListState((look.style.ordinal - 1).coerceAtLeast(0))
    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState())) {
        BackHeader("Estilo do player", { nav.popBackStack() }, Modifier.padding(horizontal = 16.dp))
        LazyRow(state = start, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(PlayerStyle.entries) { st ->
                val on = st == look.style
                val shown = if (on) look else PlayerLook.of(st)
                Column(Modifier.width(158.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    RetroCard(Modifier.fillMaxWidth().height(300.dp), RoundedCornerShape(26.dp), clip = true, onClick = { prefs.setLook(PlayerLook.of(st)) }) {
                        Preview(shown, mood, s, title)
                        if (on) Badge("Em uso", Modifier.align(Alignment.TopCenter).padding(top = 10.dp), Yellow)
                    }
                    Text(st.label, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
                    Text(st.hint, style = MaterialTheme.typography.bodySmall, color = r.inkSoft, textAlign = TextAlign.Center)
                }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            if (look.style != PlayerStyle.POSTER) Options("Capa", CoverShape.entries, look.cover, { it.label }) { prefs.setLook(look.copy(cover = it)) }
            Options("Barra de progresso", BarShape.entries, look.bar, { it.label }) { prefs.setLook(look.copy(bar = it)) }
            Options("Fundo", BackdropKind.entries, look.backdrop, { it.label }) { prefs.setLook(look.copy(backdrop = it)) }
            val clipOn by prefs.clip.collectAsStateWithLifecycle()
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Clipe no fundo", style = MaterialTheme.typography.titleMedium)
                    Text("Vídeo mudo da música, só no Wi-Fi", style = MaterialTheme.typography.bodySmall, color = r.inkSoft)
                }
                Switch(clipOn, prefs::setClip)
            }
            Spacer(Modifier.height(18.dp))
            if (s.hasTrack) RetroButton("Ver no player", {
                if (!nav.popBackStack("player", false)) nav.navigate("player")
            }, Modifier.fillMaxWidth(), Icons.Filled.PlayArrow)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Options(title: String, all: List<T>, current: T, label: (T) -> String, onPick: (T) -> Unit) {
    SectionTitle(title, Modifier.padding(top = 6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        all.forEach { Choice(label(it), it == current) { onPick(it) } }
    }
}

/** Miniatura fiel ao estilo, com a capa que está tocando. */
@Composable
private fun Preview(look: PlayerLook, mood: CoverMood, s: PlaybackState, title: String) {
    val p = playerPalette(look, mood.color, LocalRetro.current)
    val st = look.style
    Box(Modifier.fillMaxSize()) {
        PlayerBackdrop(look, mood, p, Modifier.fillMaxSize())
        if (st == PlayerStyle.POSTER) Box(Modifier.fillMaxWidth().height(190.dp)) {
            Cover(s.albumArtUri, title, Modifier.fillMaxSize(), CARD)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to p.base)))
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp).padding(top = 44.dp, bottom = 16.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally) {
            when (st) {
                PlayerStyle.POSTER -> Spacer(Modifier.height(100.dp))
                PlayerStyle.LYRICS -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    PlayerCover(s.albumArtUri, title, look.cover, false, Modifier.size(34.dp), THUMB)
                    listOf(0.6f, 0.9f, 0.7f, 0.85f).forEachIndexed { i, w -> Box(Modifier.fillMaxWidth(w).height(11.dp).clip(CircleShape).background(p.ink.copy(alpha = if (i == 1) 1f else 0.35f))) }
                }
                else -> PlayerCover(s.albumArtUri, title, look.cover, false,
                    Modifier.size(122.dp).then(if (st == PlayerStyle.RETRO && look.cover != CoverShape.DISC) Modifier.border(2.dp, p.ink, coverShape(look.cover)) else Modifier), CARD)
            }
            val left = st != PlayerStyle.RETRO && st != PlayerStyle.VINYL
            if (st != PlayerStyle.LYRICS) Text(title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = if (left) TextAlign.Start else TextAlign.Center)
            Box(Modifier.fillMaxWidth().height(if (look.bar == BarShape.THICK) 8.dp else 4.dp).clip(CircleShape).background(p.ink.copy(alpha = 0.3f))) { Box(Modifier.fillMaxWidth(0.4f).fillMaxHeight().background(p.ink)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                val tonal = st == PlayerStyle.TONAL
                val sideBox = if (tonal) Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(13.dp)).background(p.ink.copy(alpha = 0.14f)) else Modifier.size(34.dp)
                Box(sideBox, contentAlignment = Alignment.Center) { Icon(Icons.Filled.SkipPrevious, null, tint = p.ink) }
                val plain = st == PlayerStyle.GLASS
                Box((if (tonal) Modifier.weight(1.8f).height(38.dp).clip(RoundedCornerShape(13.dp)) else Modifier.size(44.dp).clip(CircleShape)).background(if (plain) Color.Transparent else p.accent), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Pause, null, Modifier.size(if (plain) 38.dp else 24.dp), tint = if (plain) p.ink else p.onAccent)
                }
                Box(sideBox, contentAlignment = Alignment.Center) { Icon(Icons.Filled.SkipNext, null, tint = p.ink) }
            }
        }
    }
}
