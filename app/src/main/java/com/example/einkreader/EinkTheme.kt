package com.example.einkreader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Ink = Color.Black
val Paper = Color.White

/** Pure black-on-white, no ripples, no shadows: tuned for a 16-level greyscale E Ink panel. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EinkTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Ink, onPrimary = Paper, secondary = Ink, onSecondary = Paper,
            background = Paper, onBackground = Ink, surface = Paper, onSurface = Ink,
            surfaceVariant = Paper, onSurfaceVariant = Ink, outline = Ink,
        ),
    ) {
        // One native UI typeface for every Compose surface: the loaded Wenkai/楷體 file
        // (HomeTypography), not a platform generic. Text calls also pass it explicitly so a
        // Material3 default can never quietly reintroduce the system font.
        // Reader text itself is WebView CSS and unaffected by this local.
        // LocalTextStyle is what androidx.compose.material3.Text defaults `style` to, so every
        // Text in the subtree follows it. Components that instead read a Material type role
        // (TextField's bodyLarge) do not — this app has exactly one OutlinedTextField, in the
        // reader's dictionary lookup, and the shelf/reader chrome never goes through it.
        val shelfStyle = LocalTextStyle.current.copy(fontFamily = HomeTypography.family)
        SideEffect { NativeThemeEvidence.publish(shelfStyle) }
        CompositionLocalProvider(
            LocalRippleConfiguration provides null,
            LocalTextStyle provides shelfStyle,
            content = content,
        )
    }
}

/**
 * Records the [TextStyle] [EinkTheme] actually published, so the instrumented gate can assert that
 * the theme hands the loaded Wenkai family to the UI instead of trusting a code reading.
 * Written after composition (SideEffect) and read only by tests — nothing recomposes on it.
 */
object NativeThemeEvidence {
    var textStyle by mutableStateOf<TextStyle?>(null)
        private set

    internal fun publish(style: TextStyle) { textStyle = style }
}

/** Bordered, ripple-less button. [selected] inverts to white-on-black. */
@Composable
fun EinkButton(text: String, modifier: Modifier = Modifier, selected: Boolean = false, enabled: Boolean = true,
               fontSize: Int = 22, minHeight: Int = 56, onClick: () -> Unit) {
    Box(
        modifier
            .defaultMinSize(minWidth = 64.dp, minHeight = minHeight.dp)
            .background(if (selected) Ink else Paper, RoundedCornerShape(4.dp))
            .border(BorderStroke(2.dp, if (enabled) Ink else Color(0xFFAAAAAA)), RoundedCornerShape(4.dp))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        // fontFamily is explicit, not inherited: an EinkButton label must be in the loaded 楷體
        // even where a Material type role would otherwise win over LocalTextStyle.
        Text(text, color = when { !enabled -> Color(0xFFAAAAAA); selected -> Paper; else -> Ink }, fontSize = fontSize.sp, fontWeight = FontWeight.Bold, fontFamily = HomeTypography.family, textAlign = TextAlign.Center)
    }
}

/** Settings stepper: big −/+ buttons, one tap = one step. Sliders
 *  are hard to land precisely with a stylus on E Ink (Ku). */
@Composable
fun LabeledStepper(label: String, value: Float, range: ClosedFloatingPointRange<Float>, step: Float, fmt: (Float) -> String, onCommit: (Float) -> Unit) {
    fun stepped(delta: Float): Float {
        val raw = (value + delta).coerceIn(range.start, range.endInclusive)
        // Snap to the step grid, 2dp max, so 1.80 + 0.05 never drifts.
        return (Math.round(raw / step) * step * 100).let { Math.round(it) / 100f }
            .coerceIn(range.start, range.endInclusive)
    }
    // BOOX system layout (Ku): label + value centred, − left, ＋ right.
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        CircleStepButton("−", enabled = value > range.start + 0.0001f) { onCommit(stepped(-step)) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = Ink, fontSize = 22.sp)
            Text(fmt(value), color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        CircleStepButton("＋", enabled = value < range.endInclusive - 0.0001f) { onCommit(stepped(step)) }
    }
}

@Composable
fun Framed(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.background(Paper).border(2.dp, Ink), content = content)
}

/** Circular outline step button, centred symbol (BOOX system style). */
@Composable
fun CircleStepButton(symbol: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(52.dp)
            .background(Paper, CircleShape)
            .border(BorderStroke(2.dp, if (enabled) Ink else Color(0xFFAAAAAA)), CircleShape)
            .clickable(interactionSource = remember { MutableInteractionSource() },
                indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, color = if (enabled) Ink else Color(0xFFAAAAAA),
            fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}
