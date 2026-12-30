package com.snowline.skitracker.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import com.snowline.engine.model.ActivityState
import com.snowline.engine.model.SkiSession
import com.snowline.engine.model.TrackPoint
import com.snowline.skitracker.R
import com.snowline.skitracker.data.UnitSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Renders a crisp 1080×1350 PNG ski-day summary card featuring resort, date,
 * normalized 2D GPS track outline, 2×2 key stat tiles, and elevation profile sparkline.
 */
object SessionShareCardGenerator {

    private const val WIDTH = 1080
    private const val HEIGHT = 1350

    suspend fun generate(
        context: Context,
        session: SkiSession,
        points: List<TrackPoint>,
        unitSystem: UnitSystem,
        overrideSkiDistanceM: Float? = null
    ): File = withContext(Dispatchers.Default) {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Glacier slate gradient background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(),
                intArrayOf(0xFF0B1420.toInt(), 0xFF122338.toInt(), 0xFF0E1B2B.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), bgPaint)

        // Outer subtle frame
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = 0x33FFFFFF
        }
        canvas.drawRoundRect(RectF(36f, 36f, WIDTH - 36f, HEIGHT - 36f), 40f, 40f, framePaint)

        // Brand pill
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x265CE1E6 }
        val pillRect = RectF(72f, 76f, 290f, 128f)
        canvas.drawRoundRect(pillRect, 26f, 26f, pillPaint)
        val pillText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF5CE1E6.toInt()
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.14f
        }
        canvas.drawText("SNOWLINE", 104f, 111f, pillText)

        // Resort title + date
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF2F6FA.toInt()
            textSize = 54f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val title = ellipsize(LocalizedLabels.resortDisplayName(context, session.displayResortTitle), titlePaint, WIDTH - 144f)
        canvas.drawText(title, 72f, 206f, titlePaint)

        val dateStr = buildString {
            append(Formatters.formatDate(session.startTimeMs))
            if (!session.snowCondition.isNullOrBlank()) {
                append("  ·  ${LocalizedLabels.snowCondition(context, session.snowCondition!!)}")
            }
            if (!session.gear.isNullOrBlank()) append("  ·  ${session.gear}")
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFA7B8CC.toInt()
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        canvas.drawText(ellipsize(dateStr, subtitlePaint, WIDTH - 144f), 72f, 254f, subtitlePaint)

        // 2D Track Canvas Card
        val mapRect = RectF(72f, 296f, WIDTH - 72f, 770f)
        val cardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF152538.toInt() }
        val cardStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = 0x26FFFFFF
        }
        canvas.drawRoundRect(mapRect, 32f, 32f, cardFill)
        canvas.drawRoundRect(mapRect, 32f, 32f, cardStroke)
        drawTrackOutline(context, canvas, mapRect, points)

        // 2×2 Metric Tiles
        val gap = 24f
        val tileW = (WIDTH - 144f - gap) / 2f
        val tileH = 148f
        val row1Y = 802f
        val row2Y = row1Y + tileH + gap
        val locale = Locale.getDefault()

        drawMetricTile(
            canvas, RectF(72f, row1Y, 72f + tileW, row1Y + tileH),
            context.getString(R.string.metric_vertical_drop).uppercase(locale),
            Formatters.formatVertical(session.totalVerticalDropM, unitSystem), 0xFF5CE1E6.toInt()
        )
        drawMetricTile(
            canvas, RectF(72f + tileW + gap, row1Y, WIDTH - 72f, row1Y + tileH),
            context.getString(R.string.metric_max_speed).uppercase(locale),
            "${Formatters.formatSpeed(session.maxSpeedMps, unitSystem)} ${Formatters.speedUnit(unitSystem)}", 0xFFFF7A2F.toInt()
        )
        val primarySkiDist = overrideSkiDistanceM?.takeIf { it > 0f }
            ?: session.descentDistance3dM.takeIf { it > 0f }
        drawMetricTile(
            canvas, RectF(72f, row2Y, 72f + tileW, row2Y + tileH),
            context.getString(
                if (primarySkiDist != null) R.string.metric_ski_distance else R.string.metric_distance_3d
            ).uppercase(locale),
            Formatters.formatDistance(primarySkiDist ?: session.totalDistance3dM, unitSystem), 0xFFF2F6FA.toInt()
        )
        drawMetricTile(
            canvas, RectF(72f + tileW + gap, row2Y, WIDTH - 72f, row2Y + tileH),
            context.getString(R.string.metric_runs_lifts).uppercase(locale),
            "${session.runCount} / ${session.liftCount}", 0xFFF2F6FA.toInt()
        )

        // Elevation profile sparkline strip at bottom
        val elevRect = RectF(72f, row2Y + tileH + gap, WIDTH - 72f, HEIGHT - 82f)
        canvas.drawRoundRect(elevRect, 28f, 28f, cardFill)
        canvas.drawRoundRect(elevRect, 28f, 28f, cardStroke)
        drawElevationSparkline(context, canvas, elevRect, points, unitSystem)

        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val outFile = File(dir, "snowline_card_${session.id.take(8)}.png")
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
        }
        bitmap.recycle()
        outFile
    }

    private fun drawMetricTile(
        canvas: Canvas,
        rect: RectF,
        label: String,
        value: String,
        valueColor: Int
    ) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF152538.toInt() }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = 0x26FFFFFF
        }
        canvas.drawRoundRect(rect, 28f, 28f, fill)
        canvas.drawRoundRect(rect, 28f, 28f, stroke)

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8FA6BE.toInt()
            textSize = 23f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = valueColor
            textSize = 48f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(label, rect.left + 30f, rect.top + 50f, labelPaint)
        canvas.drawText(ellipsize(value, valPaint, rect.width() - 60f), rect.left + 30f, rect.top + 112f, valPaint)
    }

    private fun drawTrackOutline(context: Context, canvas: Canvas, rect: RectF, points: List<TrackPoint>) {
        if (points.size < 2) {
            val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF7B93AC.toInt()
                textSize = 28f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(context.getString(R.string.share_card_no_track), rect.centerX(), rect.centerY(), emptyPaint)
            return
        }

        // Subtle grid
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x12FFFFFF
            strokeWidth = 1.5f
        }
        var gx = rect.left + 64f
        while (gx < rect.right) {
            canvas.drawLine(gx, rect.top, gx, rect.bottom, gridPaint)
            gx += 64f
        }
        var gy = rect.top + 64f
        while (gy < rect.bottom) {
            canvas.drawLine(rect.left, gy, rect.right, gy, gridPaint)
            gy += 64f
        }

        val minLat = points.minOf { it.latitude }
        val maxLat = points.maxOf { it.latitude }
        val minLon = points.minOf { it.longitude }
        val maxLon = points.maxOf { it.longitude }
        val latSpan = (maxLat - minLat).coerceAtLeast(0.002)
        val lonSpan = (maxLon - minLon).coerceAtLeast(0.002)

        val pad = 48f
        val drawW = rect.width() - pad * 2f
        val drawH = rect.height() - pad * 2f
        val scale = minOf(drawW / lonSpan.toFloat(), drawH / latSpan.toFloat())
        val ox = rect.left + (rect.width() - lonSpan.toFloat() * scale) / 2f
        val oy = rect.top + (rect.height() - latSpan.toFloat() * scale) / 2f

        fun tx(lon: Double) = ox + (lon - minLon).toFloat() * scale
        fun ty(lat: Double) = oy + (maxLat - lat).toFloat() * scale

        val maxSpd = points.maxOf { it.speedMps }.coerceAtLeast(10f)
        val stride = (points.size / 400).coerceAtLeast(1)

        val liftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xB3FFB020.toInt()
            strokeWidth = 4f
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
            strokeCap = Paint.Cap.ROUND
        }
        val runPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 7f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }

        var i = 0
        while (i < points.lastIndex) {
            val next = (i + stride).coerceAtMost(points.lastIndex)
            val a = points[i]
            val b = points[next]
            if (b.state == ActivityState.ON_LIFT) {
                canvas.drawLine(tx(a.longitude), ty(a.latitude), tx(b.longitude), ty(b.latitude), liftPaint)
            } else {
                val t = (b.speedMps / maxSpd).coerceIn(0f, 1f)
                runPaint.color = ColorUtils.blendARGB(0xFF5CE1E6.toInt(), 0xFFFF7A2F.toInt(), t)
                canvas.drawLine(tx(a.longitude), ty(a.latitude), tx(b.longitude), ty(b.latitude), runPaint)
            }
            i = next
        }

        // Start & End markers
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        val startPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2ECC71.toInt() }
        val endPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF7A2F.toInt() }
        val first = points.first()
        val last = points.last()
        canvas.drawCircle(tx(first.longitude), ty(first.latitude), 12f, ringPaint)
        canvas.drawCircle(tx(first.longitude), ty(first.latitude), 8f, startPaint)
        canvas.drawCircle(tx(last.longitude), ty(last.latitude), 12f, ringPaint)
        canvas.drawCircle(tx(last.longitude), ty(last.latitude), 8f, endPaint)
    }

    private fun drawElevationSparkline(
        context: Context,
        canvas: Canvas,
        rect: RectF,
        points: List<TrackPoint>,
        unitSystem: UnitSystem
    ) {
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8FA6BE.toInt()
            textSize = 21f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        canvas.drawText(
            context.getString(R.string.track_elevation_profile).uppercase(Locale.getDefault()),
            rect.left + 28f,
            rect.top + 38f,
            labelPaint
        )

        val valid = points.filter { it.altitudeMslM.isFinite() }
        if (valid.size < 2) return

        val minAlt = valid.minOf { it.altitudeMslM }
        val maxAlt = valid.maxOf { it.altitudeMslM }
        val span = (maxAlt - minAlt).coerceAtLeast(10f)

        val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF5CE1E6.toInt()
            textSize = 22f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(
            context.getString(
                R.string.share_card_peak_base,
                Formatters.formatAltitude(maxAlt, unitSystem),
                Formatters.formatAltitude(minAlt, unitSystem)
            ),
            rect.right - 28f, rect.top + 38f, peakPaint
        )

        val chartLeft = rect.left + 28f
        val chartRight = rect.right - 28f
        val chartTop = rect.top + 56f
        val chartBottom = rect.bottom - 22f
        val chartW = chartRight - chartLeft
        val chartH = (chartBottom - chartTop).coerceAtLeast(10f)

        val stride = (valid.size / 180).coerceAtLeast(1)
        val line = Path()
        val fill = Path()
        var firstX = chartLeft
        var lastX = chartLeft

        var i = 0
        var started = false
        while (i < valid.size) {
            val fracX = i.toFloat() / (valid.size - 1).coerceAtLeast(1)
            val x = chartLeft + fracX * chartW
            val normY = ((valid[i].altitudeMslM - minAlt) / span).coerceIn(0f, 1f)
            val y = chartBottom - normY * chartH
            if (!started) {
                firstX = x
                line.moveTo(x, y)
                fill.moveTo(x, chartBottom)
                fill.lineTo(x, y)
                started = true
            } else {
                line.lineTo(x, y)
                fill.lineTo(x, y)
            }
            lastX = x
            if (i == valid.lastIndex) break
            i = (i + stride).coerceAtMost(valid.lastIndex)
        }
        fill.lineTo(lastX, chartBottom)
        fill.lineTo(firstX, chartBottom)
        fill.close()

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, chartTop, 0f, chartBottom,
                0x595CE1E6, 0x055CE1E6,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(fill, fillPaint)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF5CE1E6.toInt()
            strokeWidth = 4.5f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(line, strokePaint)
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }
}
