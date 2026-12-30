package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.settings.VisualSkin
import com.example.ui.theme.LocalAppearanceTokens

/* Skin-aware stand-ins for the Material containers, imported under the Material names. */

@Composable
private fun isIosSkin() = LocalAppearanceTokens.current.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS

/** Keeps the caller's border colour (it often carries status) and lights its top-left edge. */
private fun lit(border: BorderStroke, strength: Float): BorderStroke {
    val c = (border.brush as? SolidColor)?.value ?: return border
    val highlight = lerp(c, Color.White, strength).copy(alpha = (c.alpha * 1.3f).coerceAtMost(1f))
    return BorderStroke(border.width, Brush.linearGradient(listOf(highlight, c.copy(alpha = c.alpha * 0.6f), c)))
}

@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    color: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = contentColorFor(color),
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    border: BorderStroke? = null,
    content: @Composable () -> Unit
) {
    val ios = isIosSkin()
    val fill = if (ios) color.copy(alpha = color.alpha * 0.88f) else color
    Surface(
        modifier = modifier,
        shape = shape,
        color = fill,
        contentColor = contentColor,
        tonalElevation = tonalElevation,
        shadowElevation = if (ios) 0.dp else shadowElevation,
        border = border?.let { lit(it, if (ios) 0.6f else 0.3f) },
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    shape: Shape? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor: Color = contentColorFor(containerColor),
    content: @Composable ColumnScope.() -> Unit
) {
    val corner = if (isIosSkin()) 36.dp else 32.dp
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = shape ?: RoundedCornerShape(topStart = corner, topEnd = corner),
        containerColor = containerColor.copy(alpha = 0.96f),
        contentColor = contentColor,
        content = content
    )
}

@Composable
fun GlassAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    containerColor: Color = AlertDialogDefaults.containerColor,
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    titleContentColor: Color = AlertDialogDefaults.titleContentColor,
    textContentColor: Color = AlertDialogDefaults.textContentColor
) {
    val shape = RoundedCornerShape(if (isIosSkin()) 34.dp else 30.dp)
    val rim = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.08f)))
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier.border(1.dp, rim, shape),
        dismissButton = dismissButton,
        icon = icon,
        title = title,
        text = text,
        shape = shape,
        containerColor = containerColor.copy(alpha = 0.97f),
        iconContentColor = iconContentColor,
        titleContentColor = titleContentColor,
        textContentColor = textContentColor
    )
}
