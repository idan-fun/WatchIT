package com.epgtoday.tv.ui

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Adaptive layout descriptor enabling a single universal APK to render a 10-foot D-pad
 * Google TV experience on television devices and a touch-first responsive UI on Android phones & tablets.
 */
@Immutable
data class AdaptiveLayoutInfo(
    val isTv: Boolean,
    val isCompactPhone: Boolean,
    val gridColumns: Int,
    val horizontalPadding: Dp,
    val shelfCardWidth: Dp
)

val LocalAdaptiveLayout = staticCompositionLocalOf {
    AdaptiveLayoutInfo(
        isTv = true,
        isCompactPhone = false,
        gridColumns = 3,
        horizontalPadding = 28.dp,
        shelfCardWidth = 280.dp
    )
}

@Composable
fun rememberAdaptiveLayoutInfo(): AdaptiveLayoutInfo {
    val config = LocalConfiguration.current
    val isTv = (config.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
    val widthDp = config.screenWidthDp
    val isCompactPhone = !isTv && widthDp < 600
    val gridColumns = when {
        isTv -> 3
        widthDp < 560 -> 1
        widthDp < 860 -> 2
        else -> 3
    }
    val horizontalPadding = if (isCompactPhone) 16.dp else 28.dp
    val shelfCardWidth = if (isCompactPhone) 244.dp else 280.dp

    return AdaptiveLayoutInfo(
        isTv = isTv,
        isCompactPhone = isCompactPhone,
        gridColumns = gridColumns,
        horizontalPadding = horizontalPadding,
        shelfCardWidth = shelfCardWidth
    )
}
