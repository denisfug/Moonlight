package com.moonlight.android.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.moonlight.android.data.AudioFx
import com.moonlight.android.data.EqPreset
import com.moonlight.android.data.EqualizerController
import com.moonlight.android.data.Headphones
import com.moonlight.android.ui.components.*
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.OnColor
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Pink
import com.moonlight.android.ui.theme.Yellow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Som em três níveis: automático, grave e agudo, e o ajuste fino para quem quiser. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundScreen(navController: NavController) {
    playbackViewModel()   // garante o serviço de áudio ligado, que é o dono do equalizador
    val prefs = prefsViewModel()
    val mix by prefs.autoMix.collectAsStateWithLifecycle()
    val fx by AudioFx.state.collectAsStateWithLifecycle()
    Page("Som", navController) {
        if (!fx.available) Panel("Equalizador", "Toque uma música e volte aqui para ajustar o som.") {}
        else {
            AutoPanel(fx.auto.takeIf { fx.enabled })
            Panel("Grave e agudo", "No meio fica o som original.") {
                Tone("Grave", "a batida e o baixo", fx.low) { AudioFx.setTone(low = it) }
                Tone("Agudo", "o brilho, os pratos e o S da voz", fx.high) { AudioFx.setTone(high = it) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EqPreset.entries.forEach { p -> Choice(if (p == EqPreset.FLAT) "Original" else p.label, fx.enabled && fx.preset == p) { AudioFx.setTone(0, 0); AudioFx.applyPreset(p) } }
                }
            }
            var wave by rememberSaveable { mutableStateOf(true) }
            Panel("Ajuste fino", "Arraste os pontos para cima ou para baixo.") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Choice("Onda", wave, Modifier.weight(1f)) { wave = true }
                    Choice("Barras", !wave, Modifier.weight(1f)) { wave = false }
                }
                EqPlot(fx.bands, fx.minMb, fx.maxMb, wave)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (fx.enabled) "Equalizador ligado" else "Equalizador desligado", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(fx.enabled, { AudioFx.setEnabled(it) })
                }
            }
        }
        Panel("Transição automática", "No fim, a música abaixa até sumir. Aí a próxima começa e sobe.") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (mix) "Ligada" else "Desligada", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Switch(mix, { prefs.setAutoMix(it) })
            }
        }
    }
}

/** Descobre o fone ligado e corrige o som dele; se não reconhecer, pergunta qual é. */
@Composable
private fun AutoPanel(active: String?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    var list by remember { mutableStateOf<List<Headphones.Model>>(emptyList()) }
    val out = remember(active, busy) { Headphones.current(context) }

    fun use(m: Headphones.Model) = scope.launch {
        busy = true
        runCatching { AudioFx.applyAuto(m.name, Headphones.curve(m)) }.onSuccess { note = null; choosing = false }.onFailure { note = "Não consegui buscar o ajuste. Confira a internet." }
        busy = false
    }
    fun auto() = scope.launch {
        busy = true; note = null
        val now = Headphones.current(context)
        if (list.isEmpty() && now.kind != Headphones.Kind.SPEAKER) list = runCatching { Headphones.all(context) }.getOrDefault(emptyList())
        val m = if (now.kind == Headphones.Kind.BLUETOOTH) Headphones.match(list, now.name) else null
        if (m != null) use(m)
        else {
            AudioFx.applyAuto(now.name, Headphones.generic(now.kind)); busy = false
            if (now.kind != Headphones.Kind.SPEAKER) { choosing = true; note = "Pus um ajuste leve. Diga qual é o fone para ficar certinho." }
        }
    }
    Panel("Automático", "Ligado agora: ${out.name}") {
        if (active != null) Text("Ajustado para $active", style = MaterialTheme.typography.titleMedium)
        RetroButton(if (busy) "Ajustando..." else if (active != null) "Ajustar de novo" else "Ajustar para mim", { auto() }, Modifier.fillMaxWidth(), Icons.Filled.AutoAwesome, enabled = !busy)
        note?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (!choosing) TextButton({ choosing = true }) { Text("Escolher meu fone na lista") }
        else {
            LaunchedEffect(Unit) { if (list.isEmpty()) list = runCatching { Headphones.all(context) }.getOrElse { note = "Sem internet para abrir a lista de fones."; emptyList() } }
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Marca e modelo do fone") }, singleLine = true)
            val found = remember(query, list) { Headphones.search(list, query) }
            if (query.length > 2 && list.isNotEmpty() && found.isEmpty()) Text("Esse modelo não está na lista. Use os botões de grave e agudo.", style = MaterialTheme.typography.bodyMedium)
            found.forEach { m -> Text(m.name, Modifier.fillMaxWidth().clickable(enabled = !busy) { use(m) }.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

@Composable
private fun Tone(name: String, what: String, value: Int, onChange: (Int) -> Unit) {
    val r = LocalRetro.current
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(what, style = MaterialTheme.typography.bodySmall, color = r.inkSoft)
            }
            Text(if (value == 0) "Original" else if (value > 0) "+$value" else "$value", style = MaterialTheme.typography.titleMedium)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ onChange(value - 1) }) { Icon(Icons.Filled.Remove, "Menos $name") }
            Slider(value.toFloat(), { onChange(it.roundToInt()) }, Modifier.weight(1f), valueRange = -10f..10f,
                colors = SliderDefaults.colors(thumbColor = r.ink, activeTrackColor = r.ink, inactiveTrackColor = r.ink.copy(alpha = 0.2f)))
            IconButton({ onChange(value + 1) }) { Icon(Icons.Filled.Add, "Mais $name") }
        }
    }
}

