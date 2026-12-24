package com.moonlight.android.ui.components

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.moonlight.android.ui.theme.OnColor
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Pink
import com.moonlight.android.ui.theme.Yellow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Collections
import kotlin.math.absoluteValue

const val THUMB = 160
const val CARD = 400
const val LARGE = 800

private val SIZE_WH = Regex("""=w\d+-h\d+""")
private val SIZE_S = Regex("""=s\d+""")

/** Pede ao servidor a imagem no tamanho em que ela vai aparecer, não a de 1200 px. */
fun sizedCover(url: String, px: Int): String = when {
    url.contains("googleusercontent.com") || url.contains("ggpht.com") ->
        url.replace(SIZE_WH, "=w$px-h$px").replace(SIZE_S, "=s$px")
    url.contains("i.ytimg.com") && px <= THUMB * 2 -> url.replace("hqdefault", "mqdefault").replace("sddefault", "mqdefault")
    else -> url
}

// Muitos arquivos locais não têm capa: tenta uma vez só, em vez de a cada rolagem.
private val withoutCover: MutableSet<String> = Collections.synchronizedSet(HashSet())

@Composable
fun Cover(url: String?, seed: String, modifier: Modifier = Modifier, px: Int = THUMB) {
    val fallback = remember(seed, px >= CARD) { PlanetPainter(seed, if (px >= CARD) 320 else 144) }
    if (url.isNullOrBlank() || url in withoutCover) {
        Image(fallback, null, modifier, contentScale = ContentScale.Crop)
        return
    }
    val ctx = LocalContext.current
    val request = remember(url, px) {
        ImageRequest.Builder(ctx).data(sizedCover(url, px)).size(px)
            .listener(onError = { _, _ -> if (url.startsWith("content://")) withoutCover += url })
            .build()
    }
    AsyncImage(request, null, modifier, placeholder = remember(seed) { ColorPainter(artFills[seed.hashCode().absoluteValue % artFills.size]) }, error = fallback, contentScale = ContentScale.Crop)
}

/** O planeta só é desenhado se aparecer: antes cada capa que rolava desenhava um à toa. */
private class PlanetPainter(private val seed: String, private val px: Int) : Painter() {
    override val intrinsicSize = Size(px.toFloat(), px.toFloat())
    override fun DrawScope.onDraw() {
        drawImage(planetBitmap(seed, px), dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
    }
}

// ── Capa padrão: um planeta desenhado uma vez e guardado como imagem ────

private val artFills = listOf(Periwinkle, Yellow, Pink, Color(0xFF9ED8C6), Color(0xFFFDF0D5))
private val planets = object : LruCache<String, ImageBitmap>(12 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
}

fun planetBitmap(seed: String, px: Int): ImageBitmap {
    val h = seed.hashCode().absoluteValue
    val bg = h % artFills.size
    val ring = (bg + 1 + (h / 7) % (artFills.size - 1)) % artFills.size
    val tilt = -14f - (h / 31 % 4) * 5
    val key = "$bg-$ring-$tilt-$px"
    planets.get(key)?.let { return it }
    val bmp = ImageBitmap(px, px)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bmp), Size(px.toFloat(), px.toFloat())) {
        val m = size.minDimension
        val s = (m * 0.022f).coerceAtLeast(2f)
        drawRect(artFills[bg])
        planet(Offset(m * 0.5f, m * 0.54f), m * 0.23f, Color(0xFFFDF0D5), OnColor, artFills[ring], OnColor, s, tilt)
        star(Offset(m * 0.2f, m * 0.2f), m * 0.09f, Color(0xFFFFFBF1), OnColor, s * 0.7f)
        star(Offset(m * 0.83f, m * 0.83f), m * 0.065f, Color(0xFFFFFBF1), OnColor, s * 0.7f)
    }
    planets.put(key, bmp)
    return bmp
}

// ── Fundo do player: capa pequena já desfocada + cor dominante ──────────

data class CoverMood(val blurred: ImageBitmap?, val color: Color)

