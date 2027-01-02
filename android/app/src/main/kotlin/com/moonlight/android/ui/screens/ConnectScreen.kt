package com.moonlight.android.ui.screens

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.moonlight.android.data.TvRemote
import com.moonlight.android.data.TvSend
import com.moonlight.android.ui.components.*
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.Periwinkle
import kotlinx.coroutines.launch

private fun qr(text: String): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
    return Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888).apply {
        for (x in 0 until m.width) for (y in 0 until m.height) setPixel(x, y, if (m[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
    }
}

/** Na TV: o QR Code que transforma o celular em controle e teclado. */
@Composable
fun ConnectScreen() {
    val context = LocalContext.current
    val url by TvRemote.url.collectAsStateWithLifecycle()
    val paired by TvRemote.paired.collectAsStateWithLifecycle()
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(round) { TvRemote.start(context) }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 22.dp)) {
        Text("Usar o celular", style = MaterialTheme.typography.headlineLarge)
        Text("Para colar links de fontes, mandar suas playlists e controlar a TV.", style = MaterialTheme.typography.bodyLarge, color = LocalRetro.current.inkSoft)
        Spacer(Modifier.height(22.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(250.dp).background(Color.White, RoundedCornerShape(20.dp)).padding(18.dp), Alignment.Center) {
                val u = url
                if (u == null) Text("Sem rede. Confira o Wi-Fi da TV.", color = Color.Black, style = MaterialTheme.typography.titleMedium)
                else { val code = remember(u) { qr(u).asImageBitmap() }; Image(code, "QR Code de $u", Modifier.fillMaxSize(), filterQuality = FilterQuality.None) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (paired) "Celular conectado" else "Aponte a câmera do celular", style = MaterialTheme.typography.titleLarge)
                Text("Os dois precisam estar no mesmo Wi-Fi. Funciona enquanto o Moonlight estiver aberto na TV.", style = MaterialTheme.typography.bodyLarge)
                if (url == null) RetroButton("Tentar de novo", { round++ }, icon = Icons.Filled.Refresh)
                else RetroButton("Desconectar e trocar o código", { TvRemote.stop(); round++ }, icon = Icons.Filled.LinkOff, fill = Periwinkle)
            }
        }
    }
}

/** No celular: a página da TV pediu para trazer tudo. A pessoa confirma antes de sair qualquer coisa. */
@Composable
fun SendToTv() {
    val to by TvSend.target.collectAsStateWithLifecycle()
    val t = to ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(t) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) TvSend.target.value = null },
        title = { Text("Mandar tudo para a TV?") },
        text = { Text(if (busy) "Mandando..." else "Vão as fontes, playlists, favoritos e histórico. Contas e senhas ficam no celular.") },
        confirmButton = { RetroButton("Mandar", {
            busy = true
            scope.launch { val said = TvSend.everything(context.applicationContext, t); Toast.makeText(context, said, Toast.LENGTH_LONG).show(); TvSend.target.value = null }
        }, enabled = !busy) },
        dismissButton = { TextButton({ TvSend.target.value = null }, enabled = !busy) { Text("Agora não") } }
    )
}
