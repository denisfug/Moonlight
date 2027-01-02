package com.moonlight.android.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * O mesmo app numa televisão. Atividade separada porque, no manifesto, ela desenha os
 * menus por software: o driver de vídeo de TVs baratas (Mali na TCL G07) trava o
 * aparelho inteiro com OpenGL/Vulkan. O vídeo vai do decodificador direto para a tela.
 */
class TvActivity : MainActivity() {
    /** TV não tem login do Google nem seletor de arquivos: avisa em vez de fechar o app. */
    @Deprecated("usado por dentro pelo ActivityResult")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        try { super.startActivityForResult(intent, requestCode, options) }
        catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Esta TV não tem o app que faz isso. Use o celular.", Toast.LENGTH_LONG).show()
            window.decorView.post { activityResultRegistry.dispatchResult(requestCode, Activity.RESULT_CANCELED, null) }
        }
    }
}
