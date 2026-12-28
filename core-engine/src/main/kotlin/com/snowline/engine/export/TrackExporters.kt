package com.snowline.engine.export

import com.snowline.engine.model.SegmentType
import com.snowline.engine.model.SkiSession
import com.snowline.engine.model.TrackPoint
import com.snowline.engine.model.TrackSegment
import java.time.Instant
import java.util.Locale

/** Exports a [SkiSession] to standards-compliant GPX 1.1 XML. */
object GpxExporter {
    fun export(session: SkiSession, points: List<TrackPoint>): String {
        val sb = StringBuilder(points.size * 120 + 512)
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine(
            """<gpx version="1.1" creator="Snowline Android" xmlns="http://www.topografix.com/GPX/1/1" xmlns:sl="https://snowline.app/gpx/1">"""
        )
        sb.appendLine("  <metadata>")
        sb.appendLine("    <name>${xmlEscape(session.displayResortTitle)}</name>")
        sb.appendLine("    <time>${Instant.ofEpochMilli(session.startTimeMs)}</time>")
        sb.appendLine("    <extensions>")
        sb.appendLine("      <sl:verticalDropM>${fmt(session.totalVerticalDropM, 1)}</sl:verticalDropM>")
        sb.appendLine("      <sl:distance3dM>${fmt(session.totalDistance3dM, 1)}</sl:distance3dM>")
        sb.appendLine("      <sl:runs>${session.runCount}</sl:runs>")
        sb.appendLine("      <sl:maxSpeedMps>${fmt(session.maxSpeedMps, 2)}</sl:maxSpeedMps>")
        sb.appendLine("    </extensions>")
        sb.appendLine("  </metadata>")
        sb.appendLine("  <trk>")
        sb.appendLine("    <name>${xmlEscape(session.displayResortTitle)}</name>")
        sb.appendLine("    <type>alpine_skiing</type>")
        sb.appendLine("    <trkseg>")
        for (p in points) {
            sb.append("""      <trkpt lat="${fmt(p.latitude, 7)}" lon="${fmt(p.longitude, 7)}">""")
            sb.append("<ele>${fmt(p.altitudeMslM, 1)}</ele>")
            sb.append("<time>${Instant.ofEpochMilli(p.timestampMs)}</time>")
            sb.append("<extensions>")
            sb.append("<sl:speed>${fmt(p.speedMps, 2)}</sl:speed>")
            sb.append("<sl:slope>${fmt(p.slopeDeg, 1)}</sl:slope>")
            sb.append("<sl:state>${p.state.name}</sl:state>")
            sb.append("</extensions>")
            sb.appendLine("</trkpt>")
        }
        sb.appendLine("    </trkseg>")
        sb.appendLine("  </trk>")
        sb.appendLine("</gpx>")
        return sb.toString()
    }

    /** Exports multiple sessions into a single multi-track GPX 1.1 archive. */
    fun exportAll(items: List<Pair<SkiSession, List<TrackPoint>>>): String {
        val totalPts = items.sumOf { it.second.size }
        val sb = StringBuilder(totalPts * 120 + 512)
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine(
            """<gpx version="1.1" creator="Snowline Android" xmlns="http://www.topografix.com/GPX/1/1" xmlns:sl="https://snowline.app/gpx/1">"""
        )
        sb.appendLine("  <metadata>")
        sb.appendLine("    <name>Snowline Backup</name>")
        val firstTs = items.minOfOrNull { it.first.startTimeMs } ?: System.currentTimeMillis()
        sb.appendLine("    <time>${Instant.ofEpochMilli(firstTs)}</time>")
        sb.appendLine("  </metadata>")
        for ((session, points) in items) {
            if (points.isEmpty()) continue
            sb.appendLine("  <trk>")
            sb.appendLine("    <name>${xmlEscape(session.displayResortTitle)}</name>")
            sb.appendLine("    <type>alpine_skiing</type>")
            sb.appendLine("    <extensions>")
            sb.appendLine("      <sl:sessionId>${xmlEscape(session.id)}</sl:sessionId>")
            sb.appendLine("      <sl:verticalDropM>${fmt(session.totalVerticalDropM, 1)}</sl:verticalDropM>")
            sb.appendLine("      <sl:distance3dM>${fmt(session.totalDistance3dM, 1)}</sl:distance3dM>")
            sb.appendLine("      <sl:runs>${session.runCount}</sl:runs>")
            sb.appendLine("      <sl:maxSpeedMps>${fmt(session.maxSpeedMps, 2)}</sl:maxSpeedMps>")
            sb.appendLine("    </extensions>")
            sb.appendLine("    <trkseg>")
            for (p in points) {
                sb.append("""      <trkpt lat="${fmt(p.latitude, 7)}" lon="${fmt(p.longitude, 7)}">""")
                sb.append("<ele>${fmt(p.altitudeMslM, 1)}</ele>")
                sb.append("<time>${Instant.ofEpochMilli(p.timestampMs)}</time>")
                sb.append("<extensions>")
                sb.append("<sl:speed>${fmt(p.speedMps, 2)}</sl:speed>")
                sb.append("<sl:slope>${fmt(p.slopeDeg, 1)}</sl:slope>")
                sb.append("<sl:state>${p.state.name}</sl:state>")
                sb.append("</extensions>")
                sb.appendLine("</trkpt>")
            }
            sb.appendLine("    </trkseg>")
            sb.appendLine("  </trk>")
        }
        sb.appendLine("</gpx>")
        return sb.toString()
    }
}

