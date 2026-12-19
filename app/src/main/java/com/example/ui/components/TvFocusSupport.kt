package com.example.ui.components

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ServyAmber

/**
 * Returns true when running on Android TV / Google TV Leanback UI mode.
 */
fun isRunningOnTv(context: Context): Boolean {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager ?: return false
    return uiModeManager.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
}

/**
 * Adds crisp D-pad / TV remote focus styling (subtle elevation scale + high-contrast amber ring)
 * without interfering with normal touch interactions on phones and tablets.
 */
fun Modifier.servyTvFocus(
    shape: Shape = RoundedCornerShape(14.dp),
    borderWidth: Dp = 2.5.dp,
    focusedBorderColor: Color = ServyAmber,
    addFocusable: Boolean = false,
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.02f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "tv_focus_scale",
    )
    val ringColor by animateColorAsState(
        targetValue = if (focused) focusedBorderColor else Color.Transparent,
        animationSpec = tween(durationMillis = 120),
        label = "tv_focus_ring",
    )
    val fallbackOutline = if (focused) focusedBorderColor else MaterialTheme.colorScheme.outline.copy(alpha = 0f)
    val effectiveColor = if (focusedBorderColor == ServyAmber) ringColor else fallbackOutline

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .border(
            width = if (focused) borderWidth else 0.dp,
            color = effectiveColor,
            shape = shape,
        )
        .onFocusChanged { state -> focused = state.isFocused || state.hasFocus }
        .then(if (addFocusable) Modifier.focusable() else Modifier)
}
