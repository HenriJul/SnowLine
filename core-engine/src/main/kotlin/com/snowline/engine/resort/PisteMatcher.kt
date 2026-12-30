package com.snowline.engine.resort

import com.snowline.engine.model.BoundingBox
import com.snowline.engine.model.GeoPoint
import com.snowline.engine.model.LiftFeature
import com.snowline.engine.model.PisteDifficulty
import com.snowline.engine.model.PisteFeature
import com.snowline.engine.model.PisteHit
import com.snowline.engine.model.ResortCompletion
import com.snowline.engine.model.ResortPack
import com.snowline.engine.model.SegmentMatchResult
import com.snowline.engine.model.SegmentType
import com.snowline.engine.model.TrackPoint
import com.snowline.engine.model.TrackSegment
import com.snowline.engine.util.GeoMath
import kotlin.math.abs

/**
 * Chronological GPS-to-OpenSkiMap polyline matcher that snaps ski runs and lift rides
 * against a [ResortPack]'s pistes and lifts, identifying compound multi-piste descents
 * (e.g., `#3 Hohes Licht → #1 Herzegg`) and deduplicating fragmented OSM ways.
 */
object PisteMatcher {

    private val PLACEHOLDER_NAME_REGEX =
        Regex("^(Abfahrt|Run|Ski Run|Lift)\\s*#?\\d+$", RegexOption.IGNORE_CASE)
    private val REF_PREFIX_REGEX = Regex("^(#[^\\s]+)\\b")

    private const val NAMED_PISTE_BONUS_M = 18.0
    private const val MAX_DISPLAYED_PISTES = 3
    private const val MIN_MAJOR_PISTE_FRACTION = 0.14f

    fun isPlaceholderSegmentName(name: String?): Boolean {
        val trimmed = name?.trim() ?: return true
        if (trimmed.isEmpty()) return true
        return PLACEHOLDER_NAME_REGEX.matches(trimmed)
    }

    fun matchSegment(
        segmentType: SegmentType,
        points: List<TrackPoint>,
        pack: ResortPack?,
        maxSnapDistanceM: Double = if (segmentType == SegmentType.LIFT_RIDE) 65.0 else 75.0
    ): SegmentMatchResult {
        if (pack == null || points.size < 2) {
            return SegmentMatchResult(matchedName = null)
        }

        // Subsample up to ~60 points along the segment so matching stays instant on mobile CPUs
        val step = (points.size / 60).coerceAtLeast(1)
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
        if (pistes.isEmpty()) return SegmentMatchResult(matchedName = null)

        val candidates = pistes.mapNotNull { piste ->
            if (piste.geometry.size < 2) null
            else IndexedPiste(piste, BoundingBox.fromPoints(piste.geometry), piste.name.trim())
        }
        if (candidates.isEmpty()) return SegmentMatchResult(matchedName = null)

        val latMargin = GeoMath.metersToDegreesLat(maxSnapDistanceM)
        val avgLat = sampled.map { it.latitude }.average()
        val lonMargin = GeoMath.metersToDegreesLon(maxSnapDistanceM, avgLat)

        // Track chronological named-piste sequence and aggregated counts by canonical key
        val orderedKeys = ArrayList<String>()
        val keyCounts = HashMap<String, Int>()
        val keyNames = HashMap<String, MutableMap<String, Int>>()
        val keyDiffs = HashMap<String, MutableMap<PisteDifficulty, Int>>()
        val unnamedDiffCounts = HashMap<PisteDifficulty, Int>()
        var totalMatched = 0

        for (pt in sampled) {
            var best: IndexedPiste? = null
            var bestScore = maxSnapDistanceM

            for (cand in candidates) {
                if (!cand.bbox.contains(pt.latitude, pt.longitude, maxOf(latMargin, lonMargin))) continue
                val d = GeoMath.distanceToPolylineMeters(pt.latitude, pt.longitude, cand.feature.geometry)
                if (d <= maxSnapDistanceM) {
                    val isNamed = cand.cleanName.isNotEmpty()
                    val score = if (isNamed) d else d + NAMED_PISTE_BONUS_M
                    if (score < bestScore) {
                        bestScore = score
                        best = cand
                    }
                }
            }

            if (best != null) {
                totalMatched++
                if (best.cleanName.isNotEmpty()) {
                    val key = canonicalPisteKey(best.cleanName)
                    keyCounts[key] = (keyCounts[key] ?: 0) + 1
                    val names = keyNames.getOrPut(key) { HashMap() }
                    names[best.cleanName] = (names[best.cleanName] ?: 0) + 1
                    val diffs = keyDiffs.getOrPut(key) { HashMap() }
                    diffs[best.feature.difficulty] = (diffs[best.feature.difficulty] ?: 0) + 1
                    if (orderedKeys.isEmpty() || orderedKeys.last() != key) {
                        orderedKeys.add(key)
                    }
                } else {
                    val diff = best.feature.difficulty
                    unnamedDiffCounts[diff] = (unnamedDiffCounts[diff] ?: 0) + 1
                }
            }
        }

        if (totalMatched == 0) return SegmentMatchResult(matchedName = null)
        val overlapFraction = totalMatched.toFloat() / sampled.size.toFloat()

        if (keyCounts.isEmpty()) {
            // Only unnamed pistes matched — still surface difficulty if overlap is solid
            val topDiff = unnamedDiffCounts.maxByOrNull { it.value }?.key ?: PisteDifficulty.UNKNOWN
            return if (overlapFraction >= 0.35f) {
                SegmentMatchResult(
                    matchedName = null,
                    difficulty = topDiff,
                    overlapFraction = overlapFraction
                )
            } else {
                SegmentMatchResult(matchedName = null)
            }
        }

        val minHits = maxOf(2, (totalMatched * MIN_MAJOR_PISTE_FRACTION).toInt())
        val seenKeys = LinkedHashSet<String>()
        val majorHits = ArrayList<PisteHit>()

        for (key in orderedKeys) {
            if (key in seenKeys) continue
            val count = keyCounts[key] ?: continue
            if (count >= minHits) {
                seenKeys.add(key)
                majorHits.add(buildPisteHit(key, count, totalMatched, keyNames, keyDiffs))
            }
        }

        if (majorHits.isEmpty() && overlapFraction >= 0.30f) {
            val topEntry = keyCounts.maxByOrNull { it.value }!!
            majorHits.add(buildPisteHit(topEntry.key, topEntry.value, totalMatched, keyNames, keyDiffs))
        }

        if (majorHits.isEmpty()) {
            return SegmentMatchResult(matchedName = null, overlapFraction = overlapFraction)
        }

        val displayHits = if (majorHits.size > MAX_DISPLAYED_PISTES) {
            // Keep top 3 by hit count while preserving chronological order as skied
            val keepNames = majorHits.sortedByDescending { it.matchedPoints }.take(MAX_DISPLAYED_PISTES).map { it.name }.toSet()
            majorHits.filter { it.name in keepNames }
        } else {
            majorHits
        }

        val primaryDiff = majorHits
            .filter { it.difficulty != PisteDifficulty.UNKNOWN }
            .maxByOrNull { it.matchedPoints }
            ?.difficulty
            ?: majorHits.maxByOrNull { it.matchedPoints }!!.difficulty

        return SegmentMatchResult(
            matchedName = displayHits.joinToString(" → ") { it.name },
            difficulty = primaryDiff,
            overlapFraction = overlapFraction,
            matchedPistes = majorHits
        )
    }

