package com.moonlight.android.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moonlight.android.data.BackdropKind
import com.moonlight.android.data.BarShape
import com.moonlight.android.data.CoverShape
import com.moonlight.android.data.PlayerLook
import com.moonlight.android.data.PlayerStyle
import com.moonlight.android.ui.theme.OnColor
import com.moonlight.android.ui.theme.RetroColors
import com.moonlight.android.ui.theme.Yellow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.sin

/** Cores do player para um estilo e uma capa. */
@Immutable
data class PlayerPalette(val base: Color, val scrim: Color, val ink: Color, val soft: Color, val accent: Color, val onAccent: Color, val panel: Color)

fun playerPalette(look: PlayerLook, mood: Color, retro: RetroColors): PlayerPalette = when (look.style) {
    PlayerStyle.RETRO -> PlayerPalette(
        base = if (look.backdrop == BackdropKind.COLOR) lerp(retro.paper, mood, 0.35f) else retro.paper,
        scrim = retro.paper.copy(alpha = 0.72f), ink = retro.ink, soft = retro.inkSoft, accent = Yellow, onAccent = OnColor, panel = retro.card
    )
    PlayerStyle.TONAL -> if (retro.dark) {
        val light = lerp(mood, Color.White, 0.72f)
        PlayerPalette(lerp(mood, Color.Black, 0.80f), lerp(mood, Color.Black, 0.80f).copy(alpha = 0.72f), light, light.copy(alpha = 0.75f), light, lerp(mood, Color.Black, 0.75f), light.copy(alpha = 0.10f))
    } else {
        val deep = lerp(mood, Color.Black, 0.68f)
        PlayerPalette(lerp(mood, Color.White, 0.80f), lerp(mood, Color.White, 0.80f).copy(alpha = 0.72f), deep, deep.copy(alpha = 0.78f), deep, lerp(mood, Color.White, 0.85f), deep.copy(alpha = 0.08f))
    }
    else -> PlayerPalette(
        base = when {
            look.backdrop == BackdropKind.COLOR -> lerp(mood, Color.Black, 0.60f)
            look.style == PlayerStyle.POSTER && look.backdrop == BackdropKind.BLUR -> lerp(mood, Color.Black, 0.74f)
            else -> Color(0xFF101218)
        },
        scrim = Color.Black.copy(alpha = 0.52f), ink = Color.White, soft = Color.White.copy(alpha = 0.76f),
        accent = Color.White, onAccent = Color(0xFF101218), panel = Color.White.copy(alpha = 0.12f)
    )
}

@Composable
fun PlayerBackdrop(look: PlayerLook, mood: CoverMood, p: PlayerPalette, modifier: Modifier = Modifier) {
    Box(modifier.background(p.base)) {
        if (look.backdrop == BackdropKind.BLUR && mood.blurred != null) {
            Image(mood.blurred, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
            Box(Modifier.fillMaxSize().background(p.scrim))
        } else if (look.backdrop == BackdropKind.COLOR) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = if (p.ink == Color.White) 0.35f else 0f)))))
        }
    }
}

/** Capa no formato escolhido. O disco gira só enquanto toca. */
@Composable
fun PlayerCover(url: String?, seed: String, shape: CoverShape, playing: Boolean, modifier: Modifier = Modifier, px: Int = LARGE) {
    when (shape) {
        CoverShape.DISC -> {
            val angle = remember { Animatable(0f) }
            LaunchedEffect(playing) {
                while (playing && isActive) {
                    angle.animateTo(angle.value + 360f, tween(9000, easing = LinearEasing))
                    angle.snapTo(angle.value % 360f)
                }
            }
            Box(
                modifier.graphicsLayer { rotationZ = angle.value }.clip(CircleShape).background(Color(0xFF15161A)).drawBehind {
                    val r = size.minDimension / 2
                    for (i in 0..13) drawCircle(Color.White.copy(alpha = if (i % 3 == 0) 0.10f else 0.05f), r * (0.52f + i * 0.034f), style = Stroke(1.dp.toPx()))
                    drawArc(Color.White.copy(alpha = 0.10f), -60f, 26f, true)
                    drawArc(Color.White.copy(alpha = 0.10f), 120f, 26f, true)
                },
                contentAlignment = Alignment.Center
            ) {
                Cover(url, seed, Modifier.fillMaxSize(0.48f).clip(CircleShape), px)
                Box(Modifier.fillMaxSize(0.045f).clip(CircleShape).background(Color(0xFF15161A)))
            }
        }
        else -> Cover(url, seed, modifier.clip(coverShape(shape)), px)
    }
}

