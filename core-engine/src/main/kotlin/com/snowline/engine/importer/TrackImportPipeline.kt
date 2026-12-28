package com.snowline.engine.importer

import com.snowline.engine.model.ActivityState
import com.snowline.engine.model.ResortMatch
import com.snowline.engine.model.ResortPack
import com.snowline.engine.model.SkiSession
import com.snowline.engine.model.TrackPoint
import com.snowline.engine.model.TrackSegment
import com.snowline.engine.resort.PisteMatcher
import com.snowline.engine.resort.SpatialResortIndex
import com.snowline.engine.tracking.RunSegmentationEngine
import com.snowline.engine.util.GeoMath
import com.snowline.engine.util.TimedFloatWindow
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** Full ski-day reconstruction produced from an imported log file or track. */
data class ImportedSessionResult(
    val session: SkiSession,
    val segments: List<TrackSegment>,
    val points: List<TrackPoint>,
    val resortMatch: ResortMatch,
    val format: String
)

/**
 * Converts a [ParsedTrackFile] into one or more ski-segmented [ImportedSessionResult]s.
 *
 * Automatically separates multi-day and multi-session backups:
 * - Each GPX `<trk>` or KML `<Placemark>` starts as its own track.
 * - Any track is further split whenever consecutive points have a **gap >= 4 hours**
 *   (separates distinct days and morning vs. evening sessions) OR cross a **calendar date**
 *   with a **gap >= 2 hours** (preserves late-night runs crossing midnight).
 * - Filters gross GPS accuracy outliers (`accuracyM > 35 m`) when accuracy metadata exists.
 */
object TrackImportPipeline {
    private const val MAX_PLAUSIBLE_SPEED_MPS = 55f
    private const val MAX_GOOD_ACCURACY_M = 35f
    private const val SPLIT_GAP_MS = 4L * 60L * 60L * 1000L // 4 hours
    private const val DATE_CHANGE_SPLIT_GAP_MS = 2L * 60L * 60L * 1000L // 2 hours

    suspend fun process(
        parsed: ParsedTrackFile,
        resortIndex: SpatialResortIndex,
        packProvider: suspend (String) -> ResortPack?,
        sessionId: String = UUID.randomUUID().toString()
    ): ImportedSessionResult =
        processAll(parsed, resortIndex, packProvider, zoneId = ZoneId.systemDefault())
            .firstOrNull()
            ?.let { it.copy(session = it.session.copy(id = sessionId), segments = it.segments.map { seg -> seg.copy(sessionId = sessionId) }) }
            ?: throw IllegalArgumentException("Log file needs at least 2 valid trackpoints to import.")

