package com.snowline.engine.importer

import com.snowline.engine.model.ActivityState
import com.snowline.engine.model.SegmentType
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory

/** Raw point decoded from an imported GPX, KML, KMZ/SKIZ, or CSV log file. */
data class RawImportedPoint(
    val timestampMs: Long,
    val latitude: Double,
    val longitude: Double,
    val altitudeM: Float,
    val speedMps: Float? = null,
    val accuracyM: Float? = null,
    val bearingDeg: Float? = null,
    val stateHint: ActivityState? = null
)

/** Single logical track (`<trk>`, KML `<Placemark>`, or CSV table) inside an imported file. */
data class ParsedTrack(
    val title: String?,
    val points: List<RawImportedPoint>
)

/** Single pre-segmented ski run or lift ride from a SkiTracks `.skiz` archive. */
data class RawImportedSegment(
    val index: Int,
    val type: SegmentType,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val movingDurationSec: Long,
    val avgSpeedMps: Float,
    val maxSpeedMps: Float,
    val distance3dM: Float,
    val verticalDeltaM: Float,
    val avgSlopeDeg: Float,
    val maxSlopeDeg: Float,
    val minAltitudeM: Float,
    val maxAltitudeM: Float,
    val startAltitudeM: Float,
    val endAltitudeM: Float,
    val name: String?
)

/** Rich session-level metadata & metrics decoded from SkiTracks `Track.xml` and `Segment.csv`. */
data class SkizMetadata(
    val name: String? = null,
    val description: String? = null,
    val activity: String? = null,
    val conditions: String? = null,
    val weather: String? = null,
    val rating: Int? = null,
    val descentDistanceM: Float? = null,
    val ascentDistanceM: Float? = null,
    val totalDistanceM: Float? = null,
    val totalDescentM: Float? = null,
    val totalAscentM: Float? = null,
    val maxSpeedMps: Float? = null,
    val avgDescentSpeedMps: Float? = null,
    val avgAscentSpeedMps: Float? = null,
    val maxDescentSlopeDeg: Float? = null,
    val maxAltitudeM: Float? = null,
    val minAltitudeM: Float? = null,
    val segments: List<RawImportedSegment> = emptyList()
)

/** Parsed track file preserving separate tracks for multi-day backups. */
data class ParsedTrackFile(
    val title: String?,
    val format: String,
    val tracks: List<ParsedTrack>,
    val skizMetadata: SkizMetadata? = null
) {
    /** Flattened convenience view of all points across every track. */
    val points: List<RawImportedPoint>
        get() = tracks.flatMap { it.points }
}

/** Guards streaming decoders against runaway/corrupt files without buffering into RAM. */
private class BoundedInputStream(
    source: InputStream,
    private val maxBytes: Long
) : FilterInputStream(source) {
    private var bytesRead: Long = 0L

    override fun read(): Int {
        val b = super.read()
        if (b >= 0) {
            bytesRead++
            if (bytesRead > maxBytes) {
                throw IllegalArgumentException("Track file exceeds 250 MB limit.")
            }
        }
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = super.read(b, off, len)
        if (n > 0) {
            bytesRead += n
            if (bytesRead > maxBytes) {
                throw IllegalArgumentException("Track file exceeds 250 MB limit.")
            }
        }
        return n
    }
}

/** Prevents inner XML/CSV parsers from closing an active [ZipInputStream]. */
private class NonClosingInputStream(source: InputStream) : FilterInputStream(source) {
    override fun close() {
        // Leave underlying ZipInputStream open for closeEntry()
    }
}

/**
 * Sniffs file extension and magic bytes to stream-decode **GPX 1.0/1.1**, **KML** (including
 * `<gx:Track>`), **KMZ / SKIZ** (ZIP archives containing GPX/KML/CSV), and **CSV** logs
 * up to **250 MB** with minimal heap overhead while preserving separate `<trk>` / `<Placemark>` blocks.
 */
