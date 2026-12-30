package com.moonlight.android.ui.components

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.moonlight.android.data.Falls
import com.moonlight.android.ui.theme.Periwinkle
import kotlinx.coroutines.delay

/**
 * Abre sozinho na volta depois de uma queda, com o motivo à vista: serve um print. Nada é
 * enviado sem a pessoa mandar.
 */
@Composable
fun FallNotice() {
    val context = LocalContext.current
    val clip = LocalClipboardManager.current
    var report by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(2500); report = Falls.last(context) }   // o Android demora um instante para contar o motivo
    val text = report ?: return
    fun close() { Falls.clear(context); report = null }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text("O app fechou sozinho") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Mande este motivo para o conserto: copie, compartilhe ou tire um print.")
                SelectionContainer {
                    Text(Falls.short(text), Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
                RetroButton(if (copied) "Copiado" else "Copiar tudo", { clip.setText(AnnotatedString(text)); copied = true }, Modifier.fillMaxWidth(), Icons.Filled.ContentCopy)
                RetroButton("Compartilhar", {
                    runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) }
                }, Modifier.fillMaxWidth(), Icons.Filled.Share, Periwinkle)
            }
        },
        confirmButton = { TextButton(::close) { Text("Fechar") } }
    )
}
