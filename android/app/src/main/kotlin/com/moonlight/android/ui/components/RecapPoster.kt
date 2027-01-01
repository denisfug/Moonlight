package com.moonlight.android.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.moonlight.android.R
import com.moonlight.android.data.TopArtist
import com.moonlight.android.data.TopSong
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Pink
import com.moonlight.android.ui.theme.Yellow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.random.Random

/** A imagem da retrospectiva, no formato dos stories: a capa da música do ano dentro da lua. */
object RecapPoster {
    private const val W = 1080
    private const val H = 1920

    suspend fun draw(c: Context, year: String, time: String, artists: List<TopArtist>, songs: List<TopSong>): Bitmap = withContext(Dispatchers.Default) {
        val cover = songs.firstOrNull()?.cover?.takeIf { it.isNotBlank() }?.let { url ->
            val r = c.imageLoader.execute(ImageRequest.Builder(c).data(sizedCover(url, LARGE)).size(LARGE).allowHardware(false).build())
            (r as? SuccessResult)?.drawable?.toBitmap(config = Bitmap.Config.ARGB_8888)
        }
        val slab = ResourcesCompat.getFont(c, R.font.alfa_slab_one)!!
        val bold = ResourcesCompat.getFont(c, R.font.outfit_bold)!!
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val g = Canvas(out)
        val cream = 0xFFFDF0D5.toInt()
        g.drawColor(0xFF14284B.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val rnd = Random(7)
        p.color = cream
        repeat(70) { p.alpha = 60 + rnd.nextInt(150); g.drawCircle(rnd.nextInt(W).toFloat(), rnd.nextInt(1120).toFloat(), 2f + rnd.nextInt(4), p) }
        p.alpha = 255
        val x = W / 2f; val y = 560f
        p.color = Yellow.toArgb(); g.drawCircle(x, y, 372f, p)
        if (cover != null) {
            // Corta quadrado pelo meio, seja qual for a proporção da capa.
            val side = minOf(cover.width, cover.height); val k = 680f / side
            p.shader = BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setTranslate(-cover.width / 2f, -cover.height / 2f); postScale(k, k); postTranslate(x, y) }) }
            g.drawCircle(x, y, 340f, p); p.shader = null
        } else { p.color = Pink.toArgb(); listOf(-120f to -90f, 110f to -140f, 60f to 110f, -150f to 130f).forEachIndexed { i, (a, b) -> g.drawCircle(x + a, y + b, 46f + i * 16, p) } }

        fun text(s: String, at: Float, base: Float, size: Float, face: Typeface, ink: Int, max: Float, center: Boolean = false) {
            val t = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = size; color = ink }
            val cut = TextUtils.ellipsize(s, t, max, TextUtils.TruncateAt.END).toString()
            g.drawText(cut, if (center) at - t.measureText(cut) / 2 else at, base, t)
        }
        text("Meu $year em música", x, 138f, 68f, slab, cream, 960f, true)
        text(time, x, 1080f, 84f, slab, Yellow.toArgb(), 960f, true)
        fun column(title: String, left: Float, ink: Int, list: List<String>) {
            text(title, left, 1210f, 46f, slab, ink, 440f)
            list.take(5).forEachIndexed { i, s -> val b = 1290f + i * 84; text("${i + 1}", left, b, 40f, slab, ink, 60f); text(s, left + 58, b, 40f, bold, cream, 372f) }
        }
        column("Artistas", 84f, Pink.toArgb(), artists.map { it.artist })
        column("Músicas", 568f, Periwinkle.toArgb(), songs.map { it.title })
        text("Moonlight", x, 1822f, 54f, slab, cream, 800f, true)
        out
    }

    suspend fun share(c: Context, b: Bitmap, year: String) {
        val uri = withContext(Dispatchers.IO) {
            val f = File(File(c.cacheDir, "recap").apply { mkdirs() }, "moonlight-$year.png")
            f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            FileProvider.getUriForFile(c, c.packageName + ".imagens", f)
        }
        val i = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = android.content.ClipData.newRawUri(null, uri)
        c.startActivity(Intent.createChooser(i, null))
    }
}
