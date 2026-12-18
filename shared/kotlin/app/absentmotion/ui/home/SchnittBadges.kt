package app.absentmotion.ui.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.absentmotion.R

/**
 * The app icon with an animated rainbow edge, for the Schnitt badge.
 *
 * It is a vector draw plus three cheap strokes (no blur, no bitmap, no
 * allocation per frame), so it stays sharp at any size and costs almost
 * nothing while it animates.
 */
@Composable
internal fun RainbowCatBadge(size: Dp = 18.dp) {
    val transition = rememberInfiniteTransition(label = "rainbow-badge")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 6000, easing = LinearEasing), RepeatMode.Restart),
        label = "phase",
    )
    Box(Modifier.size(size)) {
        Canvas(Modifier.fillMaxSize()) {
            val side = this.size.minDimension
            val radius = CornerRadius(side * 0.22f)
            drawRoundRect(Color(0xFF171B20), cornerRadius = radius)
            val colors = listOf(
                Color(0xFFFF5A36), Color(0xFFFFC107), Color(0xFF34C759),
                Color(0xFF2196F3), Color(0xFFB44BFF), Color(0xFFFF5A36),
            )
            rotate(phase * 360f) {
                val brush = Brush.sweepGradient(colors, center)
                // Three strokes fake a bloom without paying for a blur.
                drawRoundRect(brush, cornerRadius = radius, style = Stroke(width = side * 0.16f), alpha = 0.16f)
                drawRoundRect(brush, cornerRadius = radius, style = Stroke(width = side * 0.09f), alpha = 0.35f)
                drawRoundRect(brush, cornerRadius = radius, style = Stroke(width = side * 0.05f), alpha = 1f)
            }
        }
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize().padding(size * 0.16f))
    }
}

/** A soft brand-coloured halo behind a staff member's name. */
internal fun Modifier.staffAura(staff: Boolean): Modifier = if (!staff) this else drawBehind {
    drawRect(
        brush = Brush.horizontalGradient(
            0f to Color(0x00FF6B4A), 0.35f to Color(0x44FF6B4A), 0.65f to Color(0x4434C759), 1f to Color(0x002196F3),
        ),
        size = size,
    )
}
