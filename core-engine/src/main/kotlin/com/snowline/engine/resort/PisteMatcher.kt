package com.snowline.engine.resort

import com.snowline.engine.model.LiftFeature
import com.snowline.engine.model.PisteFeature
import com.snowline.engine.model.ResortPack
import com.snowline.engine.model.SegmentMatchResult
import com.snowline.engine.model.SegmentType
import com.snowline.engine.model.TrackPoint
import com.snowline.engine.util.GeoMath

/**
 * Lightweight local polyline matcher that snaps a completed ski run or lift ride
 * against an offline [ResortPack]'s pistes and lifts using spatial proximity and sample overlap.
 */
object PisteMatcher {

    fun matchSegment(
        segmentType: SegmentType,
        points: List<TrackPoint>,
        pack: ResortPack?,
        maxSnapDistanceM: Double = 65.0
    ): SegmentMatchResult {
        if (pack == null || points.size < 2) {
            return SegmentMatchResult(matchedName = null)
        }

        // Subsample long traces to keep matching instantaneous on mobile CPUs
        val step = (points.size / 40).coerceAtLeast(1)
        val sampled = ArrayList<TrackPoint>(points.size / step + 1)
        var i = 0
        while (i < points.size) {
            sampled.add(points[i])
            i += step
        }
        if (sampled.last() !== points.last()) {
            sampled.add(points.last())
        }

        return when (segmentType) {
            SegmentType.SKI_RUN -> matchPiste(sampled, pack.pistes, maxSnapDistanceM)
            SegmentType.LIFT_RIDE -> matchLift(sampled, pack.lifts, maxSnapDistanceM)
            else -> SegmentMatchResult(matchedName = null)
        }
    }

    private fun matchPiste(
        sampled: List<TrackPoint>,
        pistes: List<PisteFeature>,
        maxSnapDistanceM: Double
    ): SegmentMatchResult {
        var bestPiste: PisteFeature? = null
        var bestOverlap = 0f
        var bestMeanDist = Double.POSITIVE_INFINITY

        for (piste in pistes) {
            if (piste.geometry.size < 2) continue
            var within = 0
            var distSum = 0.0
            for (pt in sampled) {
                val d = GeoMath.distanceToPolylineMeters(pt.latitude, pt.longitude, piste.geometry)
                distSum += d
                if (d <= maxSnapDistanceM) within++
            }
            val overlap = within.toFloat() / sampled.size.toFloat()
            val meanDist = distSum / sampled.size
            if (overlap > bestOverlap || (overlap == bestOverlap && meanDist < bestMeanDist)) {
                bestOverlap = overlap
                bestMeanDist = meanDist
                bestPiste = piste
            }
        }

        val winner = bestPiste
        return if (winner != null && bestOverlap >= 0.35f) {
            SegmentMatchResult(
                matchedName = winner.name,
                difficulty = winner.difficulty,
                overlapFraction = bestOverlap
            )
        } else {
            SegmentMatchResult(matchedName = null)
        }
    }

    private fun matchLift(
        sampled: List<TrackPoint>,
        lifts: List<LiftFeature>,
        maxSnapDistanceM: Double
    ): SegmentMatchResult {
        var bestLift: LiftFeature? = null
        var bestOverlap = 0f
        var bestMeanDist = Double.POSITIVE_INFINITY

        for (lift in lifts) {
            if (lift.geometry.size < 2) continue
            var within = 0
            var distSum = 0.0
            for (pt in sampled) {
                val d = GeoMath.distanceToPolylineMeters(pt.latitude, pt.longitude, lift.geometry)
                distSum += d
                if (d <= maxSnapDistanceM) within++
            }
            val overlap = within.toFloat() / sampled.size.toFloat()
            val meanDist = distSum / sampled.size
            if (overlap > bestOverlap || (overlap == bestOverlap && meanDist < bestMeanDist)) {
                bestOverlap = overlap
                bestMeanDist = meanDist
                bestLift = lift
            }
        }

        val winner = bestLift
        return if (winner != null && bestOverlap >= 0.35f) {
            SegmentMatchResult(
                matchedName = winner.name,
                liftType = winner.liftType,
                overlapFraction = bestOverlap
            )
        } else {
            SegmentMatchResult(matchedName = null)
        }
    }

    /**
     * Checks whether the current coordinate is within [radiusM] of any known lift top terminal
     * for high-confidence barometer calibration.
     */
    fun findNearbyLiftTopElevation(
        lat: Double,
        lon: Double,
        pack: ResortPack?,
        radiusM: Double = 40.0
    ): Float? {
        if (pack == null) return null
        for (lift in pack.lifts) {
            val top = lift.geometry.lastOrNull() ?: continue
            if (lift.topElevationM > 0f && GeoMath.fastDistanceMeters(lat, lon, top.lat, top.lon) <= radiusM) {
                return lift.topElevationM
            }
        }
        return null
    }
}
