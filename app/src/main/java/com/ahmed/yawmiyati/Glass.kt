package com.ahmed.yawmiyati

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeChild

/** Bright rim at the top-left, dim in the middle, soft glow at the bottom-right: the glass edge highlight. */
val EdgeBrush = Brush.linearGradient(listOf(Color(0xB3FFFFFF), Color(0x14FFFFFF), Color(0x66FFFFFF)))
val EdgeStroke get() = BorderStroke(1.dp, GlassStroke)

fun glassStyle(tint: Color = barTint()) = HazeStyle(BgColor, HazeTint(tint), 26.dp, 0.03f, HazeTint(tint))

/** Real backdrop blur (Android 12+; Haze falls back to a flat tint below that). */
fun barTint(): Color = androidx.compose.ui.graphics.lerp(Color(0xCCFAF9F4), Color(0xCC0A1218), Theme.t)

@Composable
fun GlassBar(hz: HazeState, modifier: Modifier = Modifier, shape: Shape, tint: Color = barTint(), content: @Composable () -> Unit) {
    // dense glass: real blur on Android 12+, dense flat tint below
    Box(modifier.hazeChild(hz, shape, glassStyle(tint)).background(tint.copy(alpha = 0.25f), shape).border(BorderStroke(1.dp, GlassStroke), shape)) { content() }
}

val BarHeight = 66.dp
val BarShape = androidx.compose.foundation.shape.RoundedCornerShape(33.dp)
val BarSideMargin = 16.dp
val BarBottomMargin = 12.dp

@androidx.compose.runtime.Composable
fun MintSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    androidx.compose.material3.Switch(checked, onCheckedChange, colors = androidx.compose.material3.SwitchDefaults.colors(
        checkedThumbColor = OnAccent, checkedTrackColor = Accent, checkedBorderColor = Accent,
        uncheckedThumbColor = InkDim, uncheckedTrackColor = Soft, uncheckedBorderColor = GlassStroke))
}
