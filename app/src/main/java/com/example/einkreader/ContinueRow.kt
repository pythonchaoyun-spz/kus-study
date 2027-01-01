package com.example.einkreader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ProtagonistHeight = 312.dp
private val ProtagonistWidth = 234.dp
private val BubblePaddingHorizontal = 10.dp
private val BubblePaddingVertical = 8.dp
private val BubbleFontSize = 18.sp
private const val BubbleText = "今天也一起讀一點吧！"

/** The cover is centred in the full row; Ginny and her speech bubble swap sides per entry. */
@Composable
internal fun ContinueRow(
    cover: @Composable (Modifier) -> Unit,
    nudge: @Composable (Modifier) -> Unit,
    onOpen: () -> Unit,
    onNudgeClick: () -> Unit,
    ginnyOnLeft: Boolean,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.height(ProtagonistHeight)) {
        Box(
            modifier = Modifier.align(Alignment.Center)
                .height(ProtagonistHeight).aspectRatio(3f / 4f)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onOpen,
                ),
            contentAlignment = Alignment.Center,
        ) {
            cover(Modifier.fillMaxSize())
        }
        GinnyWithBubble(
            nudge = nudge,
            onClick = onNudgeClick,
            bubbleOnRight = ginnyOnLeft,
            modifier = Modifier.align(if (ginnyOnLeft) Alignment.CenterStart else Alignment.CenterEnd),
        )
    }
}

@Composable
private fun GinnyWithBubble(
    nudge: @Composable (Modifier) -> Unit,
    onClick: () -> Unit,
    bubbleOnRight: Boolean,
    modifier: Modifier,
) {
    Box(
        modifier = modifier.width(ProtagonistWidth).height(ProtagonistHeight)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        nudge(Modifier.fillMaxSize())
        Box(
            modifier = Modifier
                .align(if (bubbleOnRight) Alignment.TopEnd else Alignment.TopStart)
                .background(Paper)
                .border(1.dp, Ink)
                .padding(horizontal = BubblePaddingHorizontal, vertical = BubblePaddingVertical),
        ) {
            Text(
                BubbleText,
                color = Ink,
                fontSize = BubbleFontSize,
                fontWeight = FontWeight.Bold,
                fontFamily = HomeTypography.family,
                textAlign = TextAlign.Center,
            )
        }
    }
}