object TrackFileDecoder {
    const val MAX_IMPORT_BYTES: Long = 250L * 1024L * 1024L

    fun decode(bytes: ByteArray, fileName: String? = null): ParsedTrackFile {
        if (bytes.isEmpty()) {
            throw IllegalArgumentException("The selected file is empty.")
        }
        return decode(ByteArrayInputStream(bytes), fileName)
    }

    fun decode(input: InputStream, fileName: String? = null): ParsedTrackFile {
        val bounded = BoundedInputStream(input, MAX_IMPORT_BYTES)
        val buffered = BufferedInputStream(bounded, 16 * 1024)
        buffered.mark(2048)

        val sniffBuf = ByteArray(1024)
        val sniffLen = readUpTo(buffered, sniffBuf)
        if (sniffLen <= 0) {
            throw IllegalArgumentException("The selected file is empty.")
        }
        buffered.reset()

        val lowerName = fileName?.lowercase(Locale.US).orEmpty()

        if (isZipBytes(sniffBuf, sniffLen) ||
            lowerName.endsWith(".kmz") ||
            lowerName.endsWith(".skiz") ||
            lowerName.endsWith(".zip")
        ) {
            return decodeZipArchive(buffered, lowerName)
        }

        skipUtf8Bom(buffered)

        val head = String(sniffBuf, 0, sniffLen, StandardCharsets.UTF_8)
            .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            .lowercase(Locale.US)

        return when {
            lowerName.endsWith(".gpx") || head.contains("<gpx") -> GpxParser.parse(buffered)
            lowerName.endsWith(".kml") || head.contains("<kml") -> KmlParser.parse(buffered)
            lowerName.endsWith(".csv") || looksLikeCsv(head) -> CsvTrackParser.parse(buffered, fileName)
            else -> throw IllegalArgumentException(
                "Unsupported log format${fileName?.let { " ($it)" } ?: ""}. Supported: GPX, KML, KMZ, SKIZ, CSV."
            )
        }
    }