    suspend fun processAll(
        parsed: ParsedTrackFile,
        resortIndex: SpatialResortIndex,
        packProvider: suspend (String) -> ResortPack?,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<ImportedSessionResult> {
        val candidateTracks = ArrayList<Pair<String?, List<RawImportedPoint>>>()
        for (track in parsed.tracks) {
            val cleaned = track.points
                .filter {
                    it.latitude in -90.0..90.0 &&
                        it.longitude in -180.0..180.0 &&
                        (it.accuracyM == null || it.accuracyM <= MAX_GOOD_ACCURACY_M)
                }
                .sortedBy { it.timestampMs }
            if (cleaned.size < 2) continue
            val splits = splitBySessionGap(cleaned, zoneId)
            for (slice in splits) {
                if (slice.size >= 2) {
                    candidateTracks.add((track.title ?: parsed.title) to slice)
                }
            }
        }

        // Ignore tiny stray fragments (<5 points) if substantial ski sessions exist
        val hasSubstantial = candidateTracks.any { it.second.size >= 5 }
        val filteredTracks = if (hasSubstantial) {
            candidateTracks.filter { it.second.size >= 5 }
        } else {
            candidateTracks
        }

        if (filteredTracks.isEmpty()) {
            throw IllegalArgumentException("Log file needs at least 2 valid trackpoints to import.")
        }

        val results = ArrayList<ImportedSessionResult>(filteredTracks.size)
        for ((title, pts) in filteredTracks) {
            results.add(
                processSingleSession(
                    title = title,
                    format = parsed.format,
                    sorted = pts,
                    resortIndex = resortIndex,
                    packProvider = packProvider,
                    sessionId = UUID.randomUUID().toString()
                )
            )
        }
        return results.sortedByDescending { it.session.startTimeMs }
    }

    private fun splitBySessionGap(
        sorted: List<RawImportedPoint>,
        zoneId: ZoneId
    ): List<List<RawImportedPoint>> {
        val out = ArrayList<List<RawImportedPoint>>()
        var start = 0
        for (i in 1 until sorted.size) {
            val prev = sorted[i - 1]
            val curr = sorted[i]
            val gapMs = curr.timestampMs - prev.timestampMs
            val isLongGap = gapMs >= SPLIT_GAP_MS
            val isNewDayAfterBreak = gapMs >= DATE_CHANGE_SPLIT_GAP_MS &&
                Instant.ofEpochMilli(prev.timestampMs).atZone(zoneId).toLocalDate() !=
                Instant.ofEpochMilli(curr.timestampMs).atZone(zoneId).toLocalDate()

            if (isLongGap || isNewDayAfterBreak) {
                out.add(sorted.subList(start, i))
                start = i
            }
        }
        out.add(sorted.subList(start, sorted.size))
        return out
    }

    private suspend fun processSingleSession(
        title: String?,
        format: String,
        sorted: List<RawImportedPoint>,
        resortIndex: SpatialResortIndex,
        packProvider: suspend (String) -> ResortPack?,
        sessionId: String
    ): ImportedSessionResult {
        // Light 5-point moving average on raw elevation to suppress GPS altitude jitter
        val smoothedAlt = FloatArray(sorted.size)
        for (i in sorted.indices) {
            val from = (i - 2).coerceAtLeast(0)
            val to = (i + 2).coerceAtMost(sorted.lastIndex)
            var sum = 0.0
            var count = 0
            for (j in from..to) {
                val a = sorted[j].altitudeM
                if (a.isFinite()) {
                    sum += a
                    count++
                }
            }
            smoothedAlt[i] = if (count > 0) (sum / count).toFloat() else 0f
        }

        // Detect resort offline using median coordinate of the session
        val sortedLats = sorted.map { it.latitude }.sorted()
        val sortedLons = sorted.map { it.longitude }.sorted()
        val midLat = sortedLats[sortedLats.size / 2]
        val midLon = sortedLons[sortedLons.size / 2]
        val resortMatch = resortIndex.findResort(midLat, midLon)
        val resort = resortMatch.resort
        val resortPack = resort?.id?.let { packProvider(it) }

        val displayName = when {
            resort != null -> resort.name
            !title.isNullOrBlank() && !title.equals("track", ignoreCase = true) -> title
            else -> resortMatch.displayName
        }

        val segEngine = RunSegmentationEngine()
        segEngine.startSession(sessionId = sessionId, startTimeMs = sorted.first().timestampMs)
        segEngine.updateResort(
            resortId = resort?.id,
            resortName = displayName,
            parentArea = resort?.parentArea,
            country = resort?.country
        )

        val speedWindow = TimedFloatWindow(capacity = 16)
        val outPoints = ArrayList<TrackPoint>(sorted.size)

        for (i in sorted.indices) {
            val raw = sorted[i]
            val alt = smoothedAlt[i]
            val prev = if (i > 0) sorted[i - 1] else null
            val prevAlt = if (i > 0) smoothedAlt[i - 1] else alt

            val dtSec = if (prev != null) ((raw.timestampMs - prev.timestampMs).coerceAtLeast(1L) / 1000.0) else 1.0
            val horizDistM = if (prev != null) {
                GeoMath.haversineMeters(prev.latitude, prev.longitude, raw.latitude, raw.longitude)
            } else {
                0.0
            }
            val derivedSpeed = (horizDistM / dtSec).toFloat().coerceIn(0f, MAX_PLAUSIBLE_SPEED_MPS)
            val instSpeed = raw.speedMps?.takeIf { it in 0f..MAX_PLAUSIBLE_SPEED_MPS } ?: derivedSpeed
            speedWindow.add(raw.timestampMs, instSpeed)
            val smoothSpeed = speedWindow.meanSince(raw.timestampMs, windowMs = 3_000L)

            val vz = if (prev != null) ((alt - prevAlt) / dtSec.toFloat()).coerceIn(-30f, 15f) else 0f
            val bearing = raw.bearingDeg ?: if (prev != null && horizDistM > 1.0) {
                GeoMath.bearingDegrees(prev.latitude, prev.longitude, raw.latitude, raw.longitude).toFloat()
            } else {
                0f
            }
            val slopeDeg = if (prev != null) {
                GeoMath.slopePitchDegrees(horizDistM, (alt - prevAlt).toDouble())
            } else {
                0f
            }

            val tp = TrackPoint(
                timestampMs = raw.timestampMs,
                latitude = raw.latitude,
                longitude = raw.longitude,
                altitudeMslM = alt,
                rawGpsAltitudeM = raw.altitudeM,
                baroPressureHpa = Float.NaN,
                speedMps = smoothSpeed,
                verticalSpeedMps = vz,
                bearingDeg = bearing,
                accuracyM = raw.accuracyM ?: 5f,
                slopeDeg = slopeDeg,
                turnGForce = 1f,
                state = raw.stateHint ?: ActivityState.STATIONARY
            )
            val vibHint = when {
                smoothSpeed >= 2.5f && vz <= -0.4f -> 2.1f
                smoothSpeed < 0.5f -> 0.1f
                else -> 0.8f
            }
            val update = segEngine.processPoint(tp, imuVibrationRms = vibHint, totalJumpCount = 0)
            outPoints.add(tp.copy(state = update.state))
        }

        val (finalSession, rawSegments) = segEngine.finishSession(sorted.last().timestampMs)
        val matchedSegments = rawSegments.map { seg ->
            if (resortPack != null) {
                val segPts = outPoints.filter { it.timestampMs in seg.startTimeMs..seg.endTimeMs }
                val match = PisteMatcher.matchSegment(seg.type, segPts, resortPack)
                seg.copy(
                    matchedName = match.matchedName,
                    difficulty = match.difficulty,
                    liftType = match.liftType
                )
            } else {
                seg
            }
        }

        return ImportedSessionResult(
            session = finalSession,
            segments = matchedSegments,
            points = outPoints,
            resortMatch = resortMatch,
            format = format
        )
    }

    /**
     * Re-runs segmentation and piste matching on an edited or trimmed list of [TrackPoint]s
     * while preserving user metadata (resort override, snow condition, gear, notes).
     */
    suspend fun recomputeSession(
        baseSession: SkiSession,
        points: List<TrackPoint>,
        pack: ResortPack?
    ): Pair<SkiSession, List<TrackSegment>> {
        if (points.size < 2) {
            return baseSession.copy(
                isActive = false,
                endTimeMs = points.lastOrNull()?.timestampMs ?: baseSession.endTimeMs
            ) to emptyList()
        }

        val sorted = points.sortedBy { it.timestampMs }
        val segEngine = RunSegmentationEngine()
        segEngine.startSession(sessionId = baseSession.id, startTimeMs = sorted.first().timestampMs)
        segEngine.updateResort(
            resortId = baseSession.resortId,
            resortName = baseSession.resortName,
            parentArea = baseSession.parentArea,
            country = baseSession.country
        )

        val vibHintFor: (TrackPoint) -> Float = { pt ->
            when {
                pt.speedMps >= 2.5f && pt.verticalSpeedMps <= -0.4f -> 2.1f
                pt.speedMps < 0.5f -> 0.1f
                else -> 0.8f
            }
        }

        for (pt in sorted) {
            segEngine.processPoint(pt, imuVibrationRms = vibHintFor(pt), totalJumpCount = 0)
        }

        val (recomputed, rawSegments) = segEngine.finishSession(sorted.last().timestampMs)
        val finalSession = recomputed.copy(
            snowCondition = baseSession.snowCondition,
            gear = baseSession.gear,
            notes = baseSession.notes
        )
        val matchedSegments = rawSegments.map { seg ->
            if (pack != null) {
                val segPts = sorted.filter { it.timestampMs in seg.startTimeMs..seg.endTimeMs }
                val match = PisteMatcher.matchSegment(seg.type, segPts, pack)
                seg.copy(
                    matchedName = match.matchedName,
                    difficulty = match.difficulty,
                    liftType = match.liftType
                )
            } else {
                seg
            }
        }
        return finalSession to matchedSegments
    }
}
