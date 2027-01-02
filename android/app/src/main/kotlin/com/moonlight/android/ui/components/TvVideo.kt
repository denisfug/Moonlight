package com.moonlight.android.ui.components

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/**
 * Na TV, vídeo só pelo decodificador do chip: por software a imagem engasga e o
 * processador não sobra para mais nada. Aparelho sem nenhum (simulador) usa o que tem.
 */
@OptIn(UnstableApi::class)
fun videoRenderers(context: Context): DefaultRenderersFactory {
    val all = MediaCodecSelector.DEFAULT
    if (!context.isTv()) return DefaultRenderersFactory(context)
    val chip = all.getDecoderInfos(MimeTypes.VIDEO_H264, false, false).any { !it.softwareOnly }
    return DefaultRenderersFactory(context).setMediaCodecSelector { mime, secure, tunneling ->
        val found = all.getDecoderInfos(mime, secure, tunneling)
        if (chip && MimeTypes.isVideo(mime)) found.filter { !it.softwareOnly } else found
    }
}
