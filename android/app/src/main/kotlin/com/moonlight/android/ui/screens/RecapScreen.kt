package com.moonlight.android.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.moonlight.android.data.MoonlightDatabase
import com.moonlight.android.data.RecapRhythm
import com.moonlight.android.data.RecapSeason
import com.moonlight.android.data.TopArtist
import com.moonlight.android.data.TopSong
import com.moonlight.android.data.Totals
import com.moonlight.android.ui.components.*
import com.moonlight.android.ui.theme.OnColor
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Pink
import com.moonlight.android.ui.theme.Yellow
import com.moonlight.android.ui.viewmodel.playableItem
import kotlinx.coroutines.launch

private class Recap(val totals: Totals, val songs: List<TopSong>, val artists: List<TopArtist>, val rhythm: RecapRhythm?)
private fun java.time.LocalDate.ms() = atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

private val br = java.util.Locale("pt", "BR")
private fun minutes(ms: Long): String { val m = ms / 60_000; return if (m == 1L) "1 minuto" else "%,d minutos".format(br, m) }
private fun count(n: Int, what: String) = if (n == 1) "1 $what" else "%,d ${what}s".format(br, n)
private fun times(n: Int) = if (n == 1) "1 vez" else "%,d vezes".format(br, n)
private val Cream = Color(0xFFFDF0D5)

/** O ano em páginas para arrastar. Contado aqui no aparelho, venha a música de onde vier. */
@Composable
fun RecapScreen(navController: NavController) {
    val context = LocalContext.current
    val span = remember { RecapSeason.now() }
    val recap by produceState<Recap?>(null, span) {
        val s = span ?: return@produceState
        val dao = MoonlightDatabase.get(context).musicHistoryDao(); val a = s.from.ms(); val b = s.until.ms()
        value = Recap(dao.totals(a, b), dao.topSongs(a, b), dao.topArtists(a, b), RecapRhythm.of(dao.heardAt(a, b)))
    }
    val r = recap
    when {
        span == null -> Note("Volta no fim do ano", "A retrospectiva aparece de 15 de dezembro a 7 de janeiro.", "Voltar", Icons.Filled.ArrowBack, navController) { navController.popBackStack() }
        r == null -> Box(Modifier.fillMaxSize())
        r.totals.plays == 0 || r.songs.isEmpty() -> Note("Ainda não tem nada aqui", "Ouça algumas músicas e elas aparecem nesta tela.", "Buscar música", Icons.Filled.Search, navController) { navController.navigate("search") }
        else -> Pages(r, span.name, navController)
    }
}

@Composable
private fun Note(title: String, text: String, action: String, icon: androidx.compose.ui.graphics.vector.ImageVector, navController: NavController, go: () -> Unit) =
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 16.dp)) {
        BackHeader("Retrospectiva", { navController.popBackStack() }); EmptyCard(title, text, action, icon, go)
    }

