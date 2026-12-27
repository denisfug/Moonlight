package com.moonlight.android.data

import android.content.Context
import android.media.audiofx.BassBoost
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.ln

/** Curvas prontas: ganho em dB por frequência, interpolado para as bandas do aparelho. */
enum class EqPreset(val label: String, val curve: List<Pair<Int, Float>>) {
    FLAT("Plano", listOf(60 to 0f, 14000 to 0f)),
    BASS("Grave", listOf(60 to 7f, 230 to 4f, 910 to 0f, 14000 to 0f)),
    TRAP("Trap", listOf(60 to 8f, 230 to 3f, 910 to -1f, 3600 to 2f, 14000 to 4f)),
    VOCAL("Voz", listOf(60 to -3f, 230 to 0f, 910 to 4f, 3600 to 4f, 14000 to 0f)),
    ROCK("Rock", listOf(60 to 5f, 230 to 2f, 910 to -2f, 3600 to 2f, 14000 to 5f)),
    ELECTRONIC("Eletrônica", listOf(60 to 6f, 230 to 1f, 910 to -1f, 3600 to 3f, 14000 to 5f)),
    ACOUSTIC("Acústico", listOf(60 to 2f, 230 to 2f, 910 to 1f, 3600 to 3f, 14000 to 2f));

    fun gainDbAt(freqHz: Int): Float = curveAt(curve, freqHz)
}

/** Ganho numa frequência, ligando os pontos da curva na escala do ouvido (logarítmica). */
fun curveAt(curve: List<Pair<Int, Float>>, freqHz: Int): Float {
    val f = freqHz.coerceAtLeast(1)
    if (f <= curve.first().first) return curve.first().second
    if (f >= curve.last().first) return curve.last().second
    val i = curve.indexOfLast { it.first <= f }
    val (f0, g0) = curve[i]
    val (f1, g1) = curve[i + 1]
    val t = (ln(f.toFloat()) - ln(f0.toFloat())) / (ln(f1.toFloat()) - ln(f0.toFloat()))
    return g0 + (g1 - g0) * t
}

data class AudioFxState(
    val available: Boolean = false,
    val enabled: Boolean = false,
    val bands: List<EqualizerController.Band> = emptyList(),
    val minMb: Int = -1500,
    val maxMb: Int = 1500,
    val bass: Int = 0,               // 0..1000
    val preset: EqPreset? = null,
    val low: Int = 0,                // graves, -10..10
    val high: Int = 0,               // agudos, -10..10
    /** Fone (ou alto-falante) que o ajuste automático usou. */
    val auto: String? = null
)

/** Quanto cada frequência sente os botões de grave e de agudo (0 a 1). */
fun lowShare(hz: Int): Float = 1f / (1f + Math.pow(hz / 250.0, 2.0).toFloat())
fun highShare(hz: Int): Float = 1f - 1f / (1f + Math.pow(hz / 3500.0, 2.0).toFloat())

/**
 * Equalizador + reforço de grave. Pertence ao serviço de reprodução, não à
 * tela: assim o ajuste vale desde a primeira música e continua valendo com o
 * app fechado (antes só passava a valer depois de abrir o painel do EQ).
 */
object AudioFx {
    private val kEnabled = booleanPreferencesKey("eq_enabled")
    private val kLevels = stringPreferencesKey("eq_levels")
    private val kBass = intPreferencesKey("eq_bass")
    private val kPreset = stringPreferencesKey("eq_preset")
    private val kLow = intPreferencesKey("eq_low")
    private val kHigh = intPreferencesKey("eq_high")
    private val kAuto = stringPreferencesKey("eq_auto")
    /** A curva sem os botões de grave e agudo, por banda, em centésimos de dB. */
    private val base = HashMap<Int, Int>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var ctx: Context? = null
    private var eq: EqualizerController? = null
    private var bassBoost: BassBoost? = null

    private val _state = MutableStateFlow(AudioFxState())
    val state: StateFlow<AudioFxState> = _state

