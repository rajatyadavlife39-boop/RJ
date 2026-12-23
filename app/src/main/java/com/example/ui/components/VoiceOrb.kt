package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.VoicePhase
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun VoiceOrb(
    phase: VoicePhase,
    rmsLevel: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 128.dp
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val surfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh

    val infiniteTransition = rememberInfiniteTransition(label = "orb_pulse")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (phase) {
                    VoicePhase.LISTENING -> 900
                    VoicePhase.THINKING -> 1200
                    VoicePhase.SPEAKING -> 750
                    VoicePhase.IDLE -> 2800
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_breath"
    )
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (phase == VoicePhase.THINKING) 2200 else 10000
            )
        ),
        label = "orb_rot"
    )
    val smoothRms by animateFloatAsState(
        targetValue = if (phase == VoicePhase.LISTENING) rmsLevel else 0f,
        animationSpec = spring(stiffness = 220f),
        label = "rms_smooth"
    )

    val cdText = when (phase) {
        VoicePhase.LISTENING -> "RJ sun raha hai. Rokne ke liye tap karein."
        VoicePhase.THINKING -> "RJ soch raha hai."
        VoicePhase.SPEAKING -> "RJ bol raha hai. Rokne ke liye tap karein."
        VoicePhase.IDLE -> "Bolkar puchhne ke liye tap karein."
    }

    val coreColor = when (phase) {
        VoicePhase.LISTENING -> primary
        VoicePhase.THINKING -> secondary
        VoicePhase.SPEAKING -> tertiary
        VoicePhase.IDLE -> primary
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .semantics { contentDescription = cdText }
            .testTag("voice_orb_button")
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = true),
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = this.size.width
            val h = this.size.height
            val center = Offset(w / 2f, h / 2f)
            val baseRadius = (minOf(w, h) / 2f) * 0.56f

            // Ambient outer halo
            val haloExpand = when (phase) {
                VoicePhase.LISTENING -> 0.14f + smoothRms * 0.24f + pulse * 0.08f
                VoicePhase.SPEAKING -> 0.12f + pulse * 0.14f
                VoicePhase.THINKING -> 0.08f + pulse * 0.10f
                VoicePhase.IDLE -> 0.04f + pulse * 0.06f
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        coreColor.copy(alpha = if (phase == VoicePhase.IDLE) 0.22f else 0.42f),
                        secondary.copy(alpha = 0.08f),
                        coreColor.copy(alpha = 0f)
                    ),
                    center = center,
                    radius = baseRadius * (1.35f + haloExpand)
                ),
                radius = baseRadius * (1.35f + haloExpand),
                center = center
            )

            // Secondary harmonic wave ring
            drawCircle(
                color = secondary.copy(alpha = if (phase == VoicePhase.IDLE) 0.30f else 0.65f),
                radius = baseRadius * (1.08f + pulse * 0.08f + smoothRms * 0.12f),
                center = center,
                style = Stroke(width = if (phase == VoicePhase.IDLE) 2.5f else 4f)
            )

            // Orbiting energy dots when active
            if (phase != VoicePhase.IDLE) {
                val orbitR = baseRadius * (1.24f + smoothRms * 0.08f)
                for (i in 0 until 3) {
                    val angleRad = ((rotation + i * 120f) * PI / 180.0)
                    val dx = (cos(angleRad) * orbitR).toFloat()
                    val dy = (sin(angleRad) * orbitR).toFloat()
                    drawCircle(
                        color = if (i % 2 == 0) primary else secondary,
                        radius = 5.5f + pulse * 2f,
                        center = Offset(center.x + dx, center.y + dy)
                    )
                }
            }

            // Solid core orb with gradient
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        surfaceHigh,
                        coreColor.copy(alpha = 0.28f)
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(w, h)
                ),
                radius = baseRadius * (0.96f + smoothRms * 0.06f),
                center = center
            )
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(primary, secondary)
                ),
                radius = baseRadius * (0.96f + smoothRms * 0.06f),
                center = center,
                style = Stroke(width = 3.5f)
            )
        }

        Icon(
            imageVector = when (phase) {
                VoicePhase.LISTENING -> Icons.Rounded.GraphicEq
                VoicePhase.THINKING -> Icons.Rounded.AutoAwesome
                VoicePhase.SPEAKING -> Icons.Rounded.VolumeUp
                VoicePhase.IDLE -> Icons.Rounded.Mic
            },
            contentDescription = null,
            tint = coreColor,
            modifier = Modifier.size(34.dp)
        )
    }
}
