package com.moonlight.android.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moonlight.android.data.AppUpdate
import com.moonlight.android.data.UpdateState
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.Yellow

/** Aviso de versão nova ao abrir. "Depois" não pergunta de novo sobre a mesma versão. */
@Composable
fun UpdatePrompt() {
    val context = LocalContext.current
    val store = remember { context.getSharedPreferences("updates", 0) }
    val state by AppUpdate.state.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { if (AppUpdate.state.value == UpdateState.Idle) AppUpdate.check(context, quiet = true) }
    val slow = state is UpdateState.Slow
    val r = (state as? UpdateState.Available)?.release ?: (state as? UpdateState.Slow)?.release ?: return
    val key = if (slow) "slow-${r.version}" else r.version
    if (!open || (slow && LocalTv.current) || store.getString("skipped", "") == key) return
    AlertDialog(
        onDismissRequest = { open = false },
        icon = { Icon(Icons.Filled.SystemUpdate, null) },
        title = { Text(if (slow) "Deixar o app mais rápido?" else "Versão ${r.version} disponível") },
        text = { if (slow) Text("Este celular instalou o Moonlight sem otimizar. Reinstalando por aqui, trocar de aba e rolar as listas fica bem mais leve. Suas músicas e contas continuam.")
            else if (r.notes.isNotBlank()) Text(plainNotes(r.notes), maxLines = 10) },
        confirmButton = { RetroButton(if (slow) "Otimizar" else "Atualizar", { open = false; AppUpdate.download(context, r) }) },
        dismissButton = { TextButton({ store.edit().putString("skipped", key).apply(); open = false }) { Text("Depois") } }
    )
}

internal fun plainNotes(md: String) = md.replace(Regex("[*#`]"), "").replace(Regex("(?m)^- "), "• ").trim()

/** Linha da aba Conta: versão, busca, download e instalação. */
@Composable
fun UpdateRow() {
    val context = LocalContext.current
    val state by AppUpdate.state.collectAsStateWithLifecycle()
    val mine = remember { AppUpdate.current(context) }
    val s = state
    val hint = when (s) {
        UpdateState.Idle -> "Versão $mine. Toque para procurar atualização"
        UpdateState.Checking -> "Procurando..."
        UpdateState.Latest -> "Versão $mine. É a mais nova"
        is UpdateState.Available -> "Versão ${s.release.version} disponível. Toque para baixar"
        is UpdateState.Downloading -> "Baixando ${(s.progress * 100).toInt()}%"
        is UpdateState.Slow -> "Versão $mine. Toque para deixar o app mais rápido"
        is UpdateState.Ready -> "Baixada. Toque para instalar"
        is UpdateState.Failed -> s.message
    }
    RetroCard(Modifier.fillMaxWidth(), lift = 3.dp, onClick = {
        when (s) {
            is UpdateState.Available -> AppUpdate.download(context, s.release)
            is UpdateState.Slow -> AppUpdate.download(context, s.release)
            is UpdateState.Ready -> AppUpdate.install(context, s.release, s.file, s.profile)
            is UpdateState.Failed -> s.release?.let { AppUpdate.download(context, it) } ?: AppUpdate.check(context)
            else -> AppUpdate.check(context)
        }
    }) {
        Column {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconDot(Icons.Filled.SystemUpdate, Yellow, 44.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Atualizar o Moonlight", style = MaterialTheme.typography.titleMedium)
                    Text(hint, style = MaterialTheme.typography.bodySmall, color = LocalRetro.current.inkSoft)
                }
            }
            if (s is UpdateState.Downloading) LinearProgressIndicator(progress = s.progress, modifier = Modifier.fillMaxWidth())
        }
    }
}
