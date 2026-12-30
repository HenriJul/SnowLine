package com.snowline.skitracker.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.snowline.engine.model.ActivityState
import com.snowline.engine.model.PisteDifficulty
import com.snowline.engine.model.SegmentType
import com.snowline.engine.model.TrackSegment
import com.snowline.skitracker.R
import com.snowline.skitracker.ui.theme.AlpineOrange
import com.snowline.skitracker.ui.theme.MistGray
import com.snowline.skitracker.ui.theme.PisteBlack
import com.snowline.skitracker.ui.theme.PisteBlue
import com.snowline.skitracker.ui.theme.PisteFreeride
import com.snowline.skitracker.ui.theme.PisteGreen
import com.snowline.skitracker.ui.theme.PisteRed
import com.snowline.skitracker.ui.theme.SuccessMint
import com.snowline.skitracker.util.Formatters
import com.snowline.skitracker.util.localizedPisteDifficulty
import java.util.Locale

@Composable
fun MetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    accent: Color = MaterialTheme.colorScheme.onSurface,
    reserveSubtitleSpace: Boolean = true,
    icon: ImageVector? = null
) {
    val isAccentColored = accent != MaterialTheme.colorScheme.onSurface
    val borderColor = if (isAccentColored) {
        accent.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
    }
    val tintColor = if (isAccentColored) accent else MaterialTheme.colorScheme.primary
    val bgBrush = Brush.verticalGradient(
        listOf(
            MaterialTheme.colorScheme.surface,
            if (isAccentColored) accent.copy(alpha = 0.08f)
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        )
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(bgBrush)
            .border(1.dp, borderColor, RoundedCornerShape(22.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                if (icon != null) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(tintColor.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = tintColor,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Text(
                    text = label.uppercase(Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.6.sp
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        color = accent,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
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
}

@Composable
fun TimeBreakdownCard(
    skiingSec: Long,
    liftSec: Long,
    pausedSec: Long,
    totalSec: Long,
    modifier: Modifier = Modifier
) {
    val safeSki = skiingSec.coerceAtLeast(0L)
    val safeLift = liftSec.coerceAtLeast(0L)
    val computedTotal = totalSec.coerceAtLeast(safeSki + safeLift + pausedSec.coerceAtLeast(0L))
    val safeBreaks = if (pausedSec > 0L) pausedSec else (computedTotal - safeSki - safeLift).coerceAtLeast(0L)
    val sumForBar = (safeSki + safeLift + safeBreaks).coerceAtLeast(1L).toFloat()

    val skiPct = ((safeSki / sumForBar) * 100f).toInt()
    val liftPct = ((safeLift / sumForBar) * 100f).toInt()
    val breakPct = (100 - skiPct - liftPct).coerceAtLeast(0)

    val primaryColor = MaterialTheme.colorScheme.primary
    val breakColor = MaterialTheme.colorScheme.outline

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f), RoundedCornerShape(22.dp))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.detail_time_header),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = primaryColor,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                )
                Text(
                    text = Formatters.formatDuration(computedTotal),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (safeSki > 0L) {
                    Box(Modifier.weight(safeSki / sumForBar).fillMaxSize().background(AlpineOrange))
                }
                if (safeLift > 0L) {
                    Box(Modifier.weight(safeLift / sumForBar).fillMaxSize().background(primaryColor))
                }
                if (safeBreaks > 0L) {
                    Box(Modifier.weight(safeBreaks / sumForBar).fillMaxSize().background(breakColor))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TimeBreakdownStat(
                    label = stringResource(R.string.detail_time_skiing),
                    value = Formatters.formatDuration(safeSki),
                    pct = skiPct,
                    dotColor = AlpineOrange
                )
                TimeBreakdownStat(
                    label = stringResource(R.string.detail_time_lifts),
                    value = Formatters.formatDuration(safeLift),
                    pct = liftPct,
                    dotColor = primaryColor
                )
                TimeBreakdownStat(
                    label = stringResource(R.string.detail_time_breaks),
                    value = Formatters.formatDuration(safeBreaks),
                    pct = breakPct,
                    dotColor = breakColor
                )
            }
        }
    }
}

@Composable
private fun TimeBreakdownStat(
    label: String,
    value: String,
    pct: Int,
    dotColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum"
            )
        )
        Text(
            text = "$pct%",
            style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DifficultyBreakdownCard(
    segments: List<TrackSegment>,
    modifier: Modifier = Modifier
) {
    val ratedRuns = segments.filter {
        it.type == SegmentType.SKI_RUN && it.difficulty != PisteDifficulty.UNKNOWN
    }
    if (ratedRuns.isEmpty()) return

    val distByDiff = LinkedHashMap<PisteDifficulty, Double>()
    val countByDiff = LinkedHashMap<PisteDifficulty, Int>()
    for (run in ratedRuns) {
        distByDiff[run.difficulty] = (distByDiff[run.difficulty] ?: 0.0) + run.distance3dM.coerceAtLeast(1f)
        countByDiff[run.difficulty] = (countByDiff[run.difficulty] ?: 0) + 1
    }
    val orderedDiffs = listOf(
        PisteDifficulty.NOVICE,
        PisteDifficulty.EASY,
        PisteDifficulty.INTERMEDIATE,
        PisteDifficulty.ADVANCED,
        PisteDifficulty.FREERIDE
    ).filter { (distByDiff[it] ?: 0.0) > 0.0 }
    val totalWeight = distByDiff.values.sum().coerceAtLeast(1.0)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f), RoundedCornerShape(22.dp))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.difficulty_breakdown_header),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                )
                Text(
                    text = stringResource(R.string.difficulty_breakdown_runs_sub, ratedRuns.size),
                    style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(50))
            ) {
                orderedDiffs.forEach { diff ->
                    val frac = ((distByDiff[diff] ?: 0.0) / totalWeight).toFloat()
                    Box(
                        Modifier
                            .weight(frac.coerceAtLeast(0.01f))
                            .fillMaxSize()
                            .background(difficultyColor(diff))
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                orderedDiffs.forEach { diff ->
                    val pct = (((distByDiff[diff] ?: 0.0) / totalWeight) * 100.0).toInt()
                    val count = countByDiff[diff] ?: 0
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        DifficultyBadge(diff, modifier = Modifier.size(9.dp))
                        Text(
                            text = "${localizedPisteDifficulty(diff)} $pct% ($count)",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium)
                        )
                    }
                }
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