private class Page(val fill: Color, val ink: Color = OnColor, val body: @Composable ColumnScope.() -> Unit)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Pages(r: Recap, year: String, navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pbVm = playbackViewModel()
    val poster by produceState<Bitmap?>(null, r) { value = runCatching { RecapPoster.draw(context, year, minutes(r.totals.ms), r.artists, r.songs) }.getOrNull() }
    fun play(i: Int) { pbVm.playQueue(r.songs.map { playableItem(it.uri, it.title, it.artist, it.cover) }, i); navController.navigate("player") }
    val pages = buildList {
        add(Page(OnColor, Cream) {
            Box(Modifier.size(210.dp).background(Yellow, CircleShape)) {
                Box(Modifier.padding(start = 46.dp, top = 52.dp).size(34.dp).background(Pink, CircleShape)); Box(Modifier.padding(start = 118.dp, top = 92.dp).size(52.dp).background(Pink, CircleShape)); Box(Modifier.padding(start = 64.dp, top = 140.dp).size(24.dp).background(Pink, CircleShape))
            }
            Spacer(Modifier.height(36.dp))
            Big("Seu $year em música"); Small(if (LocalTv.current) "Aperte para o lado" else "Arraste para o lado")
        })
        add(Page(Yellow) { Small("Você ouviu"); Big(minutes(r.totals.ms)); Small("${count(r.totals.songs, "música")} de ${count(r.totals.artists, "artista")}") })
        r.artists.firstOrNull()?.let { a ->
            add(Page(Pink) { Small("Seu artista do ano"); Spacer(Modifier.height(20.dp)); Art(a.cover, a.artist, true); Spacer(Modifier.height(24.dp)); Big(a.artist); Small("Tocou ${times(a.plays)}") })
            if (r.artists.size > 1) add(Page(Periwinkle) { Big("Seus artistas"); Spacer(Modifier.height(20.dp)); r.artists.forEachIndexed { i, x -> Line(i, x.cover, x.artist, times(x.plays), true) } })
        }
        val top = r.songs.first()
        add(Page(Cream) { Small("A música do ano"); Spacer(Modifier.height(20.dp)); Art(top.cover, top.title, false); Spacer(Modifier.height(24.dp)); Big(top.title); Small("${top.artist}, ${times(top.plays)}"); Spacer(Modifier.height(20.dp)); RetroButton("Tocar", { play(0) }, icon = Icons.Filled.PlayArrow) })
        if (r.songs.size > 1) add(Page(Yellow) { Big("Suas músicas"); Spacer(Modifier.height(20.dp)); r.songs.take(5).forEachIndexed { i, x -> Line(i, x.cover, x.title, x.artist, false) { play(i) } } })
        r.rhythm?.let { m -> add(Page(Pink) { Small("Seu mês mais musical"); Big(m.month); Small("${times(m.inMonth)} com o play apertado"); Spacer(Modifier.height(44.dp)); Small("Sua hora de ouvir"); Big(m.part); Small(if (m.days == 1) "Você ouviu música em 1 dia" else "Você ouviu música em ${m.days} dias") }) }
        add(Page(OnColor, Cream) {
            poster?.let { p ->
                Image(p.asImageBitmap(), "Imagem da sua retrospectiva", Modifier.weight(1f).aspectRatio(9f / 16f, true).clip(RoundedCornerShape(20.dp)).border(2.dp, Cream.copy(alpha = 0.3f), RoundedCornerShape(20.dp)), contentScale = ContentScale.Crop)
                Spacer(Modifier.height(16.dp))
                RetroButton("Compartilhar", { scope.launch { runCatching { RecapPoster.share(context, p, year) } } }, Modifier.fillMaxWidth(), Icons.Filled.Share, Yellow)
            } ?: Small("Montando a imagem...")
        })
    }
    val at = rememberPagerState { pages.size }
    val tv = LocalTv.current
    fun go(by: Int) = scope.launch { at.animateScrollToPage((at.currentPage + by).coerceIn(0, pages.size - 1)) }
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
        val n = e.nativeKeyEvent
        val by = when (n.keyCode) { android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> 1; android.view.KeyEvent.KEYCODE_DPAD_LEFT -> -1; else -> 0 }
        if (!tv || by == 0) false else { if (n.action == android.view.KeyEvent.ACTION_DOWN && n.repeatCount == 0) go(by); true }
    }.then(if (tv) Modifier.focusable() else Modifier)) {
        HorizontalPager(at, Modifier.fillMaxSize()) { i ->
            val p = pages[i]
            CompositionLocalProvider(LocalContentColor provides p.ink) {
                Column(
                    // Tocar também anda, como nos stories: metade direita avança, esquerda volta.
                    Modifier.fillMaxSize().background(p.fill).pointerInput(pages.size) { detectTapGestures { o -> scope.launch { at.animateScrollToPage((i + if (o.x > size.width / 3) 1 else -1).coerceIn(0, pages.size - 1)) } } }
                        .systemBarsPadding().padding(top = 72.dp, bottom = 24.dp).padding(horizontal = 28.dp),
                    Arrangement.Center, Alignment.CenterHorizontally
                ) { p.body(this) }
            }
        }
        val ink = pages[at.currentPage].ink
        Column(Modifier.systemBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { pages.indices.forEach { i -> Box(Modifier.weight(1f).height(4.dp).background(ink.copy(alpha = if (i <= at.currentPage) 1f else 0.25f), CircleShape)) } }
            if (!tv) IconButton({ navController.popBackStack() }, Modifier.align(Alignment.End)) { Icon(Icons.Filled.Close, "Fechar", tint = ink) }
        }
    }
}

@Composable private fun Big(s: String) = Text(s, style = if (s.length > 22) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
@Composable private fun Small(s: String) = Text(s, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
@Composable private fun Art(url: String?, seed: String, round: Boolean) {
    val shape = if (round) CircleShape else RoundedCornerShape(24.dp)
    Cover(url, seed, Modifier.size(230.dp).clip(shape).border(3.dp, OnColor, shape), LARGE)
}
@Composable private fun Line(i: Int, cover: String?, title: String, sub: String, round: Boolean, onClick: (() -> Unit)? = null) =
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${i + 1}", Modifier.width(36.dp), style = MaterialTheme.typography.titleLarge)
        Cover(cover, title, Modifier.size(56.dp).clip(if (round) CircleShape else RoundedCornerShape(10.dp)), THUMB)
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
