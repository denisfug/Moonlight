package com.moonlight.android.data

import android.media.audiofx.Equalizer

/**
 * Equalizador nativo do Android (`android.media.audiofx.Equalizer`) — API do
 * próprio sistema operacional, sem nenhuma dependência de terceiros ou de
 * licença. Referência de ideia: estudo do Mochy Music, que tem equalizador
 * com banco de dados AutoEq — aqui implementado apenas com o efeito nativo
 * do Android (sem o banco AutoEq, que fica fora de escopo por ora).
 *
 * Anexado ao `audioSessionId` do ExoPlayer — precisa ser recriado se esse
 * id mudar (ex: troca de dispositivo de saída de áudio).
 */
class EqualizerController(val sessionId: Int) {
    private val eq = Equalizer(0, sessionId)

    data class Band(val index: Int, val centerFreqHz: Int, val levelMb: Int)

    val numberOfBands: Int = eq.numberOfBands.toInt()
    val levelRangeMb: Pair<Int, Int> = eq.bandLevelRange.let { it[0].toInt() to it[1].toInt() }

    fun bands(): List<Band> = (0 until numberOfBands).map { i ->
        Band(
            index = i,
            centerFreqHz = eq.getCenterFreq(i.toShort()) / 1000,
            levelMb = eq.getBandLevel(i.toShort()).toInt()
        )
    }

    fun setBandLevel(index: Int, levelMb: Int) {
        eq.setBandLevel(index.toShort(), levelMb.toShort())
    }

    var enabled: Boolean
        get() = eq.enabled
        set(value) { eq.enabled = value }

    fun release() {
        runCatching { eq.release() }
    }
}
