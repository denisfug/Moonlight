package com.moonlight.android.ui.components

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.OnColor
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Pink

/** Arrastar a música: para a direita entra na fila, para a esquerda sai (onde faz sentido tirar). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeTrack(onQueue: () -> Unit, modifier: Modifier = Modifier, onRemove: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val queue by rememberUpdatedState(onQueue)
    val remove by rememberUpdatedState(onRemove)
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var last by remember { mutableLongStateOf(0L) }
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = {
            val now = SystemClock.elapsedRealtime()
            when {
                it == SwipeToDismissBoxValue.Settled -> true
                now - last < 600 -> false
                it == SwipeToDismissBoxValue.StartToEnd -> {
                    last = now; haptic.performHapticFeedback(HapticFeedbackType.LongPress); queue()
                    android.widget.Toast.makeText(context, "Entrou na fila", android.widget.Toast.LENGTH_SHORT).show()
                    false      // volta para o lugar
                }
                else -> { last = now; haptic.performHapticFeedback(HapticFeedbackType.LongPress); remove?.invoke(); remove != null }
            }
        },
        positionalThreshold = { it * 0.35f }
    )
    SwipeToDismissBox(
        state, modifier = modifier, enableDismissFromEndToStart = onRemove != null,
        backgroundContent = {
            val toQueue = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            if (state.dismissDirection != SwipeToDismissBoxValue.Settled) Row(
                Modifier.fillMaxSize().padding(2.dp).clip(RoundedCornerShape(18.dp)).background(if (toQueue) Periwinkle else Pink)
                    .border(2.dp, LocalRetro.current.ink, RoundedCornerShape(18.dp)).padding(horizontal = 20.dp),
                Arrangement.spacedBy(8.dp, if (toQueue) Alignment.Start else Alignment.End), Alignment.CenterVertically
            ) {
                Icon(if (toQueue) Icons.Filled.QueueMusic else Icons.Filled.Delete, null, tint = OnColor)
                Text(if (toQueue) "Pôr na fila" else "Tirar", style = MaterialTheme.typography.titleSmall, color = OnColor)
            }
        }
    ) { content() }
}
