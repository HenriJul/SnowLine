package com.snowline.skitracker.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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

/** Data item rendered inside a unified [TelemetryBentoCard]. */
data class StatTile(
    val label: String,
    val value: String,
    val unit: String? = null,
    val subtitle: String? = null,
    val accent: Color? = null
)

/**
 * Unified, borderless matte telemetry grid inspired by modern Swiss outdoor instruments.
 * Replaces repetitive boxed cards with crisp hairlines and split value/unit typography.
 */
@Composable
fun TelemetryBentoCard(
    rows: List<List<StatTile>>,
    modifier: Modifier = Modifier,
    firstRowLarge: Boolean = false,
    header: (@Composable () -> Unit)? = null
) {
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (header != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 10.dp)
                ) {
                    header()
                }
                HorizontalDivider(color = dividerColor, thickness = 0.5.dp)
            }
            rows.forEachIndexed { rowIdx, row ->
                if (rowIdx > 0) {
                    HorizontalDivider(color = dividerColor, thickness = 0.5.dp)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max)
                ) {
                    row.forEachIndexed { colIdx, tile ->
                        if (colIdx > 0) {
                            Box(
                                modifier = Modifier
                                    .width(0.5.dp)
                                    .fillMaxHeight()
                                    .background(dividerColor)
                            )
                        }
                        EditorialStatCell(
                            tile = tile,
                            large = firstRowLarge && rowIdx == 0,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorialStatCell(
    tile: StatTile,
    large: Boolean,
    modifier: Modifier = Modifier
) {
    val valueColor = tile.accent ?: MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier.padding(horizontal = 18.dp, vertical = if (large) 18.dp else 15.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = tile.label,
            style = MaterialTheme.typography.labelMedium.copy(
                color = mutedColor,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.sp
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = tile.value,
                style = MaterialTheme.typography.headlineMedium.copy(
                    color = valueColor,
                    fontSize = if (large) 31.sp else 25.sp,
                    lineHeight = if (large) 34.sp else 29.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.6).sp,
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!tile.unit.isNullOrBlank()) {
                Text(
                    text = tile.unit,
                    style = MaterialTheme.typography.labelLarge.copy(
                        color = mutedColor,
                        fontWeight = FontWeight.Medium
                    ),
                    modifier = Modifier.padding(bottom = if (large) 5.dp else 4.dp),
                    maxLines = 1
                )
            }
        }
        if (!tile.subtitle.isNullOrBlank()) {
            Text(
                text = tile.subtitle,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = mutedColor.copy(alpha = 0.85f),
                    letterSpacing = 0.sp
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Clean flat single-metric card (harmonized with [TelemetryBentoCard]) used on secondary views.
 */
@Composable
fun MetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    accent: Color = MaterialTheme.colorScheme.onSurface,
    reserveSubtitleSpace: Boolean = true,
    @Suppress("UNUSED_PARAMETER") icon: ImageVector? = null
) {
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = mutedColor,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.sp
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium.copy(
                    color = accent,
                    fontSize = 24.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.5).sp,
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = mutedColor.copy(alpha = 0.85f),
                        letterSpacing = 0.sp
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
    val skiColor = MaterialTheme.colorScheme.secondary
    val breakColor = MaterialTheme.colorScheme.outline

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.detail_time_header),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.6.sp
                    )
                )
                Text(
                    text = Formatters.formatDuration(computedTotal),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum"
                    )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (safeSki > 0L) {
                    Box(Modifier.weight(safeSki / sumForBar).fillMaxSize().background(skiColor))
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
                    dotColor = skiColor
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
                    .size(7.dp)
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
                fontWeight = FontWeight.SemiBold,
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
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.difficulty_breakdown_header),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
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
                    .height(8.dp)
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
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        DifficultyBadge(diff, modifier = Modifier.size(8.dp))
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
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                color = dotColor,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.4.sp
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
                colors = listOf(lineColor.copy(alpha = 0.26f), Color.Transparent)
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
