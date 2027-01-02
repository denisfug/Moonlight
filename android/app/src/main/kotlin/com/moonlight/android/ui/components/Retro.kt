package com.moonlight.android.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moonlight.android.ui.theme.*
import com.moonlight.android.ui.viewmodel.OnlineViewModel
import com.moonlight.android.ui.viewmodel.PlaybackViewModel
import com.moonlight.android.ui.viewmodel.PrefsViewModel

// ViewModels únicos da Activity: todas as telas veem o mesmo estado e nada é recarregado ao trocar de aba.
@Composable
fun activity() = LocalContext.current as ComponentActivity
@Composable
fun playbackViewModel(): PlaybackViewModel = viewModel(viewModelStoreOwner = activity())
@Composable
fun onlineViewModel(): OnlineViewModel = viewModel(viewModelStoreOwner = activity())
@Composable
fun prefsViewModel(): PrefsViewModel = viewModel(viewModelStoreOwner = activity())

@Composable
inline fun <reified T : androidx.lifecycle.ViewModel> appViewModel(): T = viewModel(viewModelStoreOwner = activity())

val CardShape = RoundedCornerShape(16.dp)
val PillShape = RoundedCornerShape(50)

/**
 * Card com contorno e sombra dura; afunda ao ser pressionado.
 * Sombra, fundo e contorno saem de um desenho só, com o contorno calculado uma
 * vez. [clip] só é preciso quando o conteúdo encosta na borda (capas).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun RetroCard(
    modifier: Modifier = Modifier,
    shape: Shape = CardShape,
    fill: Color = LocalRetro.current.card,
    lift: Dp = 4.dp,
    clip: Boolean = false,
    onClick: (() -> Unit)? = null,
    onHold: (() -> Unit)? = null,
    line: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val r = LocalRetro.current
    val tv = LocalTv.current
    val source = remember { MutableInteractionSource() }
    val pressed = if (onClick != null) source.collectIsPressedAsState() else null
    // Na TV, o que o controle escolheu ganha um anel amarelo por fora.
    val chosen = if (tv && onClick != null) source.collectIsFocusedAsState().value else false
    Box(
        modifier
            .then(if (chosen) Modifier.zIndex(1f).drawWithCache {
                val l = lift.toPx(); val out = 3.dp.toPx()
                val ring = shape.createOutline(Size(size.width - l + out * 2, size.height - l + out * 2), layoutDirection, this)
                onDrawBehind { translate(-out, -out) { drawOutline(ring, r.ink, style = Stroke(9.dp.toPx())); drawOutline(ring, Yellow, style = Stroke(5.dp.toPx())) } }
            } else Modifier)
            .drawWithCache {
                val l = lift.toPx()
                val outline = shape.createOutline(Size(size.width - l, size.height - l), layoutDirection, this)
                onDrawBehind { translate(l, l) { drawOutline(outline, r.shadow) } }
            }
            .padding(end = lift, bottom = lift)
            .offset { val d = if (pressed?.value == true) lift.roundToPx() else 0; IntOffset(d, d) }
            .drawWithCache {
                val w = 2.dp.toPx()
                val face = shape.createOutline(size, layoutDirection, this)
                val edge = shape.createOutline(Size(size.width - w, size.height - w), layoutDirection, this)
                val stroke = Stroke(w)
                onDrawWithContent {
                    drawOutline(face, fill)
                    drawContent()
                    if (line) translate(w / 2, w / 2) { drawOutline(edge, r.ink, style = stroke) }
                }
            }
            .then(if (clip) Modifier.clip(shape) else Modifier)
            .then(if (tv && onClick != null && onHold != null) Modifier.tvHold(onHold) else Modifier)
            .then(if (onClick != null) Modifier.combinedClickable(source, indication = null, onLongClick = onHold, onClick = onClick) else Modifier),
        content = content
    )
}

@Composable
fun RetroButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    fill: Color = Yellow,
    enabled: Boolean = true
) {
    val ink = if (enabled) OnColor else LocalRetro.current.inkSoft
    RetroCard(modifier, PillShape, if (enabled) fill else fill.copy(alpha = 0.35f).compositeOver(LocalRetro.current.card), 3.dp, onClick = if (enabled) onClick else null) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 20.dp).align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(20.dp), tint = ink)
                Spacer(Modifier.width(8.dp))
            }
            Text(text, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun RoundIconButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, fill: Color = LocalRetro.current.card) {
    val tint = if (fill == LocalRetro.current.card) LocalRetro.current.ink else OnColor
    RetroCard(modifier.size(51.dp), CircleShape, fill, 3.dp, onClick = onClick) {
        Icon(icon, label, Modifier.size(22.dp).align(Alignment.Center), tint = tint)
    }
}

@Composable
fun RetroSearch(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSubmit: (() -> Unit)? = null
) {
    val focus = LocalFocusManager.current
    // Na TV o campo é um botão: se abrisse o teclado só de passar por ele, tomaria a tela toda hora.
    val tv = LocalTv.current
    var typing by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    var had by remember { mutableStateOf(false) }
    if (tv && !typing) {
        RetroCard(modifier.fillMaxWidth(), PillShape, onClick = { had = false; typing = true }) {
            Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Search, null)
                Text(value.ifEmpty { placeholder }, Modifier.padding(start = 14.dp), style = MaterialTheme.typography.bodyLarge, color = if (value.isEmpty()) LocalRetro.current.inkSoft else LocalRetro.current.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        return
    }
    if (tv) LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
    RetroCard(modifier.fillMaxWidth(), PillShape) {
        TextField(
            value = value, onValueChange = onValueChange, singleLine = true,
            placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = if (value.isEmpty()) null else ({
                IconButton(onClick = { onValueChange("") }) { Icon(Icons.Filled.Close, "Limpar") }
            }),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); onSubmit?.invoke() }),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent
            ),
            modifier = Modifier.fillMaxWidth().then(if (tv) Modifier.tvField().focusRequester(field).onFocusChanged { if (it.isFocused) had = true else if (had) typing = false } else Modifier)
        )
    }
}

data class QuickChip(val label: String, val icon: ImageVector, val color: Color, val onClick: () -> Unit)

/** Atalhos em grade de duas colunas, com ícone num círculo colorido. */
@Composable
fun QuickChipsGrid(chips: List<QuickChip>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        chips.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { chip ->
                    RetroCard(Modifier.weight(1f), PillShape, lift = 3.dp, onClick = chip.onClick) {
                        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconDot(chip.icon, chip.color, 34.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(chip.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun IconDot(icon: ImageVector, color: Color, size: Dp = 40.dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(color).border(2.dp, LocalRetro.current.ink, CircleShape),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, Modifier.size(size * 0.5f), tint = OnColor) }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

/** Cabeçalho das telas internas: voltar + título. */
@Composable
fun BackHeader(title: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        // O controle da TV já tem a tecla Voltar.
        if (!LocalTv.current) { RoundIconButton(Icons.Filled.ArrowBack, "Voltar", onBack); Spacer(Modifier.width(14.dp)) }
        Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Badge(text: String, modifier: Modifier = Modifier, color: Color = Pink) {
    Text(
        text, style = MaterialTheme.typography.labelSmall, color = OnColor,
        modifier = modifier.clip(PillShape).background(color).border(2.dp, OnColor, PillShape).padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

/** Card de capa com selo e legenda dentro da moldura. */
@Composable
fun DiscoverCard(
    title: String, subtitle: String, coverUri: String?, badge: String?,
    aspect: Float = 1f, width: Dp = 158.dp, onHold: (() -> Unit)? = null, onClick: () -> Unit
) {
    RetroCard(Modifier.width(width), clip = true, onClick = onClick, onHold = onHold) {
        Column {
            Box {
                Cover(coverUri, title, Modifier.fillMaxWidth().aspectRatio(aspect), CARD)
                if (badge != null) Badge(badge, Modifier.padding(8.dp))
            }
            HorizontalDivider(thickness = 2.dp, color = LocalRetro.current.ink)
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = LocalRetro.current.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Linha de faixa: capa, título, artista e ações. */
@Composable
fun TrackRow(
    title: String, artist: String, coverUrl: String?, active: Boolean,
    modifier: Modifier = Modifier, meta: String? = null, onClick: () -> Unit,
    /** Endereço da música: com ele, segurar o dedo abre o menu. */
    uri: String? = null, removeLabel: String = "", onRemove: (() -> Unit)? = null,
    /** Na TV o botão do fim da linha some, porque segurar OK já oferece o mesmo; verdadeiro = mostrar assim mesmo. */
    keepTrailing: Boolean = false,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    val r = LocalRetro.current
    val ink = if (active) OnColor else r.ink
    val hold = LocalHold.current
    RetroCard(modifier.fillMaxWidth(), fill = if (active) Yellow else r.card, lift = 3.dp, onClick = onClick,
        onHold = if (uri == null) null else { { hold(HeldItem(title, artist, coverUrl, uri, removeLabel = removeLabel, onRemove = onRemove)) } }) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(coverUrl, title, Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).border(2.dp, r.ink, RoundedCornerShape(10.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(artist.ifBlank { null }, meta).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = if (active) OnColor else r.inkSoft,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            if (keepTrailing || !LocalTv.current) CompositionLocalProvider(LocalContentColor provides ink) { trailing() }
        }
    }
}

// ── Desenhos ────────────────────────────────────────────────────────────

fun DrawScope.star(center: Offset, radius: Float, fill: Color, ink: Color?, stroke: Float) {
    val k = radius * 0.16f
    val p = Path().apply {
        moveTo(center.x, center.y - radius)
        quadraticBezierTo(center.x + k, center.y - k, center.x + radius, center.y)
        quadraticBezierTo(center.x + k, center.y + k, center.x, center.y + radius)
        quadraticBezierTo(center.x - k, center.y + k, center.x - radius, center.y)
        quadraticBezierTo(center.x - k, center.y - k, center.x, center.y - radius)
        close()
    }
    drawPath(p, fill)
    if (ink != null) drawPath(p, ink, style = Stroke(stroke))
}

fun DrawScope.planet(c: Offset, r: Float, body: Color, shade: Color, ring: Color, ink: Color, stroke: Float, tilt: Float = -18f) {
    val rw = r * 1.75f
    val rh = r * 0.5f
    val ringRect = Rect(c.x - rw, c.y - rh, c.x + rw, c.y + rh)
    val band = r * 0.3f
    fun half(start: Float) = rotate(tilt, c) {
        drawArc(ink, start, 180f, false, ringRect.topLeft, ringRect.size, style = Stroke(band + stroke * 2))
        drawArc(ring, start, 180f, false, ringRect.topLeft, ringRect.size, style = Stroke(band))
    }
    half(180f)   // parte de trás do anel
    drawCircle(body, r, c)
    val disc = Path().apply { addOval(Rect(c, r)) }
    clipPath(disc) { drawCircle(shade, r, c + Offset(-r * 0.55f, -r * 0.1f)) }
    drawCircle(ink, r, c, style = Stroke(stroke))
    half(0f)     // parte da frente
}

@Composable
fun PlanetArt(seed: String, modifier: Modifier = Modifier) = Cover(null, seed, modifier, CARD)

/** Faixas onduladas e planeta atrás do título das abas. */
@Composable
fun SpaceHeader(title: String, subtitle: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    val r = LocalRetro.current
    val season = remember { seasonNow() }
    Box(modifier.fillMaxWidth().height(150.dp)) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val st = 2.dp.toPx()
            listOf(r.ink, Periwinkle, Yellow).forEachIndexed { i, color ->
                val d = i * 15.dp.toPx()
                val p = Path().apply {
                    moveTo(w * 0.50f, h * 0.60f + d)
                    cubicTo(w * 0.60f, h * 0.02f + d, w * 0.78f, h * 0.34f + d, w + 40f, -h * 0.04f + d)
                }
                drawPath(p, color, style = Stroke(15.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }
            planet(Offset(w - 78.dp.toPx(), h - 46.dp.toPx()), 25.dp.toPx(), Color(0xFFFDF0D5), OnColor, Pink, OnColor, st * 1.2f)
            if (season == null) {
                star(Offset(w * 0.40f, h * 0.22f), 9.dp.toPx(), Yellow, r.ink, st)
                star(Offset(w * 0.64f, h * 0.90f), 7.dp.toPx(), Pink, r.ink, st)
            } else drawSeason(season, r.ink, Offset(w - 78.dp.toPx(), h - 46.dp.toPx()), 25.dp.toPx())
        }
        Row(Modifier.align(Alignment.TopEnd), horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
        Column(Modifier.align(Alignment.BottomStart).padding(bottom = 10.dp)) {
            Text(title, style = MaterialTheme.typography.headlineLarge)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = r.inkSoft)
        }
    }
}