private val moods = LruCache<String, CoverMood>(20)

/**
 * O desfoque é feito uma vez numa miniatura e esticado. Custa quase nada para
 * desenhar e funciona em qualquer Android, ao contrário do blur em tempo real.
 */
@Composable
fun rememberCoverMood(url: String?, seed: String): CoverMood {
    val ctx = LocalContext.current
    val key = url ?: "seed:$seed"
    val state = produceState(moods.get(key) ?: CoverMood(null, Color(0xFF3A4A70)), key) {
        moods.get(key)?.let { value = it; return@produceState }
        value = withContext(Dispatchers.Default) {
            val loaded = if (url.isNullOrBlank()) null else runCatching {
                val r = ImageRequest.Builder(ctx).data(sizedCover(url, THUMB)).size(THUMB).allowHardware(false).build()
                (ctx.imageLoader.execute(r) as? SuccessResult)?.drawable?.toBitmap(48, 48, Bitmap.Config.ARGB_8888)
            }.getOrNull()
            val small = loaded ?: Bitmap.createScaledBitmap(planetBitmap(seed, 144).asAndroid(), 48, 48, true)
            val px = IntArray(48 * 48).also { small.getPixels(it, 0, 48, 0, 0, 48, 48) }
            val color = dominantColor(px)
            repeat(3) { boxBlur(px, 48, 48, 5) }
            CoverMood(Bitmap.createBitmap(px, 48, 48, Bitmap.Config.ARGB_8888).asImageBitmap(), Color(color))
        }.also { moods.put(key, it) }
    }
    return state.value
}

private fun ImageBitmap.asAndroid(): Bitmap = IntArray(width * height).let { readPixels(it); Bitmap.createBitmap(it, width, height, Bitmap.Config.ARGB_8888) }

/** Cor mais presente, com preferência pelas vivas. */
fun dominantColor(px: IntArray): Int {
    val weight = FloatArray(13)
    val r = FloatArray(13); val g = FloatArray(13); val b = FloatArray(13)
    val hsv = FloatArray(3)
    for (p in px) {
        val cr = p shr 16 and 255; val cg = p shr 8 and 255; val cb = p and 255
        val max = maxOf(cr, cg, cb) / 255f; val min = minOf(cr, cg, cb) / 255f
        val sat = if (max == 0f) 0f else (max - min) / max
        val bin = if (sat < 0.18f || max < 0.15f) 12 else {
            val d = max - min
            val h = when (max) { cr / 255f -> ((cg - cb) / 255f / d + 6) % 6; cg / 255f -> (cb - cr) / 255f / d + 2; else -> (cr - cg) / 255f / d + 4 }
            (h * 2).toInt().coerceIn(0, 11)
        }
        val w = if (bin == 12) 0.25f else sat * max + 0.1f
        weight[bin] += w; r[bin] += cr * w; g[bin] += cg * w; b[bin] += cb * w
    }
    val i = weight.indices.maxBy { weight[it] }
    if (weight[i] == 0f) return Color(0xFF3A4A70).toArgb()
    return (255 shl 24) or ((r[i] / weight[i]).toInt() shl 16) or ((g[i] / weight[i]).toInt() shl 8) or (b[i] / weight[i]).toInt()
}

fun boxBlur(px: IntArray, w: Int, h: Int, radius: Int) {
    val out = IntArray(px.size)
    fun pass(src: IntArray, dst: IntArray, len: Int, lines: Int, step: Int, line: Int) {
        for (l in 0 until lines) for (i in 0 until len) {
            var r = 0; var g = 0; var b = 0
            for (k in -radius..radius) {
                val p = src[l * line + (i + k).coerceIn(0, len - 1) * step]
                r += p shr 16 and 255; g += p shr 8 and 255; b += p and 255
            }
            val n = radius * 2 + 1
            dst[l * line + i * step] = (255 shl 24) or (r / n shl 16) or (g / n shl 8) or b / n
        }
    }
    pass(px, out, w, h, 1, w)
    pass(out, px, h, w, w, 1)
}