    private fun buildPisteHit(
        key: String,
        count: Int,
        totalMatched: Int,
        keyNames: Map<String, Map<String, Int>>,
        keyDiffs: Map<String, Map<PisteDifficulty, Int>>
    ): PisteHit {
        val names = keyNames[key].orEmpty()
        // Prefer the shortest clean name for a given ref (e.g., "#6 Grüsch" over "#6 Abfahrt Grüsch")
        val bestName = names.keys.minWithOrNull(compareBy<String> { it.length }.thenByDescending { names[it] ?: 0 }) ?: key
        val diffs = keyDiffs[key].orEmpty()
        val bestDiff = diffs.entries
            .filter { it.key != PisteDifficulty.UNKNOWN }
            .maxByOrNull { it.value }
            ?.key
            ?: diffs.maxByOrNull { it.value }?.key
            ?: PisteDifficulty.UNKNOWN
        return PisteHit(
            name = bestName,
            difficulty = bestDiff,
            matchedPoints = count,
            fraction = count.toFloat() / totalMatched.coerceAtLeast(1).toFloat()
        )
    }

    fun canonicalPisteKey(name: String): String {
        val refMatch = REF_PREFIX_REGEX.find(name.trim())
        return refMatch?.groupValues?.get(1)?.lowercase() ?: name.trim().lowercase()
    }

    /** Computes the horizontal polyline length in meters along [geometry]. */
    fun computePolylineLengthMeters(geometry: List<GeoPoint>): Double {
        if (geometry.size < 2) return 0.0
        var sum = 0.0
        for (i in 0 until geometry.lastIndex) {
            val a = geometry[i]
            val b = geometry[i + 1]
            sum += GeoMath.haversineMeters(a.lat, a.lon, b.lat, b.lon)
        }
        return sum
    }

