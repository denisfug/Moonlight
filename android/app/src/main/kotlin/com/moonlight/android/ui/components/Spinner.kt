package com.moonlight.android.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Carregando. Na TV não há animação, e o círculo parado vira só um ponto: lá aparece uma ampulheta. */
@Composable
fun Spinner(modifier: Modifier = Modifier, color: Color = ProgressIndicatorDefaults.circularColor, strokeWidth: Dp = ProgressIndicatorDefaults.CircularStrokeWidth) {
    if (LocalTv.current) Icon(Icons.Filled.HourglassTop, "Carregando", modifier.size(40.dp), tint = color)
    else CircularProgressIndicator(modifier, color = color, strokeWidth = strokeWidth)
}
