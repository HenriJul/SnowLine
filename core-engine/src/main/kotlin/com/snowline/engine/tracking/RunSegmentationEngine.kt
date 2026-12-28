package com.snowline.engine.tracking

import com.snowline.engine.model.ActivityState
import com.snowline.engine.model.SegmentType
import com.snowline.engine.model.SkiSession
import com.snowline.engine.model.TrackPoint
import com.snowline.engine.model.TrackSegment
import com.snowline.engine.util.GeoMath
import com.snowline.engine.util.TimedFloatWindow
import java.util.UUID
import kotlin.math.abs

/** Output emitted after each processed fused [TrackPoint]. */
data class SegmentationUpdate(
    val state: ActivityState,
    val session: SkiSession,
    val completedSegment: TrackSegment?,
    val completedSegmentPoints: List<TrackPoint>,
    val mergedMidRunPause: Boolean = false
)

/**
 * Hysteresis state machine that turns a continuous GNSS/barometer/IMU trace into clean
 * downhill ski runs, lift rides, and pauses.
 *
 * Includes:
 * - Sustained elevation & time hysteresis (prevents cat-tracks/rollers from splitting runs).
 * - Mid-run stop merging (brief stops < 90s mid-slope merge back into the active run while
 *   excluding stationary pause seconds from moving average speed).
 * - Zero-latency incremental session totals.
 */
