package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Adds a crisp tactile spring press-scale animation combined with Material 3 ripple feedback
 * and Android TV D-pad / keyboard focus ring highlight.
 */
fun Modifier.bounceClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.965f,
    focusShape: Shape = RoundedCornerShape(18.dp),
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var isFocused by remember { mutableStateOf(false) }

    val targetScale = when {
        !enabled -> 1f
        isPressed -> pressedScale
        isFocused -> 1.028f
        else -> 1f
    }
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "bounceFocusScale"
    )
    val focusBorderColor by animateColorAsState(
        targetValue = if (isFocused) MaterialTheme.colorScheme.primary else Color.Transparent,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "tvFocusBorderColor"
    )

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .border(
            width = if (isFocused) 2.dp else 0.dp,
            color = focusBorderColor,
            shape = focusShape
        )
        .onFocusChanged { focusState ->
            isFocused = focusState.isFocused
        }
        .focusable(enabled = enabled)
        .clickable(
            interactionSource = interactionSource,
            indication = ripple(),
            enabled = enabled,
            onClick = onClick
        )
}

/**
 * Smooth staggered entrance reveal (fade + gentle upward spring settle) for cards and grid tiles.
 */
fun Modifier.staggeredEntrance(
    index: Int,
    delayStepMs: Int = 34,
    initialOffsetYPx: Float = 24f
): Modifier = composed {
    val alpha = remember { Animatable(0f) }
    val offsetY = remember { Animatable(initialOffsetYPx) }

    LaunchedEffect(Unit) {
        val clampedDelay = (index.coerceIn(0, 10) * delayStepMs).toLong()
        if (clampedDelay > 0L) delay(clampedDelay)
        launch {
            alpha.animateTo(1f, tween(durationMillis = 240, easing = FastOutSlowInEasing))
        }
        launch {
            offsetY.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 0.82f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    this.graphicsLayer {
        this.alpha = alpha.value
        this.translationY = offsetY.value
    }
}

/**
 * Subtle slow diagonal light sheen across hero studio cards for tactile depth without distraction.
 */
fun Modifier.ambientHeroSheen(
    tint: Color = Color.White,
    alpha: Float = 0.06f,
    durationMs: Int = 5200
): Modifier = composed {
    val transition = rememberInfiniteTransition(label = "heroSheenTransition")
    val progress by transition.animateFloat(
        initialValue = -0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "heroSheenProgress"
    )

    this.drawWithContent {
        drawContent()
        val bandWidth = size.width * 0.42f
        val startX = progress * size.width
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    tint.copy(alpha = alpha),
                    Color.Transparent
                ),
                start = Offset(startX - bandWidth, 0f),
                end = Offset(startX + bandWidth, size.height)
            )
        )
    }
}