/** Exports a [SkiSession] to 3D KML with color-coded run/lift placemarks for Google Earth. */
object KmlExporter {
    fun export(
        session: SkiSession,
        segments: List<TrackSegment>,
        points: List<TrackPoint>
    ): String {
        val sb = StringBuilder(points.size * 64 + 1024)
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<kml xmlns="http://www.opengis.net/kml/2.2">""")
        sb.appendLine("  <Document>")
        sb.appendLine("    <name>${xmlEscape(session.displayResortTitle)}</name>")
        sb.appendLine(
            """    <Style id="runStyle"><LineStyle><color>ffe6e15c</color><width>4</width></LineStyle></Style>"""
        )
        sb.appendLine(
            """    <Style id="liftStyle"><LineStyle><color>ff2f7aff</color><width>3</width></LineStyle></Style>"""
        )

        if (segments.isEmpty() && points.isNotEmpty()) {
            appendLinePlacemark(sb, "Full Track", "#runStyle", points)
        } else {
            for (seg in segments) {
                val segPoints = points.filter { it.timestampMs in seg.startTimeMs..seg.endTimeMs }
                if (segPoints.size < 2) continue
                val style = if (seg.type == SegmentType.LIFT_RIDE) "#liftStyle" else "#runStyle"
                val label = when {
                    !seg.matchedName.isNullOrBlank() -> "${seg.type.name} #${seg.index}: ${seg.matchedName}"
                    seg.type == SegmentType.LIFT_RIDE -> "Lift #${seg.index}"
                    else -> "Run #${seg.index}"
                }
                appendLinePlacemark(sb, label, style, segPoints)
            }
        }
        sb.appendLine("  </Document>")
        sb.appendLine("</kml>")
        return sb.toString()
    }

    private fun appendLinePlacemark(
        sb: StringBuilder,
        name: String,
        styleUrl: String,
        pts: List<TrackPoint>
    ) {
        sb.appendLine("    <Placemark>")
        sb.appendLine("      <name>${xmlEscape(name)}</name>")
        sb.appendLine("      <styleUrl>$styleUrl</styleUrl>")
        sb.appendLine("      <LineString>")
        sb.appendLine("        <altitudeMode>absolute</altitudeMode>")
        sb.append("        <coordinates>")
        for (p in pts) {
            sb.append("${fmt(p.longitude, 6)},${fmt(p.latitude, 6)},${fmt(p.altitudeMslM, 1)} ")
        }
        sb.appendLine("</coordinates>")
        sb.appendLine("      </LineString>")
        sb.appendLine("    </Placemark>")
    }
}

private fun fmt(v: Double, decimals: Int): String = String.format(Locale.US, "%.${decimals}f", v)
private fun fmt(v: Float, decimals: Int): String = String.format(Locale.US, "%.${decimals}f", v)

private fun xmlEscape(input: String): String =
    input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