    private fun decodeZipArchive(input: InputStream, lowerArchiveName: String): ParsedTrackFile {
        var fallbackParsed: ParsedTrackFile? = null
        var skizTrackXml: SkizMetadata? = null
        var skizNodes: List<RawImportedPoint>? = null
        var skizSegments: List<RawImportedSegment> = emptyList()

        ZipInputStream(input).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (!entry.isDirectory) {
                    val baseName = entry.name.substringAfterLast('/').lowercase(Locale.US)
                    val name = entry.name.lowercase(Locale.US)
                    when {
                        baseName == "track.xml" -> {
                            skizTrackXml = runCatching {
                                SkizArchiveParser.parseTrackXml(NonClosingInputStream(zis))
                            }.getOrNull()
                        }
                        baseName == "nodes.csv" -> {
                            skizNodes = runCatching {
                                SkizArchiveParser.parseNodesCsv(NonClosingInputStream(zis))
                            }.getOrNull()
                        }
                        baseName == "segment.csv" -> {
                            skizSegments = runCatching {
                                SkizArchiveParser.parseSegmentsCsv(NonClosingInputStream(zis))
                            }.getOrDefault(emptyList())
                        }
                        baseName == "photos.csv" -> {
                            // SkiTracks metadata file (may be empty); skip without failing archive decode
                        }
                        name.endsWith(".gpx") || name.endsWith(".kml") || name.endsWith(".csv") -> {
                            val isPreferred = name.endsWith(".gpx") || name.endsWith("doc.kml")
                            if (isPreferred || fallbackParsed == null) {
                                val parsed = runCatching {
                                    decode(NonClosingInputStream(zis), entry.name)
                                }.getOrNull()
                                if (parsed != null) {
                                    if (isPreferred) {
                                        zis.closeEntry()
                                        return wrapArchiveLabel(parsed, lowerArchiveName)
                                    }
                                    fallbackParsed = parsed
                                }
                            }
                        }
                    }
                }
                zis.closeEntry()
            }
        }

        val nodes = skizNodes
        if (!nodes.isNullOrEmpty()) {
            val meta = (skizTrackXml ?: SkizMetadata()).copy(segments = skizSegments)
            val title = meta.description?.takeIf { it.isNotBlank() }
                ?: meta.name?.takeIf { it.isNotBlank() }
            return ParsedTrackFile(
                title = title,
                format = "SKIZ (SkiTracks)",
                tracks = listOf(ParsedTrack(title = title, points = nodes)),
                skizMetadata = meta
            )
        }

        val result = fallbackParsed
            ?: throw IllegalArgumentException("Archive contains no GPX, KML, SKIZ, or CSV track file.")
        return wrapArchiveLabel(result, lowerArchiveName)
    }

    private fun wrapArchiveLabel(parsed: ParsedTrackFile, lowerArchiveName: String): ParsedTrackFile {
        val label = when {
            lowerArchiveName.endsWith(".skiz") -> "SKIZ (${parsed.format})"
            lowerArchiveName.endsWith(".kmz") -> "KMZ (${parsed.format})"
            else -> "ZIP (${parsed.format})"
        }
        return parsed.copy(format = label)
    }

    private fun readUpTo(input: InputStream, dest: ByteArray): Int {
        var total = 0
        while (total < dest.size) {
            val n = input.read(dest, total, dest.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun skipUtf8Bom(buffered: BufferedInputStream) {
        buffered.mark(3)
        val b0 = buffered.read()
        val b1 = buffered.read()
        val b2 = buffered.read()
        if (!(b0 == 0xEF && b1 == 0xBB && b2 == 0xBF)) {
            buffered.reset()
        }
    }

    private fun isZipBytes(bytes: ByteArray, len: Int): Boolean =
        len >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()

    private fun looksLikeCsv(text: String): Boolean {
        val firstLine = text.lineSequence().firstOrNull()?.lowercase(Locale.US) ?: return false
        return firstLine.contains(',') &&
            (firstLine.contains("lat") && (firstLine.contains("lon") || firstLine.contains("lng")))
    }
}

/**
 * Streaming SAX parser for GPX 1.0 and 1.1 files.
 * Preserves each `<trk>` block as its own [ParsedTrack] so multi-day backups stay cleanly separated.
 */
object GpxParser {
    fun parse(xml: String): ParsedTrackFile =
        parse(ByteArrayInputStream(xml.toByteArray(StandardCharsets.UTF_8)))

    fun parse(input: InputStream): ParsedTrackFile {
        val tracks = ArrayList<ParsedTrack>()
        var currentPoints = ArrayList<RawImportedPoint>(512)
        val looseRoutePoints = ArrayList<RawImportedPoint>()

        var fileTitle: String? = null
        var currentTrackTitle: String? = null
        var inMetadata = false
        var inAuthor = false
        var inTrk = false
        var inTrkPt = false
        var inRtePt = false

        var curLat = Double.NaN
        var curLon = Double.NaN
        var curAlt = Float.NaN
        var curTimeMs: Long? = null
        var curSpeed: Float? = null
        var curAccuracy: Float? = null
        var curBearing: Float? = null
        var curState: ActivityState? = null
        var fallbackTs = Instant.now().toEpochMilli()
        val textBuf = StringBuilder(64)

        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String?, attrs: Attributes?) {
                val tag = (localName?.takeIf { it.isNotEmpty() } ?: qName.orEmpty())
                    .substringAfter(':')
                    .lowercase(Locale.US)
                textBuf.setLength(0)
                when (tag) {
                    "metadata" -> inMetadata = true
                    "author" -> inAuthor = true
                    "trk" -> {
                        inTrk = true
                        currentTrackTitle = null
                        currentPoints = ArrayList(512)
                    }
                    "trkpt" -> {
                        inTrkPt = true
                        curLat = attrs?.getValue("lat")?.toDoubleOrNull() ?: Double.NaN
                        curLon = attrs?.getValue("lon")?.toDoubleOrNull() ?: Double.NaN
                        curAlt = Float.NaN
                        curTimeMs = null
                        curSpeed = null
                        curAccuracy = null
                        curBearing = null
                        curState = null
                    }
                    "rtept" -> {
                        inRtePt = true
                        curLat = attrs?.getValue("lat")?.toDoubleOrNull() ?: Double.NaN
                        curLon = attrs?.getValue("lon")?.toDoubleOrNull() ?: Double.NaN
                        curAlt = Float.NaN
                        curTimeMs = null
                        curSpeed = null
                        curAccuracy = null
                        curBearing = null
                        curState = null
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                textBuf.append(ch, start, length)
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = (localName?.takeIf { it.isNotEmpty() } ?: qName.orEmpty())
                    .substringAfter(':')
                    .lowercase(Locale.US)
                val value = textBuf.toString().trim()
                val inPt = inTrkPt || inRtePt
                when (tag) {
                    "metadata" -> inMetadata = false
                    "author" -> inAuthor = false
                    "name" -> {
                        if (!inPt && !inAuthor && value.isNotEmpty()) {
                            if (inTrk && currentTrackTitle.isNullOrBlank()) {
                                currentTrackTitle = value
                            } else if (inMetadata && fileTitle.isNullOrBlank()) {
                                fileTitle = value
                            }
                        }
                    }
                    "ele" -> if (inPt) curAlt = value.toFloatOrNull() ?: Float.NaN
                    "time" -> if (inPt) curTimeMs = parseIsoTimestampMs(value)
                    "speed" -> if (inPt) curSpeed = value.toFloatOrNull()
                    "accuracy" -> if (inPt) curAccuracy = value.toFloatOrNull()
                    "bearing", "course" -> if (inPt) curBearing = value.toFloatOrNull()
                    "state" -> if (inPt) curState = runCatching { ActivityState.valueOf(value.uppercase(Locale.US)) }.getOrNull()
                    "trkpt" -> {
                        if (inTrkPt && curLat in -90.0..90.0 && curLon in -180.0..180.0) {
                            val ts = curTimeMs ?: fallbackTs.also { fallbackTs += 1_000L }
                            if (curTimeMs != null) fallbackTs = ts + 1_000L
                            val pt = RawImportedPoint(
                                timestampMs = ts,
                                latitude = curLat,
                                longitude = curLon,
                                altitudeM = if (curAlt.isFinite()) curAlt else 0f,
                                speedMps = curSpeed?.takeIf { it.isFinite() && it >= 0f },
                                accuracyM = curAccuracy?.takeIf { it.isFinite() && it > 0f },
                                bearingDeg = curBearing?.takeIf { it.isFinite() },
                                stateHint = curState
                            )
                            if (inTrk) currentPoints.add(pt) else looseRoutePoints.add(pt)
                        }
                        inTrkPt = false
                    }
                    "rtept" -> {
                        if (inRtePt && curLat in -90.0..90.0 && curLon in -180.0..180.0) {
                            val ts = curTimeMs ?: fallbackTs.also { fallbackTs += 1_000L }
                            if (curTimeMs != null) fallbackTs = ts + 1_000L
                            looseRoutePoints.add(
                                RawImportedPoint(
                                    timestampMs = ts,
                                    latitude = curLat,
                                    longitude = curLon,
                                    altitudeM = if (curAlt.isFinite()) curAlt else 0f,
                                    speedMps = curSpeed?.takeIf { it.isFinite() && it >= 0f },
                                    accuracyM = curAccuracy?.takeIf { it.isFinite() && it > 0f },
                                    bearingDeg = curBearing?.takeIf { it.isFinite() },
                                    stateHint = curState
                                )
                            )
                        }
                        inRtePt = false
                    }
                    "trk" -> {
                        if (currentPoints.isNotEmpty()) {
                            tracks.add(ParsedTrack(title = currentTrackTitle ?: fileTitle, points = currentPoints))
                        }
                        inTrk = false
                        currentTrackTitle = null
                    }
                }
            }
        }

        safeSaxParse(input, handler)
        if (tracks.isEmpty() && looseRoutePoints.isNotEmpty()) {
            tracks.add(ParsedTrack(title = fileTitle, points = looseRoutePoints))
        }
        if (tracks.isEmpty()) {
            throw IllegalArgumentException("No trackpoints (<trkpt>) found in GPX file.")
        }
        return ParsedTrackFile(title = fileTitle ?: tracks.first().title, format = "GPX", tracks = tracks)
    }
}

/**
 * Streaming SAX parser for KML `<LineString>` and Google Earth `<gx:Track>` files.
 * Preserves each `<Placemark>` track as its own [ParsedTrack].
 */
object KmlParser {
    fun parse(xml: String): ParsedTrackFile =
        parse(ByteArrayInputStream(xml.toByteArray(StandardCharsets.UTF_8)))

    fun parse(input: InputStream): ParsedTrackFile {
        val tracks = ArrayList<ParsedTrack>()
        var currentPoints = ArrayList<RawImportedPoint>(512)
        val gxWhens = ArrayList<Long>()
        val gxCoords = ArrayList<Triple<Double, Double, Float>>()

        var fileTitle: String? = null
        var placemarkTitle: String? = null
        var inDocument = false
        var inPlacemark = false
        var inGxTrack = false
        var inLineString = false
        var fallbackTs = Instant.now().toEpochMilli()
        val textBuf = StringBuilder(256)

        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String?, attrs: Attributes?) {
                val raw = (qName ?: localName.orEmpty()).lowercase(Locale.US)
                textBuf.setLength(0)
                when {
                    raw == "document" -> inDocument = true
                    raw == "placemark" -> {
                        inPlacemark = true
                        placemarkTitle = null
                        currentPoints = ArrayList(256)
                    }
                    raw == "gx:track" || raw == "track" -> {
                        inGxTrack = true
                        gxWhens.clear()
                        gxCoords.clear()
                    }
                    raw == "linestring" -> inLineString = true
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                textBuf.append(ch, start, length)
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val raw = (qName ?: localName.orEmpty()).lowercase(Locale.US)
                val value = textBuf.toString().trim()
                when {
                    raw == "document" -> inDocument = false
                    raw == "name" && value.isNotEmpty() -> {
                        if (inPlacemark && placemarkTitle.isNullOrBlank()) {
                            placemarkTitle = value
                        } else if (inDocument && fileTitle.isNullOrBlank()) {
                            fileTitle = value
                        }
                    }
                    raw == "when" && inGxTrack -> {
                        parseIsoTimestampMs(value)?.let { gxWhens.add(it) }
                    }
                    (raw == "gx:coord" || raw == "coord") && inGxTrack -> {
                        val parts = value.split(Regex("\\s+"))
                        if (parts.size >= 2) {
                            val lon = parts[0].toDoubleOrNull()
                            val lat = parts[1].toDoubleOrNull()
                            val alt = parts.getOrNull(2)?.toFloatOrNull() ?: 0f
                            if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
                                gxCoords.add(Triple(lat, lon, alt))
                            }
                        }
                    }
                    raw == "gx:track" || raw == "track" -> {
                        for (i in gxCoords.indices) {
                            val (lat, lon, alt) = gxCoords[i]
                            val ts = gxWhens.getOrNull(i) ?: fallbackTs.also { fallbackTs += 1_000L }
                            currentPoints.add(RawImportedPoint(ts, lat, lon, alt))
                        }
                        inGxTrack = false
                    }
                    raw == "coordinates" && inLineString -> {
                        val tokens = value.split(Regex("\\s+"))
                        for (tok in tokens) {
                            if (tok.isBlank()) continue
                            val parts = tok.split(',')
                            if (parts.size >= 2) {
                                val lon = parts[0].toDoubleOrNull()
                                val lat = parts[1].toDoubleOrNull()
                                val alt = parts.getOrNull(2)?.toFloatOrNull() ?: 0f
                                if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
                                    currentPoints.add(RawImportedPoint(fallbackTs, lat, lon, alt))
                                    fallbackTs += 1_000L
                                }
                            }
                        }
                    }
                    raw == "linestring" -> inLineString = false
                    raw == "placemark" -> {
                        if (currentPoints.size >= 2) {
                            tracks.add(ParsedTrack(title = placemarkTitle ?: fileTitle, points = currentPoints))
                        }
                        inPlacemark = false
                    }
                }
            }
        }

        safeSaxParse(input, handler)
        if (tracks.isEmpty()) {
            throw IllegalArgumentException("No coordinates found in KML file.")
        }
        return ParsedTrackFile(title = fileTitle ?: tracks.first().title, format = "KML", tracks = tracks)
    }
}