fun coverShape(s: CoverShape): Shape = when (s) {
    CoverShape.SQUARE -> RoundedCornerShape(4.dp)
    CoverShape.ROUND -> RoundedCornerShape(20.dp)
    else -> CircleShape
}

/** Barra de progresso nos três formatos. A posição é lida ao desenhar, sem refazer a tela. */
@Composable
fun PlayerBar(shape: BarShape, position: StateFlow<Long>, durationMs: Long, playing: Boolean, p: PlayerPalette, onSeek: (Long) -> Unit) {
    val now = position.collectAsStateWithLifecycle()
    var drag by remember(durationMs) { mutableStateOf<Float?>(null) }
    fun fraction() = drag ?: if (durationMs > 0) (now.value.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val phase = remember { Animatable(0f) }
    LaunchedEffect(playing, shape) {
        while (shape == BarShape.WAVE && playing && isActive) { phase.animateTo(1f, tween(1400, easing = LinearEasing)); phase.snapTo(0f) }
    }
    val seconds by remember(durationMs) { derivedStateOf { (fraction() * durationMs / 1000).toLong() } }
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(40.dp)
                .semantics {
                    contentDescription = "Posição da música"
                    progressBarRangeInfo = ProgressBarRangeInfo(if (durationMs > 0) seconds * 1000f / durationMs else 0f, 0f..1f)
                    setProgress { onSeek((it * durationMs).toLong()); true }
                }
                .pointerInput(durationMs) { detectTapGestures { if (durationMs > 0) onSeek((it.x / size.width * durationMs).toLong()) } }
                .pointerInput(durationMs) {
                    detectHorizontalDragGestures(
                        onDragStart = { drag = (it.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = { drag?.let { onSeek((it * durationMs).toLong()) }; drag = null },
                        onDragCancel = { drag = null }
                    ) { change, _ -> drag = (change.position.x / size.width).coerceIn(0f, 1f) }
                }
                .drawBehind {
                    val y = size.height / 2
                    val x = size.width * fraction()
                    val rest = p.ink.copy(alpha = 0.26f)
                    when (shape) {
                        BarShape.THIN -> {
                            val h = 4.dp.toPx()
                            drawLine(rest, Offset(0f, y), Offset(size.width, y), h, StrokeCap.Round)
                            drawLine(p.ink, Offset(0f, y), Offset(x, y), h, StrokeCap.Round)
                            drawCircle(p.ink, 8.dp.toPx(), Offset(x.coerceIn(8.dp.toPx(), maxOf(8.dp.toPx(), size.width - 8.dp.toPx())), y))
                        }
                        BarShape.THICK -> {
                            val h = (if (drag != null) 14.dp else 9.dp).toPx()
                            val c = CornerRadius(h / 2)
                            drawRoundRect(rest, Offset(0f, y - h / 2), Size(size.width, h), c)
                            val clip = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, y - h / 2, size.width, y + h / 2, c)) }
                            clipPathRect(clip) { drawRect(p.ink, Offset(0f, y - h / 2), Size(x, h)) }
                        }
                        BarShape.WAVE -> {
                            val h = 5.dp.toPx()
                            val gap = 9.dp.toPx()
                            if (x + gap < size.width) drawLine(rest, Offset(x + gap, y), Offset(size.width, y), h, StrokeCap.Round)
                            val len = 34.dp.toPx()
                            val amp = if (playing) 4.5.dp.toPx() else 0f
                            val path = Path().apply {
                                moveTo(0f, y + amp * sin(-phase.value * 2 * PI).toFloat())
                                var i = 0f
                                while (i < x) { i = minOf(i + 4f, x); lineTo(i, y + amp * sin((i / len - phase.value) * 2 * PI).toFloat()) }
                            }
                            drawPath(path, p.ink, style = Stroke(h, cap = StrokeCap.Round, join = StrokeJoin.Round))
                            drawLine(p.ink, Offset(x, y - 11.dp.toPx()), Offset(x, y + 11.dp.toPx()), h, StrokeCap.Round)
                        }
                    }
                }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("%d:%02d".format(seconds / 60, seconds % 60), style = MaterialTheme.typography.labelMedium, color = p.soft)
            val d = durationMs / 1000
            Text("%d:%02d".format(d / 60, d % 60), style = MaterialTheme.typography.labelMedium, color = p.soft)
        }
    }
}

private inline fun androidx.compose.ui.graphics.drawscope.DrawScope.clipPathRect(path: Path, block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) {
    drawContext.canvas.save(); drawContext.canvas.clipPath(path); block(); drawContext.canvas.restore()
}
