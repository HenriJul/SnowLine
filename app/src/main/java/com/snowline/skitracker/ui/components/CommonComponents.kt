package com.snowline.skitracker.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.snowline.engine.model.ActivityState
import com.snowline.engine.model.PisteDifficulty
import com.snowline.skitracker.R
import com.snowline.skitracker.ui.theme.AlpineOrange
import com.snowline.skitracker.ui.theme.GlacierCyan
import com.snowline.skitracker.ui.theme.LiftAmber
import com.snowline.skitracker.ui.theme.MistGray
import com.snowline.skitracker.ui.theme.PisteBlack
import com.snowline.skitracker.ui.theme.PisteBlue
import com.snowline.skitracker.ui.theme.PisteFreeride
import com.snowline.skitracker.ui.theme.PisteGreen
import com.snowline.skitracker.ui.theme.PisteRed
import com.snowline.skitracker.ui.theme.SuccessMint

@Composable
fun MetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    accent: Color = MaterialTheme.colorScheme.onSurface,
    reserveSubtitleSpace: Boolean = true
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium.copy(color = accent),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (reserveSubtitleSpace) {
                Text(
                    text = " ",
                    style = MaterialTheme.typography.labelSmall.copy(color = Color.Transparent),
                    maxLines = 1,
                    modifier = Modifier.clearAndSetSemantics {}
                )
            }
        }
    }
}

@Composable
fun ActivityStateChip(
    state: ActivityState,
    isPaused: Boolean,
    runNumber: Int,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val liftColor = MaterialTheme.colorScheme.tertiary
    val (label, dotColor, bgColor) = when {
        isPaused -> Triple(stringResource(R.string.state_paused), liftColor, liftColor.copy(alpha = 0.14f))
        state == ActivityState.SKIING -> Triple(
            if (runNumber > 0) stringResource(R.string.state_skiing_run, runNumber) else stringResource(R.string.state_skiing),
            AlpineOrange,
            AlpineOrange.copy(alpha = 0.16f)
        )
        state == ActivityState.ON_LIFT -> Triple(stringResource(R.string.state_on_lift), primaryColor, primaryColor.copy(alpha = 0.14f))
        state == ActivityState.WALKING -> Triple(stringResource(R.string.state_transit), mutedColor, mutedColor.copy(alpha = 0.14f))
        state == ActivityState.STATIONARY -> Triple(stringResource(R.string.state_ready), SuccessMint, SuccessMint.copy(alpha = 0.14f))
        else -> Triple(stringResource(R.string.state_standby), mutedColor, mutedColor.copy(alpha = 0.12f))
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(bgColor)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                color = dotColor,
                fontWeight = FontWeight.Bold
            )
        )
    }
}

@Composable
fun ElevationSparkline(
    points: List<Float>,
    modifier: Modifier = Modifier,
    lineColor: Color = MaterialTheme.colorScheme.primary
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(68.dp)
    ) {
        if (points.size < 2) {
            drawLine(
                color = lineColor.copy(alpha = 0.2f),
                start = Offset(0f, size.height * 0.6f),
                end = Offset(size.width, size.height * 0.6f),
                strokeWidth = 2.dp.toPx()
            )
            return@Canvas
        }

        val minAlt = points.minOrNull() ?: 0f
        val maxAlt = points.maxOrNull() ?: 1f
        val span = (maxAlt - minAlt).coerceAtLeast(10f)
        val stepX = size.width / (points.size - 1).coerceAtLeast(1)

        val linePath = Path()
        val fillPath = Path()
        points.forEachIndexed { idx, alt ->
            val x = idx * stepX
            val y = size.height - ((alt - minAlt) / span) * (size.height * 0.82f) - size.height * 0.08f
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(size.width, size.height)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.30f), Color.Transparent)
            )
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

fun difficultyColor(difficulty: PisteDifficulty): Color = when (difficulty) {
    PisteDifficulty.NOVICE -> PisteGreen
    PisteDifficulty.EASY -> PisteBlue
    PisteDifficulty.INTERMEDIATE -> PisteRed
    PisteDifficulty.ADVANCED -> PisteBlack
    PisteDifficulty.FREERIDE -> PisteFreeride
    PisteDifficulty.UNKNOWN -> MistGray
}

@Composable
fun DifficultyBadge(difficulty: PisteDifficulty, modifier: Modifier = Modifier) {
    val color = difficultyColor(difficulty)
    Box(
        modifier = modifier
            .size(12.dp)
            .clip(CircleShape)
            .background(color)
            .border(1.dp, Color.White.copy(alpha = 0.55f), CircleShape)
    )
}