/** Header-aware streaming CSV track parser supporting lat/lon/altitude/time/speed columns. */
object CsvTrackParser {
    fun parse(csv: String, fileName: String? = null): ParsedTrackFile =
        parse(ByteArrayInputStream(csv.toByteArray(StandardCharsets.UTF_8)), fileName)

    fun parse(input: InputStream, fileName: String? = null): ParsedTrackFile {
        val reader = BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8))
        var headerLine: String? = null
        while (true) {
            val l = reader.readLine() ?: break
            val trimmed = l.trim()
            if (trimmed.isNotEmpty()) {
                headerLine = trimmed
                break
            }
        }
        if (headerLine == null) {
            throw IllegalArgumentException("CSV file must include a header row and track rows.")
        }

        val headers = headerLine.split(',').map { it.trim().lowercase(Locale.US) }
        val latIdx = headers.indexOfFirst { it == "lat" || it == "latitude" }
        val lonIdx = headers.indexOfFirst { it == "lon" || it == "lng" || it == "longitude" }
        val altIdx = headers.indexOfFirst { it.startsWith("ele") || it.startsWith("alt") }
        val timeIdx = headers.indexOfFirst { it.startsWith("time") || it.startsWith("date") || it == "timestamp" }
        val speedIdx = headers.indexOfFirst { it.startsWith("speed") }

        if (latIdx < 0 || lonIdx < 0) {
            throw IllegalArgumentException("CSV header must contain latitude and longitude columns.")
        }

        val points = ArrayList<RawImportedPoint>(1024)
        var fallbackTs = Instant.now().toEpochMilli()
        while (true) {
            val rawLine = reader.readLine() ?: break
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val cols = line.split(',').map { it.trim() }
            val lat = cols.getOrNull(latIdx)?.toDoubleOrNull() ?: continue
            val lon = cols.getOrNull(lonIdx)?.toDoubleOrNull() ?: continue
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
            val alt = cols.getOrNull(altIdx)?.toFloatOrNull() ?: 0f
            val rawTime = cols.getOrNull(timeIdx)
            val ts = rawTime?.toLongOrNull()?.let { if (it < 10_000_000_000L) it * 1000L else it }
                ?: rawTime?.let { parseIsoTimestampMs(it) }
                ?: fallbackTs.also { fallbackTs += 1_000L }
            val spd = cols.getOrNull(speedIdx)?.toFloatOrNull()?.takeIf { it.isFinite() && it >= 0f }
            points.add(RawImportedPoint(ts, lat, lon, alt, spd))
        }

        if (points.isEmpty()) {
            throw IllegalArgumentException("No valid track rows found in CSV file.")
        }
        val title = fileName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
        return ParsedTrackFile(
            title = title,
            format = "CSV",
            tracks = listOf(ParsedTrack(title = title, points = points))
        )
    }
}

