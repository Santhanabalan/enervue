package app.enervue.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.enervue.ui.theme.EnerVueTheme
import app.enervue.ui.theme.NumberStyle

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    action: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(18.dp)) {
            if (title != null || action != null) {
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (title != null) {
                        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    }
                    action?.invoke(this)
                }
            }
            content()
        }
    }
}

/** A compact metric tile: label, large tabular number with unit, optional caption and progress bar. */
@Composable
fun MetricTile(
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    progress: Float? = null,
    accent: Color = MaterialTheme.colorScheme.primary,
) {
    Surface(modifier = modifier, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(14.dp)) {
            Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = NumberStyle.copy(fontSize = MaterialTheme.typography.headlineSmall.fontSize), maxLines = 1)
                if (unit.isNotEmpty()) {
                    Text(
                        " $unit",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
            }
            if (caption != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (progress != null) {
                Spacer(Modifier.height(10.dp))
                ProgressLine(progress.coerceIn(0f, 1f), accent)
            }
        }
    }
}

@Composable
fun ProgressLine(progress: Float, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(5.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Box(Modifier.fillMaxWidth(progress).height(5.dp).clip(RoundedCornerShape(3.dp)).background(color))
    }
}

@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier, size: Dp = 8.dp) {
    Box(modifier.size(size).clip(CircleShape).background(color))
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.15f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        StatusDot(color, size = 6.dp)
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

/** The EnerVue sun mark with slowly turning rays. */
@Composable
fun SunMark(modifier: Modifier = Modifier, size: Dp = 72.dp, animate: Boolean = true) {
    val sun = EnerVueTheme.energy.solar
    val spin = if (animate) {
        rememberInfiniteTransition(label = "sun").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(24_000, easing = LinearEasing), RepeatMode.Restart),
            label = "spin",
        ).value
    } else {
        0f
    }
    Canvas(modifier.size(size)) {
        val c = center
        val r = this.size.minDimension * 0.24f
        drawCircle(Brush.radialGradient(listOf(sun.copy(alpha = 0.35f), Color.Transparent), c, r * 2.1f), r * 2.1f, c)
        drawCircle(sun, r, c)
        rotate(spin, c) {
            repeat(8) { i ->
                rotate(i * 45f, c) {
                    drawLine(
                        sun,
                        Offset(c.x, c.y - r * 1.45f),
                        Offset(c.x, c.y - r * 1.85f),
                        strokeWidth = r * 0.22f,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}

/** Shimmering placeholder block used instead of spinners while data loads. */
@Composable
fun SkeletonBlock(modifier: Modifier = Modifier) {
    val alpha = rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 0.35f,
        targetValue = 0.7f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "alpha",
    ).value
    Box(
        modifier
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = alpha)),
    )
}

@Composable
fun RingProgress(progress: Float, color: Color, track: Color, modifier: Modifier = Modifier, stroke: Dp = 6.dp) {
    Canvas(modifier) {
        val s = Stroke(stroke.toPx(), cap = StrokeCap.Round)
        drawArc(track, 0f, 360f, false, style = s)
        drawArc(color, -90f, 360f * progress.coerceIn(0f, 1f), false, style = s)
    }
}

@Composable
fun HSpacer(width: Dp) = Spacer(Modifier.width(width))