/** A curva do equalizador, em onda ou em barras. Arrastar perto de um ponto move só ele. */
@Composable
private fun EqPlot(bands: List<EqualizerController.Band>, minMb: Int, maxMb: Int, wave: Boolean) {
    if (bands.isEmpty()) return
    val r = LocalRetro.current
    val latest by rememberUpdatedState(bands)
    val top = minOf(maxMb, 1200).toFloat()
    Column {
        Canvas(Modifier.fillMaxWidth().height(190.dp).pointerInput(top) {
            var hold = 0
            fun set(p: Offset) { AudioFx.setBand(latest[hold].index, ((0.5f - p.y / size.height) * 2 * top).roundToInt().coerceIn(-top.toInt(), top.toInt())) }
            detectDragGestures(onDragStart = { p -> hold = (p.x / size.width * latest.size).toInt().coerceIn(latest.indices); set(p) }) { c, _ -> c.consume(); set(c.position) }
        }) {
            val n = bands.size
            val pts = bands.mapIndexed { i, b -> Offset(size.width * (i + 0.5f) / n, size.height * (0.5f - (b.levelMb / top).coerceIn(-1f, 1f) * 0.46f)) }
            val mid = size.height / 2
            drawLine(r.ink.copy(alpha = 0.25f), Offset(0f, mid), Offset(size.width, mid), 2.dp.toPx())
            if (wave) {
                val line = Path().apply {
                    moveTo(0f, pts.first().y); lineTo(pts.first().x, pts.first().y)
                    pts.zipWithNext { a, b -> val m = (a.x + b.x) / 2; cubicTo(m, a.y, m, b.y, b.x, b.y) }
                    lineTo(size.width, pts.last().y)
                }
                drawPath(Path().apply { addPath(line); lineTo(size.width, mid); lineTo(0f, mid); close() }, Periwinkle.copy(alpha = 0.7f))
                drawPath(line, r.ink, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            } else pts.forEachIndexed { i, p ->
                val w = size.width / n * 0.5f
                val h = abs(p.y - mid).coerceAtLeast(3.dp.toPx())
                drawRoundRect(listOf(Yellow, Pink, Periwinkle)[i % 3], Offset(p.x - w / 2, minOf(p.y, mid)), Size(w, h), CornerRadius(8.dp.toPx()))
                drawRoundRect(r.ink, Offset(p.x - w / 2, minOf(p.y, mid)), Size(w, h), CornerRadius(8.dp.toPx()), style = Stroke(2.dp.toPx()))
            }
            pts.forEach { drawCircle(Yellow, 10.dp.toPx(), it); drawCircle(OnColor, 10.dp.toPx(), it, style = Stroke(2.dp.toPx())) }
        }
        Row(Modifier.fillMaxWidth()) {
            bands.forEach { b ->
                Text(when { b.centerFreqHz < 150 -> "Grave"; b.centerFreqHz < 600 -> "Corpo"; b.centerFreqHz < 2000 -> "Voz"; b.centerFreqHz < 7000 -> "Clareza"; else -> "Agudo" },
                    Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1)
            }
        }
    }
}