private fun safeSaxParse(input: InputStream, handler: DefaultHandler) {
    val factory = SAXParserFactory.newInstance().apply {
        isNamespaceAware = false
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    }
    val source = InputSource(input).apply {
        encoding = StandardCharsets.UTF_8.name()
    }
    factory.newSAXParser().parse(source, handler)
}

internal fun parseIsoTimestampMs(raw: String): Long? {
    if (raw.isBlank()) return null
    return runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(raw).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
}

/**
 * Native streaming decoder for SkiTracks `.skiz` archives (`Track.xml`, headerless
 * 8-column `Nodes.csv`, and 22-column `Segment.csv`).
 */
object SkizArchiveParser {

    fun parseTrackXml(input: InputStream): SkizMetadata {
        var name: String? = null
        var description: String? = null
        var activity: String? = null
        var conditions: String? = null
        var weather: String? = null
        var rating: Int? = null

        var maxSpeed: Float? = null
        var maxDescentSpeed: Float? = null
        var maxDescentSlope: Float? = null
        var totalAscent: Float? = null
        var totalDescent: Float? = null
        var maxAltitude: Float? = null
        var minAltitude: Float? = null
        var totalDistance: Float? = null
        var descentDistance: Float? = null
        var ascentDistance: Float? = null
        var avgDescentSpeed: Float? = null
        var avgAscentSpeed: Float? = null

        val textBuf = StringBuilder(32)
        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String?, attrs: Attributes?) {
                val tag = (localName?.takeIf { it.isNotEmpty() } ?: qName.orEmpty()).lowercase(Locale.US)
                textBuf.setLength(0)
                if (tag == "track" && attrs != null) {
                    name = attrs.getValue("name")?.takeIf { it.isNotBlank() }
                    description = attrs.getValue("description")?.takeIf { it.isNotBlank() }
                    activity = attrs.getValue("activity")?.takeIf { it.isNotBlank() }
                    conditions = attrs.getValue("conditions")?.takeIf { it.isNotBlank() }
                    weather = attrs.getValue("weather")?.takeIf { it.isNotBlank() }
                    rating = attrs.getValue("rating")?.toIntOrNull()?.takeIf { it in 1..5 }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                textBuf.append(ch, start, length)
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = (localName?.takeIf { it.isNotEmpty() } ?: qName.orEmpty()).lowercase(Locale.US)
                val v = textBuf.toString().trim().toFloatOrNull()?.takeIf { it.isFinite() } ?: return
                when (tag) {
                    "maxspeed" -> maxSpeed = v
                    "maxdescentspeed" -> maxDescentSpeed = v
                    "maxdescentsteepness" -> maxDescentSlope = v
                    "totalascent" -> totalAscent = v
                    "totaldescent" -> totalDescent = v
                    "maxaltitude" -> maxAltitude = v
                    "minaltitude" -> minAltitude = v
                    "distance" -> totalDistance = v
                    "descentdistance" -> descentDistance = v
                    "ascentdistance" -> ascentDistance = v
                    "averagedescentspeed" -> avgDescentSpeed = v
                    "averageascentspeed" -> avgAscentSpeed = v
                }
            }
        }

