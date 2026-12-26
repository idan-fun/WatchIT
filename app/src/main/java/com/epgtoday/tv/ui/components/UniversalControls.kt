package com.epgtoday.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.epgtoday.tv.ui.theme.TvPalette

/**
 * Universal clickable surface that works identically with finger taps on Android phones/tablets
 * AND D-pad navigation / Enter / Center clicks on Google TV & Android TV.
 *
 * Unlike `androidx.tv.material3.Surface`, which uses `tvClickable` (ignoring touch input),
 * standard Compose Material3 `Surface(onClick = ...)` delegates to Foundation `clickable`,
 * handling both pointer touch and D-pad keys while rendering crisp focus borders & scale on TV.
 */
@Composable
fun UniversalClickableSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(14.dp),
    containerColor: Color = TvPalette.Surface,
    focusedContainerColor: Color = TvPalette.SurfaceElevated,
    contentColor: Color = TvPalette.TextPrimary,
    focusedContentColor: Color = TvPalette.TextPrimary,
    borderColor: Color = TvPalette.BorderSubtle,
    focusedBorderColor: Color = TvPalette.Accent,
    borderWidth: Dp = 1.dp,
    focusedBorderWidth: Dp = 2.5.dp,
    focusedScale: Float = 1.03f,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isFocused) focusedScale else 1f,
        label = "universalFocusScale"
    )

    Surface(
        onClick = onClick,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        enabled = enabled,
        shape = shape,
        color = if (isFocused) focusedContainerColor else containerColor,
        contentColor = if (isFocused) focusedContentColor else contentColor,
        border = BorderStroke(
            width = if (isFocused) focusedBorderWidth else borderWidth,
            color = if (isFocused) focusedBorderColor else borderColor
        ),
        interactionSource = interactionSource,
        content = content
    )
}

@Composable
fun UniversalPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = TvPalette.Accent,
    contentColor: Color = Color(0xFF041421),
    focusedContainerColor: Color = Color.White,
    focusedContentColor: Color = Color(0xFF041421),
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.04f else 1f,
        label = "primaryBtnFocusScale"
    )

    Button(
        onClick = onClick,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isFocused) focusedContainerColor else containerColor,
            contentColor = if (isFocused) focusedContentColor else contentColor,
            disabledContainerColor = TvPalette.SurfaceElevated,
            disabledContentColor = TvPalette.TextMuted
        ),
        border = if (isFocused) BorderStroke(2.dp, TvPalette.Accent) else null,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        interactionSource = interactionSource,
        content = content
    )
}

@Composable
fun UniversalOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.04f else 1f,
        label = "outlinedBtnFocusScale"
    )

    OutlinedButton(
        onClick = onClick,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (isFocused) TvPalette.Accent.copy(alpha = 0.2f) else TvPalette.SurfaceElevated.copy(alpha = 0.55f),
            contentColor = if (isFocused) Color.White else TvPalette.TextPrimary
        ),
        border = BorderStroke(
            width = if (isFocused) 2.dp else 1.dp,
            color = if (isFocused) TvPalette.Accent else TvPalette.BorderSubtle
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
        interactionSource = interactionSource,
        content = content
    )
}