    /**
     * Computes resort completion ("Piste Collector") across all matched segments for a resort.
     * Deduplicates fragmented OSM ways sharing the same `#ref` key.
     */
    fun computeResortCompletion(pack: ResortPack, segments: List<TrackSegment>): ResortCompletion {
        val packPistesByKey = LinkedHashMap<String, Pair<String, PisteDifficulty>>()
        for (p in pack.pistes) {
            val name = p.name.trim()
            if (name.isEmpty()) continue
            val key = canonicalPisteKey(name)
            val prev = packPistesByKey[key]
            if (prev == null) {
                packPistesByKey[key] = name to p.difficulty
            } else {
                val betterName = if (name.length < prev.first.length) name else prev.first
                val betterDiff = if (prev.second != PisteDifficulty.UNKNOWN) prev.second else p.difficulty
                packPistesByKey[key] = betterName to betterDiff
            }
        }

        val skiedKeys = LinkedHashSet<String>()
        for (seg in segments) {
            if (seg.type != SegmentType.SKI_RUN) continue
            val raw = seg.matchedName ?: continue
            if (isPlaceholderSegmentName(raw)) continue
            raw.split(" → ").map { it.trim() }.filter { it.isNotEmpty() }.forEach { token ->
                val key = canonicalPisteKey(token)
                if (key in packPistesByKey) {
                    skiedKeys.add(key)
                }
            }
        }

        val collectedPistes = skiedKeys.mapNotNull { packPistesByKey[it] }
            .sortedBy { it.first.lowercase() }

        val packLiftNames = LinkedHashSet<String>()
        for (l in pack.lifts) {
            val n = l.name.trim().lowercase()
            if (n.isNotEmpty()) packLiftNames.add(n)
        }
        val riddenLiftNames = LinkedHashSet<String>()
        for (seg in segments) {
            if (seg.type != SegmentType.LIFT_RIDE) continue
            val raw = seg.matchedName?.trim() ?: continue
            if (isPlaceholderSegmentName(raw)) continue
            val key = raw.lowercase()
            if (key in packLiftNames) {
                riddenLiftNames.add(key)
            }
        }

        return ResortCompletion(
            skiedPistes = skiedKeys.size,
            totalPistes = packPistesByKey.size,
            riddenLifts = riddenLiftNames.size,
            totalLifts = packLiftNames.size,
            skiedPisteKeys = skiedKeys,
            collectedPisteNames = collectedPistes
        )
    }

    private fun matchLift(
        sampled: List<TrackPoint>,
        lifts: List<LiftFeature>,
        maxSnapDistanceM: Double
    ): SegmentMatchResult {
        if (lifts.isEmpty()) return SegmentMatchResult(matchedName = null)

        val candidates = lifts.mapNotNull { lift ->
            if (lift.geometry.size < 2) null
            else IndexedLift(lift, BoundingBox.fromPoints(lift.geometry))
        }
        if (candidates.isEmpty()) return SegmentMatchResult(matchedName = null)

        val latMargin = GeoMath.metersToDegreesLat(maxSnapDistanceM)
        val avgLat = sampled.map { it.latitude }.average()
        val lonMargin = GeoMath.metersToDegreesLon(maxSnapDistanceM, avgLat)

        val liftHits = HashMap<LiftFeature, Int>()
        val liftDistSum = HashMap<LiftFeature, Double>()

        for (pt in sampled) {
            var bestLift: LiftFeature? = null
            var bestDist = maxSnapDistanceM
            for (cand in candidates) {
                if (!cand.bbox.contains(pt.latitude, pt.longitude, maxOf(latMargin, lonMargin))) continue
                val d = GeoMath.distanceToPolylineMeters(pt.latitude, pt.longitude, cand.feature.geometry)
                if (d < bestDist) {
                    bestDist = d
                    bestLift = cand.feature
                }
            }
            if (bestLift != null) {
                liftHits[bestLift] = (liftHits[bestLift] ?: 0) + 1
                liftDistSum[bestLift] = (liftDistSum[bestLift] ?: 0.0) + bestDist
            }
        }

        val bestEntry = liftHits.entries.maxWithOrNull(
            compareBy<Map.Entry<LiftFeature, Int>> { it.value }
                .thenByDescending { -(liftDistSum[it.key] ?: Double.MAX_VALUE) / it.value.coerceAtLeast(1) }
        ) ?: return SegmentMatchResult(matchedName = null)

        val overlap = bestEntry.value.toFloat() / sampled.size.toFloat()
        return if (bestEntry.value >= 2 && overlap >= 0.30f) {
            val lift = bestEntry.key
            SegmentMatchResult(
                matchedName = lift.name.takeIf { it.isNotBlank() },
                liftType = lift.liftType,
                overlapFraction = overlap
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

    private data class IndexedPiste(
        val feature: PisteFeature,
        val bbox: BoundingBox,
        val cleanName: String
    )

    private data class IndexedLift(
        val feature: LiftFeature,
        val bbox: BoundingBox
    )
}
