package com.moonlight.android.ui.components

import android.graphics.Outline
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp

/**
 * Vidro líquido. A tela é gravada uma vez num RenderNode; a barra redesenha só o
 * pedaço atrás dela por um shader que funciona como lente: no meio quase não
 * mexe, perto da borda puxa a imagem para dentro, com um fio de cor e um brilho.
 * Sem a lente (Android 12 ou barra "Desfocada"), o mesmo pedaço só é borrado.
 */
@Stable
@RequiresApi(31)
class GlassSource {
    internal val node = RenderNode("tela")
    internal var origin by mutableStateOf(Offset.Zero)
}

/** Grava o conteúdo e o desenha normalmente. */
@RequiresApi(31)
fun Modifier.glassSource(s: GlassSource): Modifier = this
    .onGloballyPositioned { s.origin = it.positionInRoot() }
    .drawWithContent {
        val w = size.width.toInt(); val h = size.height.toInt()
        s.node.setPosition(0, 0, w, h)
        val rec = s.node.beginRecording(w, h)
        try {
            val content = this
            draw(this, layoutDirection, Canvas(rec), size) { content.drawContent() }
        } finally { s.node.endRecording() }
        drawIntoCanvas { it.nativeCanvas.drawRenderNode(s.node) }
    }

@RequiresApi(31)
fun Modifier.glass(s: GlassSource, corner: Dp, tint: Color, liquid: Boolean): Modifier = composed {
    val lens = remember(liquid) { if (liquid && android.os.Build.VERSION.SDK_INT >= 33) RuntimeShader(LENS) else null }
    val node = remember(liquid) { RenderNode("vidro") }
    val at = remember { mutableStateOf(Offset.Zero) }
    val outline = remember { Outline() }
    // Montar o efeito custa memória da placa de vídeo: um por tamanho, nunca um por quadro.
    val made = remember(liquid) { floatArrayOf(0f, 0f) }
    onGloballyPositioned { at.value = it.positionInRoot() }.drawWithContent {
        val w = size.width.toInt(); val h = size.height.toInt()
        if (w > 0 && h > 0) {
            val r = corner.toPx()
            val d = at.value - s.origin
            if (made[0] != size.width || made[1] != size.height) {
                made[0] = size.width; made[1] = size.height
                node.setPosition(0, 0, w, h)
                outline.setRoundRect(0, 0, w, h, r)
                node.setOutline(outline)
                node.clipToOutline = true
                val soft = density * if (lens != null) 2.5f else 18f
                val blur = RenderEffect.createBlurEffect(soft, soft, Shader.TileMode.CLAMP)
                node.setRenderEffect(if (lens != null && android.os.Build.VERSION.SDK_INT >= 33) {
                    lens.setFloatUniform("size", size.width, size.height)
                    lens.setFloatUniform("corner", r)
                    lens.setFloatUniform("rim", r * 0.95f)
                    lens.setFloatUniform("pull", r * 1.15f)
                    RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(lens, "content"), blur)
                } else blur)
            }
            val rec = node.beginRecording(w, h)
            try { rec.translate(-d.x, -d.y); rec.drawRenderNode(s.node) } finally { node.endRecording() }
            drawIntoCanvas { it.nativeCanvas.drawRenderNode(node) }
            drawRect(tint)
        }
        drawContent()
    }
}

private const val LENS = """
uniform shader content;
uniform float2 size;
uniform float corner;
uniform float rim;
uniform float pull;

float inside(float2 p) {
    float2 q = abs(p) - size * 0.5 + corner;
    return corner - length(max(q, 0.0)) - min(max(q.x, q.y), 0.0);
}

half4 main(float2 at) {
    float2 p = at - size * 0.5;
    float d = inside(p);
    if (d < 0.0) return half4(0.0);
    float t = 1.0 - clamp(d / rim, 0.0, 1.0);
    float bend = 1.0 - sqrt(max(0.0, 1.0 - t * t));
    float2 slope = float2(inside(p + float2(1.0, 0.0)) - inside(p - float2(1.0, 0.0)),
                          inside(p + float2(0.0, 1.0)) - inside(p - float2(0.0, 1.0)));
    float2 n = slope / max(length(slope), 0.001);
    float2 o = n * bend * pull;
    half3 c = half3(content.eval(clamp(at + o * 1.12, float2(0.5), size - 0.5)).r,
                    content.eval(clamp(at + o, float2(0.5), size - 0.5)).g,
                    content.eval(clamp(at + o * 0.88, float2(0.5), size - 0.5)).b);
    half grey = dot(c, half3(0.3, 0.59, 0.11));
    c = clamp(mix(half3(grey), c, 1.4), 0.0, 1.0);
    float edge = smoothstep(rim * 0.12, 0.0, d);
    float light = pow(abs(dot(n, float2(0.51, 0.86))), 1.5);
    c = mix(c, half3(1.0), half(edge * (0.25 + 0.65 * light)));
    return half4(c, 1.0);
}
"""
