package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * Signature Hedi Browser loading animation inspired directly by the user's
 * 3-vertical-pill-bar ("salam 3 jari") emblem. Each bar gently breathes in a
 * smooth harmonic wave over a glowing baseline.
 */
@Composable
fun HediBrandLoader(
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
    barColor: Color = MaterialTheme.colorScheme.onBackground,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    val transition = rememberInfiniteTransition(label = "hedi_brand_wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )
    val glowAlpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_alpha"
    )

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        // Subtle radial aura behind the 3 bars
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accentColor.copy(alpha = glowAlpha * 0.35f), Color.Transparent),
                center = Offset(w / 2f, h * 0.48f),
                radius = w * 0.56f
            ),
            radius = w * 0.56f,
            center = Offset(w / 2f, h * 0.48f)
        )

        val baselineY = h * 0.86f
        val barWidth = w * 0.16f
        val gap = w * 0.08f
        val totalBarsWidth = barWidth * 3f + gap * 2f
        val startX = (w - totalBarsWidth) / 2f
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)

        val baseHeights = floatArrayOf(0.56f, 0.74f, 0.60f)
        val offsets = floatArrayOf(0f, 0.9f, 1.8f)

        for (i in 0..2) {
            val wave = (sin(phase - offsets[i]) * 0.5f + 0.5f)
            val barHeight = (h * (baseHeights[i] * 0.72f + 0.20f * wave)).coerceIn(barWidth, baselineY - h * 0.09f)
            val topY = baselineY - h * 0.06f - barHeight
            val x = startX + i * (barWidth + gap)

            val fillBrush = if (i == 1) {
                Brush.verticalGradient(
                    colors = listOf(accentColor, barColor),
                    startY = topY,
                    endY = topY + barHeight
                )
            } else {
                Brush.verticalGradient(
                    colors = listOf(barColor, barColor.copy(alpha = 0.78f)),
                    startY = topY,
                    endY = topY + barHeight
                )
            }
            drawRoundRect(
                brush = fillBrush,
                topLeft = Offset(x, topY),
                size = Size(barWidth, barHeight),
                cornerRadius = corner
            )
        }

        // Crisp signature underline pulsing with accent gradient
        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    barColor.copy(alpha = 0.45f),
                    accentColor.copy(alpha = glowAlpha + 0.2f),
                    barColor.copy(alpha = 0.45f)
                )
            ),
            start = Offset(w * 0.12f, baselineY),
            end = Offset(w * 0.88f, baselineY),
            strokeWidth = h * 0.032f,
            cap = StrokeCap.Round
        )
    }
}

/**
 * Silky animated gradient progress bar displayed below the omnibox during page loads.
 */
@Composable
fun HediProgressRibbon(
    progress: Int,
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    val animatedProgress by animateFloatAsState(
        targetValue = if (visible) (progress / 100f).coerceIn(0.06f, 1f) else 0f,
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "page_progress"
    )
    val transition = rememberInfiniteTransition(label = "ribbon_shimmer")
    val shimmer by transition.animateFloat(
        initialValue = -0.3f,
        targetValue = 1.3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_x"
    )

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary

    if (visible || animatedProgress > 0.01f) {
        Canvas(
            modifier = modifier
                .fillMaxWidth()
                .height(3.dp)
        ) {
            val fillW = size.width * animatedProgress
            drawRect(
                color = primary.copy(alpha = 0.12f),
                size = size
            )
            if (fillW > 0f) {
                val brush = Brush.horizontalGradient(
                    colors = listOf(primary, secondary, Color.White, primary),
                    startX = (shimmer - 0.35f) * fillW,
                    endX = (shimmer + 0.15f) * fillW
                )
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset.Zero,
                    size = Size(fillW, size.height),
                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                )
                // Glowing comet tip
                drawCircle(
                    color = secondary.copy(alpha = 0.85f),
                    radius = 4.dp.toPx(),
                    center = Offset(fillW.coerceAtMost(size.width), size.height / 2f)
                )
            }
        }
    }
}

/**
 * Full-screen luminous splash overlay shown briefly when launching Hedi Browser.
 */
@Composable
fun HediSplashOverlay(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            HediBrandLoader(size = 112.dp)
            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = "Hedi Browser",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Cepat · Privat · Akselerator Media",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/**
 * Concentric radar pulse ring rendered behind the Media Download button
 * when downloadable media is available on screen.
 */
@Composable
fun MediaRadarPulse(
    active: Boolean,
    color: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    if (!active) return
    val transition = rememberInfiniteTransition(label = "media_radar")
    val p1 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing)),
        label = "pulse_1"
    )
    val p2 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(1500, delayMillis = 550, easing = FastOutSlowInEasing)
        ),
        label = "pulse_2"
    )

    Canvas(modifier = modifier) {
        val maxR = size.minDimension / 2f
        val c = center
        drawCircle(
            color = color.copy(alpha = (1f - p1) * 0.45f),
            radius = maxR * (0.55f + 0.45f * p1),
            center = c
        )
        drawCircle(
            color = color.copy(alpha = (1f - p2) * 0.35f),
            radius = maxR * (0.55f + 0.45f * p2),
            center = c
        )
    }
}