class RunSegmentationEngine(
    private val minElevationChangeM: Float = 15f,
    private val skiingConfirmMs: Long = 8_000L,
    private val liftConfirmMs: Long = 10_000L,
    private val stationaryConfirmMs: Long = 45_000L,
    private val maxMidRunMergePauseMs: Long = 90_000L
) {
    private var sessionId: String = ""
    private var startTimeMs: Long = 0L
    private var lastPoint: TrackPoint? = null

    private var currentState: ActivityState = ActivityState.STATIONARY
    private var candidateState: ActivityState? = null
    private var candidateSinceMs: Long = 0L
    private var candidateStartAltM: Float = 0f

    // Sliding altitude & speed history for robust slope/climb detection
    private val altWindow = TimedFloatWindow(capacity = 90)
    private val speedWindow = TimedFloatWindow(capacity = 60)

    // Completed & active segment tracking
    private val completedSegments = mutableListOf<TrackSegment>()
    private val activeSegmentPoints = mutableListOf<TrackPoint>()
    private var activeSegmentStartMs: Long = 0L
    private var activeSegmentStartAltM: Float = 0f
    private var activeSegmentDistance3dM: Float = 0f
    private var activeSegmentMaxSpeedMps: Float = 0f
    private var activeSegmentMaxSlopeDeg: Float = 0f
    private var activeSegmentPeakTurnG: Float = 1f
    private var activeSegmentVertDropM: Float = 0f
    private var activeSegmentVertGainM: Float = 0f
    private var activeSegmentMovingDurationSec: Long = 0L
    private var activeSegmentDownhillDistM: Float = 0f
    private var activeSegmentJumpsStart: Int = 0

    // Saved previous run for mid-run stop merging
    private var pendingPauseStartMs: Long = 0L
    private var lastRunSegment: TrackSegment? = null
    private var lastRunPoints: MutableList<TrackPoint>? = null

    // Incremental session totals
    private var resortId: String? = null
    private var resortName: String = "Detecting..."
    private var parentArea: String? = null
    private var country: String? = null
    private var totalVertDropM: Float = 0f
    private var totalVertGainM: Float = 0f
    private var totalDistance3dM: Float = 0f
    private var descentDistance3dM: Float = 0f
    private var ascentDistance3dM: Float = 0f
    private var maxSpeedMps: Float = 0f
    private var maxAltitudeM: Float = Float.NEGATIVE_INFINITY
    private var minAltitudeM: Float = Float.POSITIVE_INFINITY
    private var maxSlopeDeg: Float = 0f
    private var peakTurnG: Float = 1f
    private var totalJumps: Int = 0
    private var skiingDurationSec: Long = 0L
    private var liftDurationSec: Long = 0L
    private var pausedDurationSec: Long = 0L
    private var downhillMovingDistM: Double = 0.0
    private var downhillMovingTimeSec: Double = 0.0
    private var ascentMovingDistM: Double = 0.0
    private var ascentMovingTimeSec: Double = 0.0
    private var runCount: Int = 0
    private var liftCount: Int = 0
    private var nextSegmentIndex: Int = 1

    val state: ActivityState get() = currentState
    val segments: List<TrackSegment> get() = completedSegments.toList()

    fun startSession(
        sessionId: String = UUID.randomUUID().toString(),
        startTimeMs: Long
    ) {
        this.sessionId = sessionId
        this.startTimeMs = startTimeMs
        lastPoint = null
        currentState = ActivityState.STATIONARY
        candidateState = null
        candidateSinceMs = 0L
        candidateStartAltM = 0f
        altWindow.clear()
        speedWindow.clear()
        completedSegments.clear()
        activeSegmentPoints.clear()
        resetActiveSegmentAccumulators(startTimeMs, 0f, 0)
        pendingPauseStartMs = 0L
        lastRunSegment = null
        lastRunPoints = null
        resortId = null
        resortName = "Detecting..."
        parentArea = null
        country = null
        totalVertDropM = 0f
        totalVertGainM = 0f
        totalDistance3dM = 0f
        descentDistance3dM = 0f
        ascentDistance3dM = 0f
        maxSpeedMps = 0f
        maxAltitudeM = Float.NEGATIVE_INFINITY
        minAltitudeM = Float.POSITIVE_INFINITY
        maxSlopeDeg = 0f
        peakTurnG = 1f
        totalJumps = 0
        skiingDurationSec = 0L
        liftDurationSec = 0L
        pausedDurationSec = 0L
        downhillMovingDistM = 0.0
        downhillMovingTimeSec = 0.0
        ascentMovingDistM = 0.0
        ascentMovingTimeSec = 0.0
        runCount = 0
        liftCount = 0
        nextSegmentIndex = 1
    }

    fun updateResort(resortId: String?, resortName: String, parentArea: String?, country: String?) {
        this.resortId = resortId
        this.resortName = resortName
        this.parentArea = parentArea
        this.country = country
    }

    fun processPoint(
        point: TrackPoint,
        imuVibrationRms: Float,
        totalJumpCount: Int
    ): SegmentationUpdate {
        if (sessionId.isEmpty()) {
            startSession(startTimeMs = point.timestampMs)
        }

        val prev = lastPoint
        val dtSec = if (prev != null) {
            ((point.timestampMs - prev.timestampMs).coerceAtLeast(0L) / 1000.0)
        } else {
            0.0
        }
        val dAlt = if (prev != null) point.altitudeMslM - prev.altitudeMslM else 0f
        val dDist3d = if (prev != null) {
            GeoMath.distance3DMeters(
                prev.latitude,
                prev.longitude,
                prev.altitudeMslM.toDouble(),
                point.latitude,
                point.longitude,
                point.altitudeMslM.toDouble()
            ).toFloat()
        } else {
            0f
        }

        // Update global extremes
        if (point.altitudeMslM > maxAltitudeM) maxAltitudeM = point.altitudeMslM
        if (point.altitudeMslM < minAltitudeM) minAltitudeM = point.altitudeMslM
        if (point.turnGForce > peakTurnG) peakTurnG = point.turnGForce

        altWindow.add(point.timestampMs, point.altitudeMslM)
        speedWindow.add(point.timestampMs, point.speedMps)

        val dAlt20s = altWindow.deltaSince(point.timestampMs, windowMs = 20_000L)
        val avgSpeed10s = speedWindow.meanSince(point.timestampMs, windowMs = 10_000L)
        val vz = point.verticalSpeedMps

        val rawCandidate = classifyInstant(
            speedMps = point.speedMps,
            avgSpeed10s = avgSpeed10s,
            vz = vz,
            dAlt20s = dAlt20s,
            imuVibrationRms = imuVibrationRms
        )

        var completedSegment: TrackSegment? = null
        var completedPoints: List<TrackPoint> = emptyList()
        var mergedPause = false

        // Accumulate into active segment before any transition decision
        if (prev != null && dtSec <= 30.0) {
            totalDistance3dM += dDist3d
            activeSegmentDistance3dM += dDist3d
            if (dAlt < 0f) {
                activeSegmentVertDropM += -dAlt
            } else {
                activeSegmentVertGainM += dAlt
            }

            when (currentState) {
                ActivityState.SKIING -> {
                    skiingDurationSec += dtSec.toLong()
                    descentDistance3dM += dDist3d
                    if (point.speedMps > 0.8f) {
                        activeSegmentMovingDurationSec += dtSec.toLong()
                        activeSegmentDownhillDistM += dDist3d
                        downhillMovingDistM += dDist3d
                        downhillMovingTimeSec += dtSec
                    }
                    if (dAlt < 0f) totalVertDropM += -dAlt
                    if (point.speedMps > maxSpeedMps) maxSpeedMps = point.speedMps
                    if (point.speedMps > activeSegmentMaxSpeedMps) activeSegmentMaxSpeedMps = point.speedMps
                    if (point.slopeDeg > maxSlopeDeg) maxSlopeDeg = point.slopeDeg
                    if (point.slopeDeg > activeSegmentMaxSlopeDeg) activeSegmentMaxSlopeDeg = point.slopeDeg
                    if (point.turnGForce > activeSegmentPeakTurnG) activeSegmentPeakTurnG = point.turnGForce
                }
                ActivityState.ON_LIFT -> {
                    liftDurationSec += dtSec.toLong()
                    ascentDistance3dM += dDist3d
                    if (point.speedMps > 0.5f) {
                        ascentMovingDistM += dDist3d
                        ascentMovingTimeSec += dtSec
                    }
                    if (dAlt > 0f) totalVertGainM += dAlt
                    if (point.speedMps > activeSegmentMaxSpeedMps) activeSegmentMaxSpeedMps = point.speedMps
                }
                ActivityState.STATIONARY, ActivityState.IDLE -> {
                    pausedDurationSec += dtSec.toLong()
                }
                ActivityState.WALKING -> {
                    if (dAlt > 0f) totalVertGainM += dAlt
                }
            }
        }

        totalJumps = totalJumpCount
        activeSegmentPoints.add(point.copy(state = currentState))

        // Hysteresis confirmation logic
        if (rawCandidate != currentState) {
            if (candidateState != rawCandidate) {
                candidateState = rawCandidate
                candidateSinceMs = point.timestampMs
                candidateStartAltM = point.altitudeMslM
            } else {
                val heldMs = point.timestampMs - candidateSinceMs
                val elevDelta = point.altitudeMslM - candidateStartAltM
                val confirmed = when (rawCandidate) {
                    ActivityState.SKIING ->
                        heldMs >= skiingConfirmMs && (elevDelta <= -minElevationChangeM || dAlt20s <= -minElevationChangeM)
                    ActivityState.ON_LIFT ->
                        heldMs >= liftConfirmMs && (elevDelta >= minElevationChangeM || dAlt20s >= minElevationChangeM)
                    ActivityState.STATIONARY ->
                        heldMs >= stationaryConfirmMs
                    ActivityState.WALKING ->
                        heldMs >= 8_000L
                    ActivityState.IDLE -> false
                }

                if (confirmed) {
                    val prevState = currentState
                    // Finalize outgoing segment if it was a run or lift
                    if (prevState == ActivityState.SKIING || prevState == ActivityState.ON_LIFT) {
                        val finalized = finalizeActiveSegment(prevState, point.timestampMs, totalJumpCount)
                        if (finalized != null) {
                            if (prevState == ActivityState.SKIING && rawCandidate == ActivityState.STATIONARY) {
                                // Hold briefly in case skier resumes after a quick mid-run stop
                                lastRunSegment = finalized
                                lastRunPoints = activeSegmentPoints.toMutableList()
                                pendingPauseStartMs = point.timestampMs
                            } else {
                                commitSegment(finalized)
                                completedSegment = finalized
                                completedPoints = activeSegmentPoints.toList()
                            }
                        }
                    } else if (prevState == ActivityState.STATIONARY && rawCandidate == ActivityState.SKIING) {
                        // Check if resuming the previous run after a short mid-slope stop
                        val pendingRun = lastRunSegment
                        val pendingPts = lastRunPoints
                        val pauseMs = point.timestampMs - pendingPauseStartMs
                        if (pendingRun != null && pendingPts != null && pauseMs in 1L..maxMidRunMergePauseMs) {
                            // Merge back into active run
                            resumeFromMergedRun(pendingRun, pendingPts, totalJumpCount)
                            lastRunSegment = null
                            lastRunPoints = null
                            mergedPause = true
                        } else if (pendingRun != null) {
                            // Flush expired pending run
                            commitSegment(pendingRun)
                            completedSegment = pendingRun
                            completedPoints = pendingPts?.toList() ?: emptyList()
                            lastRunSegment = null
                            lastRunPoints = null
                        }
                    } else if (prevState == ActivityState.STATIONARY && rawCandidate == ActivityState.ON_LIFT) {
                        // Lift ascent cancels any mid-run merge; commit previous run now
                        val pendingRun = lastRunSegment
                        if (pendingRun != null) {
                            commitSegment(pendingRun)
                            completedSegment = pendingRun
                            completedPoints = lastRunPoints?.toList() ?: emptyList()
                            lastRunSegment = null
                            lastRunPoints = null
                        }
                    }

                    currentState = rawCandidate
                    candidateState = null
                    if (!mergedPause) {
                        activeSegmentPoints.clear()
                        activeSegmentPoints.add(point.copy(state = currentState))
                        resetActiveSegmentAccumulators(point.timestampMs, point.altitudeMslM, totalJumpCount)
                    }
                }
            }
        } else {
            candidateState = null
        }

        lastPoint = point.copy(state = currentState)
        return SegmentationUpdate(
            state = currentState,
            session = currentSessionSnapshot(isActive = true, endTimeMs = point.timestampMs),
            completedSegment = completedSegment,
            completedSegmentPoints = completedPoints,
            mergedMidRunPause = mergedPause
        )
    }

    /** Flushes any active or pending segment at end of ski day and returns completed segments. */
    fun finishSession(endTimeMs: Long): Pair<SkiSession, List<TrackSegment>> {
        val pendingRun = lastRunSegment
        if (pendingRun != null) {
            commitSegment(pendingRun)
            lastRunSegment = null
            lastRunPoints = null
        }

        if (currentState == ActivityState.SKIING || currentState == ActivityState.ON_LIFT) {
            val finalized = finalizeActiveSegment(currentState, endTimeMs, totalJumps)
            if (finalized != null) {
                commitSegment(finalized)
            }
        }
        currentState = ActivityState.IDLE
        return currentSessionSnapshot(isActive = false, endTimeMs = endTimeMs) to completedSegments.toList()
    }

    /** Updates matched piste/lift metadata on an already committed segment. */
    fun updateSegmentMatch(
        segmentId: String,
        matchedName: String?,
        difficulty: com.snowline.engine.model.PisteDifficulty,
        liftType: com.snowline.engine.model.LiftType?
    ) {
        val idx = completedSegments.indexOfFirst { it.id == segmentId }
        if (idx >= 0) {
            completedSegments[idx] = completedSegments[idx].copy(
                matchedName = matchedName,
                difficulty = difficulty,
                liftType = liftType
            )
        }
    }

    fun currentSessionSnapshot(isActive: Boolean, endTimeMs: Long = lastPoint?.timestampMs ?: startTimeMs): SkiSession {
        val avgDownhill = if (downhillMovingTimeSec > 0.5) {
            (downhillMovingDistM / downhillMovingTimeSec).toFloat()
        } else {
            0f
        }
        val avgAscent = if (ascentMovingTimeSec > 0.5) {
            (ascentMovingDistM / ascentMovingTimeSec).toFloat()
        } else {
            0f
        }
        return SkiSession(
            id = sessionId,
            startTimeMs = startTimeMs,
            endTimeMs = endTimeMs.coerceAtLeast(startTimeMs),
            isActive = isActive,
            resortId = resortId,
            resortName = resortName,
            parentArea = parentArea,
            country = country,
            totalVerticalDropM = totalVertDropM,
            totalVerticalGainM = totalVertGainM,
            totalDistance3dM = totalDistance3dM,
            descentDistance3dM = descentDistance3dM,
            ascentDistance3dM = ascentDistance3dM,
            maxSpeedMps = maxSpeedMps,
            avgDownhillSpeedMps = avgDownhill,
            avgAscentSpeedMps = avgAscent,
            maxAltitudeM = if (maxAltitudeM.isFinite()) maxAltitudeM else 0f,
            minAltitudeM = if (minAltitudeM.isFinite()) minAltitudeM else 0f,
            maxSlopeDeg = maxSlopeDeg,
            peakTurnG = peakTurnG,
            runCount = runCount,
            liftCount = liftCount,
            jumpCount = totalJumps,
            skiingDurationSec = skiingDurationSec,
            liftDurationSec = liftDurationSec,
            pausedDurationSec = pausedDurationSec
        )
    }

    private fun classifyInstant(
        speedMps: Float,
        avgSpeed10s: Float,
        vz: Float,
        dAlt20s: Float,
        imuVibrationRms: Float
    ): ActivityState {
        // Stationary / chalet rest
        if (speedMps < 0.55f && avgSpeed10s < 0.7f && imuVibrationRms < 0.7f) {
            return ActivityState.STATIONARY
        }
        // Downhill skiing: speed > 2.4 m/s (~8.6 km/h) with descent trend
        if ((speedMps >= 2.4f || avgSpeed10s >= 2.2f) && (vz <= -0.45f || dAlt20s <= -8f)) {
            return ActivityState.SKIING
        }
        // Lift ride: steady climb with moderate lift speed (0.8-9.5 m/s) and low/moderate vibration
        if (vz in 0.35f..7.5f && dAlt20s >= 6f && speedMps in 0.8f..10.5f && imuVibrationRms < 3.2f) {
            return ActivityState.ON_LIFT
        }
        // Slow walking/skating transit
        if (speedMps in 0.55f..2.6f && abs(vz) < 0.45f) {
            return ActivityState.WALKING
        }
        return currentState
    }

    private fun finalizeActiveSegment(
        state: ActivityState,
        endTimeMs: Long,
        totalJumpsNow: Int
    ): TrackSegment? {
        val segType = when (state) {
            ActivityState.SKIING -> SegmentType.SKI_RUN
            ActivityState.ON_LIFT -> SegmentType.LIFT_RIDE
            else -> return null
        }
        val netDrop = activeSegmentVertDropM
        val netGain = activeSegmentVertGainM
        if (segType == SegmentType.SKI_RUN && netDrop < minElevationChangeM) return null
        if (segType == SegmentType.LIFT_RIDE && netGain < minElevationChangeM) return null

        val endAlt = activeSegmentPoints.lastOrNull()?.altitudeMslM ?: activeSegmentStartAltM
        val durSec = ((endTimeMs - activeSegmentStartMs) / 1000L).coerceAtLeast(1L)
        val avgSpeed = if (segType == SegmentType.SKI_RUN && activeSegmentMovingDurationSec > 0L) {
            activeSegmentDownhillDistM / activeSegmentMovingDurationSec
        } else {
            activeSegmentDistance3dM / durSec
        }
        val horizApprox = (activeSegmentDistance3dM * activeSegmentDistance3dM -
            (endAlt - activeSegmentStartAltM) * (endAlt - activeSegmentStartAltM))
            .coerceAtLeast(1f)
        val avgSlope = GeoMath.slopePitchDegrees(
            kotlin.math.sqrt(horizApprox.toDouble()),
            (endAlt - activeSegmentStartAltM).toDouble()
        )
        val jumpsInRun = (totalJumpsNow - activeSegmentJumpsStart).coerceAtLeast(0)

        return TrackSegment(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            index = nextSegmentIndex,
            type = segType,
            startTimeMs = activeSegmentStartMs,
            endTimeMs = endTimeMs,
            startAltitudeM = activeSegmentStartAltM,
            endAltitudeM = endAlt,
            verticalDropM = netDrop,
            verticalGainM = netGain,
            distance3dM = activeSegmentDistance3dM,
            maxSpeedMps = activeSegmentMaxSpeedMps,
            avgSpeedMps = avgSpeed,
            maxSlopeDeg = activeSegmentMaxSlopeDeg,
            avgSlopeDeg = avgSlope,
            peakTurnG = activeSegmentPeakTurnG,
            jumpCount = jumpsInRun
        )
    }

    private fun commitSegment(segment: TrackSegment) {
        val indexed = segment.copy(index = nextSegmentIndex++)
        completedSegments.add(indexed)
        when (indexed.type) {
            SegmentType.SKI_RUN -> runCount++
            SegmentType.LIFT_RIDE -> liftCount++
            else -> Unit
        }
    }

    private fun resumeFromMergedRun(
        previous: TrackSegment,
        previousPoints: MutableList<TrackPoint>,
        totalJumpsNow: Int
    ) {
        activeSegmentPoints.clear()
        activeSegmentPoints.addAll(previousPoints)
        activeSegmentStartMs = previous.startTimeMs
        activeSegmentStartAltM = previous.startAltitudeM
        activeSegmentDistance3dM = previous.distance3dM
        activeSegmentMaxSpeedMps = previous.maxSpeedMps
        activeSegmentMaxSlopeDeg = previous.maxSlopeDeg
        activeSegmentPeakTurnG = previous.peakTurnG
        activeSegmentVertDropM = previous.verticalDropM
        activeSegmentVertGainM = previous.verticalGainM
        activeSegmentMovingDurationSec = if (previous.avgSpeedMps > 0.1f) {
            (previous.distance3dM / previous.avgSpeedMps).toLong()
        } else {
            previous.durationSec
        }
        activeSegmentDownhillDistM = previous.distance3dM
        activeSegmentJumpsStart = (totalJumpsNow - previous.jumpCount).coerceAtLeast(0)
    }

    private fun resetActiveSegmentAccumulators(startMs: Long, startAltM: Float, jumpsNow: Int) {
        activeSegmentStartMs = startMs
        activeSegmentStartAltM = startAltM
        activeSegmentDistance3dM = 0f
        activeSegmentMaxSpeedMps = 0f
        activeSegmentMaxSlopeDeg = 0f
        activeSegmentPeakTurnG = 1f
        activeSegmentVertDropM = 0f
        activeSegmentVertGainM = 0f
        activeSegmentMovingDurationSec = 0L
        activeSegmentDownhillDistM = 0f
        activeSegmentJumpsStart = jumpsNow
    }
}
