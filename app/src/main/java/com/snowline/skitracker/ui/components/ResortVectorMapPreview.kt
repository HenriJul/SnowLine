package com.snowline.skitracker.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.snowline.engine.model.ActivityState
import com.snowline.engine.model.GeoPoint
import com.snowline.engine.model.ResortPack
import com.snowline.engine.model.TrackPoint
import com.snowline.engine.resort.PisteMatcher
import com.snowline.skitracker.R
import com.snowline.skitracker.ui.theme.AlpineOrange
import com.snowline.skitracker.ui.theme.LiftAmber

/**
 * Theme-aware vector ski map preview rendered directly from OpenSkiMap/OSM [ResortPack]
 * piste & lift geometry, with an optional glowing overlay of the user's recorded GPS track.
 */
@Composable
fun ResortVectorMapPreview(
    pack: ResortPack,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trackPoints: List<TrackPoint> = emptyList(),
    skiedPisteKeys: Set<String> = emptySet()
) {
    val bgColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val liftColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
    val pisteCasing = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(1.dp, outlineColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val gridStep = 36.dp.toPx()
            var gx = 0f
            while (gx < size.width) {
                drawLine(gridColor, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
                gx += gridStep
            }
            var gy = 0f
            while (gy < size.height) {
                drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
                gy += gridStep
            }

            val allGeo = ArrayList<GeoPoint>()
            pack.pistes.forEach { allGeo.addAll(it.geometry) }
            pack.lifts.forEach { allGeo.addAll(it.geometry) }
            trackPoints.forEach { allGeo.add(GeoPoint(it.latitude, it.longitude)) }
            if (allGeo.size < 2) return@Canvas

            var minLat = Double.POSITIVE_INFINITY
            var maxLat = Double.NEGATIVE_INFINITY
            var minLon = Double.POSITIVE_INFINITY
            var maxLon = Double.NEGATIVE_INFINITY
            for (g in allGeo) {
                if (g.lat < minLat) minLat = g.lat
                if (g.lat > maxLat) maxLat = g.lat
                if (g.lon < minLon) minLon = g.lon
                if (g.lon > maxLon) maxLon = g.lon
            }

            val pad = 18.dp.toPx()
            val latSpan = (maxLat - minLat).coerceAtLeast(0.004)
            val lonSpan = (maxLon - minLon).coerceAtLeast(0.004)
            val drawW = (size.width - pad * 2f).coerceAtLeast(1f)
            val drawH = (size.height - pad * 2f).coerceAtLeast(1f)
            val scale = minOf(drawW / lonSpan.toFloat(), drawH / latSpan.toFloat())
            val offsetX = (size.width - lonSpan.toFloat() * scale) / 2f
            val offsetY = (size.height - latSpan.toFloat() * scale) / 2f

            fun toOffset(lat: Double, lon: Double): Offset = Offset(
                x = offsetX + (lon - minLon).toFloat() * scale,
                y = offsetY + (maxLat - lat).toFloat() * scale
            )

            // 1. Piste casing + difficulty-colored lines (highlighting collected pistes when available)
            val pisteStroke = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val skiedStroke = Stroke(width = 3.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val casingStroke = Stroke(width = 4.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val hasCompletion = skiedPisteKeys.isNotEmpty()
            for (piste in pack.pistes) {
                if (piste.geometry.size < 2) continue
                val path = Path()
                piste.geometry.forEachIndexed { idx, pt ->
                    val o = toOffset(pt.lat, pt.lon)
                    if (idx == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                }
                val isSkied = hasCompletion && piste.name.isNotBlank() && PisteMatcher.canonicalPisteKey(piste.name) in skiedPisteKeys
                val alpha = when {
                    !hasCompletion -> 0.88f
                    isSkied -> 1.0f
                    else -> 0.25f
                }
                if (!hasCompletion || isSkied) {
                    drawPath(path, color = pisteCasing, style = casingStroke)
                }
                drawPath(
                    path,
                    color = difficultyColor(piste.difficulty).copy(alpha = alpha),
                    style = if (isSkied) skiedStroke else pisteStroke
                )
            }

            // 2. Dashed lifts
            val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
            val liftStroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash)
            for (lift in pack.lifts) {
                if (lift.geometry.size < 2) continue
                val path = Path()
                lift.geometry.forEachIndexed { idx, pt ->
                    val o = toOffset(pt.lat, pt.lon)
                    if (idx == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                }
                drawPath(path, color = liftColor, style = liftStroke)
            }

            // 3. Optional user GPS track overlay
            if (trackPoints.size >= 2) {
                val stride = (trackPoints.size / 300).coerceAtLeast(1)
                var i = 0
                while (i < trackPoints.lastIndex) {
                    val next = (i + stride).coerceAtMost(trackPoints.lastIndex)
                    val a = trackPoints[i]
                    val b = trackPoints[next]
                    val isLift = b.state == ActivityState.ON_LIFT
                    drawLine(
                        color = if (isLift) LiftAmber.copy(alpha = 0.72f) else AlpineOrange,
                        start = toOffset(a.latitude, a.longitude),
                        end = toOffset(b.latitude, b.longitude),
                        strokeWidth = if (isLift) 1.5.dp.toPx() else 3.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    i = next
                }
            }
        }

        // Bottom-left OpenSkiMap feature count badge
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Text(
                text = stringResource(R.string.vector_map_badge, pack.pistes.size, pack.lifts.size),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = Color.White,
                    fontWeight = FontWeight.Medium
                )
            )
        }

        // Bottom-right interactive map prompt
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(Icons.Rounded.Map, null, tint = Color.White, modifier = Modifier.size(14.dp))
            Text(
                text = stringResource(R.string.vector_map_open_interactive),
                style = MaterialTheme.typography.labelSmall.copy(color = Color.White)
            )
        }
    }
}