    fun attach(context: Context, sessionId: Int) {
        if (sessionId <= 0 || eq?.sessionId == sessionId) return
        release()
        ctx = context.applicationContext
        scope.launch {
            val p = context.applicationContext.moonlightSettingsDataStore.data.first()
            val e = runCatching { EqualizerController(sessionId) }.getOrNull() ?: return@launch
            eq = e
            bassBoost = runCatching { BassBoost(0, sessionId) }.getOrNull()
            p[kLevels].orEmpty().split(",").forEach { entry ->
                val (i, l) = entry.split(":").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 } ?: return@forEach
                runCatching { e.setBandLevel(i, l) }
            }
            val on = p[kEnabled] ?: false
            val bass = p[kBass] ?: 0
            apply(on, bass)
            _state.value = AudioFxState(
                available = true, enabled = on, bands = e.bands(),
                minMb = e.levelRangeMb.first, maxMb = e.levelRangeMb.second, bass = bass,
                preset = EqPreset.entries.firstOrNull { it.name == p[kPreset] },
                low = p[kLow] ?: 0, high = p[kHigh] ?: 0, auto = p[kAuto]?.ifBlank { null }
            )
            base.clear(); e.bands().forEach { base[it.index] = it.levelMb - tone(it.centerFreqHz) }
        }
    }

    private fun apply(on: Boolean, bass: Int) {
        runCatching { eq?.enabled = on }
        runCatching {
            bassBoost?.setStrength(bass.toShort())
            bassBoost?.enabled = on && bass > 0
        }
    }

    fun setEnabled(on: Boolean) {
        apply(on, _state.value.bass)
        _state.value = _state.value.copy(enabled = on)
        save()
    }

    /** 10 no botão = 9 dB naquela ponta. */
    private fun tone(hz: Int): Int = _state.value.let { ((it.low * lowShare(hz) + it.high * highShare(hz)) * 90).toInt() }

    private fun rebuild() {
        val e = eq ?: return
        val st = _state.value
        st.bands.forEach { b -> runCatching { e.setBandLevel(b.index, ((base[b.index] ?: 0) + tone(b.centerFreqHz)).coerceIn(st.minMb, st.maxMb)) } }
        apply(true, st.bass)
        _state.value = _state.value.copy(enabled = true, bands = e.bands())
        save()
    }

    fun setBand(index: Int, levelMb: Int) {
        val b = _state.value.bands.firstOrNull { it.index == index } ?: return
        base[index] = levelMb - tone(b.centerFreqHz)
        _state.value = _state.value.copy(preset = null)
        rebuild()
    }

    fun setTone(low: Int = _state.value.low, high: Int = _state.value.high) {
        _state.value = _state.value.copy(low = low.coerceIn(-10, 10), high = high.coerceIn(-10, 10))
        rebuild()
    }

    /** Aplica a correção de um fone. A média vira zero para não mudar o volume da música. */
    fun applyAuto(name: String, curve: List<Pair<Int, Float>>) {
        val st = _state.value
        if (st.bands.isEmpty()) return
        val gains = st.bands.associate { it.index to curveAt(curve, it.centerFreqHz) }
        val mean = gains.values.average().toFloat()
        gains.forEach { (i, g) -> base[i] = ((g - mean) * 100).toInt() }
        _state.value = st.copy(preset = null, auto = name, low = 0, high = 0)
        rebuild()
    }

    fun setBass(strength: Int) {
        val s = strength.coerceIn(0, 1000)
        _state.value = _state.value.copy(bass = s)
        apply(_state.value.enabled, s)
        save()
    }

    fun applyPreset(p: EqPreset) {
        val st = _state.value
        st.bands.forEach { b -> base[b.index] = (p.gainDbAt(b.centerFreqHz) * 100).toInt() }
        _state.value = st.copy(preset = p, auto = null)
        rebuild()
    }

    private fun save() {
        val c = ctx ?: return
        val s = _state.value
        scope.launch {
            c.moonlightSettingsDataStore.edit {
                it[kEnabled] = s.enabled
                it[kBass] = s.bass
                it[kPreset] = s.preset?.name ?: ""
                it[kLow] = s.low; it[kHigh] = s.high; it[kAuto] = s.auto.orEmpty()
                it[kLevels] = s.bands.joinToString(",") { b -> "${b.index}:${b.levelMb}" }
            }
        }
    }

    fun release() {
        eq?.release(); eq = null
        runCatching { bassBoost?.release() }; bassBoost = null
        _state.value = AudioFxState()
    }
}