        safeSaxParse(input, handler)
        return SkizMetadata(
            name = name,
            description = description,
            activity = activity,
            conditions = conditions,
            weather = weather,
            rating = rating,
            descentDistanceM = descentDistance,
            ascentDistanceM = ascentDistance,
            totalDistanceM = totalDistance,
            totalDescentM = totalDescent,
            totalAscentM = totalAscent,
            maxSpeedMps = maxDescentSpeed ?: maxSpeed,
            avgDescentSpeedMps = avgDescentSpeed,
            avgAscentSpeedMps = avgAscentSpeed,
            maxDescentSlopeDeg = maxDescentSlope,
            maxAltitudeM = maxAltitude,
            minAltitudeM = minAltitude
        )
    }

    /**
     * Headerless 8-column `Nodes.csv`:
     * `epochSec, lat, lon, altM, bearingDeg, speedMps, accuracyM, reserved`
     */
    fun parseNodesCsv(input: InputStream): List<RawImportedPoint> {
        val reader = BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8))
        val points = ArrayList<RawImportedPoint>(2048)
        while (true) {
            val raw = reader.readLine() ?: break
            val line = raw.trim()
            if (line.isEmpty()) continue
            val cols = line.split(',')
            if (cols.size < 4) continue
            val epochSec = cols[0].toDoubleOrNull() ?: continue
            val lat = cols[1].toDoubleOrNull() ?: continue
            val lon = cols[2].toDoubleOrNull() ?: continue
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
            val alt = cols[3].toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
            val bearing = cols.getOrNull(4)?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
            val speed = cols.getOrNull(5)?.toFloatOrNull()?.takeIf { it.isFinite() && it >= 0f }
            val accuracy = cols.getOrNull(6)?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
            points.add(
                RawImportedPoint(
                    timestampMs = (epochSec * 1000.0).toLong(),
                    latitude = lat,
                    longitude = lon,
                    altitudeM = alt,
                    speedMps = speed,
                    accuracyM = accuracy,
                    bearingDeg = bearing
                )
            )
        }
        return points
    }

    /**
     * 22-column `Segment.csv` (first line is schema version integer, e.g. `4`):
     * `startSec, endSec, typeCode, ?, index0, name, ?, typeLabel, ?, ?, ?, movingDurSec,
     * avgSpeedMps, dist3dM, vertDeltaM, maxSpeedMps, avgSlopeDeg, maxSlopeDeg,
     * minAltM, maxAltM, startAltM, endAltM`
     */
    fun parseSegmentsCsv(input: InputStream): List<RawImportedSegment> {
        val reader = BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8))
        val out = ArrayList<RawImportedSegment>(32)
        while (true) {
            val raw = reader.readLine() ?: break
            val line = raw.trim()
            if (line.isEmpty()) continue
            val cols = line.split(',')
            // Skip version header row (e.g. "4")
            if (cols.size < 18) continue
            val startSec = cols[0].toDoubleOrNull() ?: continue
            val endSec = cols[1].toDoubleOrNull() ?: continue
            val typeCode = cols[2].trim()
            val typeLabel = cols.getOrNull(7)?.trim()?.lowercase(Locale.US).orEmpty()
            val segType = when {
                typeCode == "8" || typeLabel == "ski_run" -> SegmentType.SKI_RUN
                typeCode == "10" || typeLabel == "ski_lift" -> SegmentType.LIFT_RIDE
                else -> SegmentType.TRANSIT
            }
            val rawIdx = cols.getOrNull(4)?.toIntOrNull() ?: out.size
            val name = cols.getOrNull(5)?.trim()?.takeIf { it.isNotEmpty() }
            val movingDurSec = cols.getOrNull(11)?.toDoubleOrNull()?.toLong()?.coerceAtLeast(0L)
                ?: ((endSec - startSec).toLong().coerceAtLeast(0L))
            val avgSpeed = cols.getOrNull(12)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
            val dist = cols.getOrNull(13)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
            val vertDelta = cols.getOrNull(14)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
            val maxSpeed = cols.getOrNull(15)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
            val avgSlope = cols.getOrNull(16)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
            val maxSlope = cols.getOrNull(17)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
            val minAlt = cols.getOrNull(18)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
            val maxAlt = cols.getOrNull(19)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
            val startAlt = cols.getOrNull(20)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: maxAlt
            val endAlt = cols.getOrNull(21)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: minAlt

            out.add(
                RawImportedSegment(
                    index = rawIdx + 1,
                    type = segType,
                    startTimeMs = (startSec * 1000.0).toLong(),
                    endTimeMs = (endSec * 1000.0).toLong(),
                    movingDurationSec = movingDurSec,
                    avgSpeedMps = avgSpeed,
                    maxSpeedMps = maxSpeed,
                    distance3dM = dist,
                    verticalDeltaM = vertDelta,
                    avgSlopeDeg = avgSlope,
                    maxSlopeDeg = maxSlope,
                    minAltitudeM = minAlt,
                    maxAltitudeM = maxAlt,
                    startAltitudeM = startAlt,
                    endAltitudeM = endAlt,
                    name = name
                )
            )
        }
        return out
    }
}
