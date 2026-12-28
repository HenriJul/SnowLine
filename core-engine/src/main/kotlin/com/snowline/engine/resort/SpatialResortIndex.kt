package com.snowline.engine.resort

import com.snowline.engine.model.Resort
import com.snowline.engine.model.ResortMatch
import com.snowline.engine.util.GeoMath
import kotlin.math.floor

/**
 * Fast offline spatial index for ski resorts worldwide using a 0.5-degree grid hash map.
 * Lookup runs in O(1) cell access + bounding-box reject + exact ray-casting point-in-polygon.
 * Supports interconnected mega-resorts via [Resort.parentArea] and Backcountry fallback.
 */
class SpatialResortIndex(
    private val resorts: List<Resort>,
    private val cellSizeDeg: Double = 0.5,
    private val bufferMeters: Double = 500.0
) {
    private val grid = HashMap<Long, MutableList<Resort>>(resorts.size * 2)

    init {
        for (resort in resorts) {
            val latMargin = GeoMath.metersToDegreesLat(bufferMeters)
            val lonMargin = GeoMath.metersToDegreesLon(bufferMeters, resort.centroidLat)
            val minLatCell = floor((resort.bbox.minLat - latMargin) / cellSizeDeg).toInt()
            val maxLatCell = floor((resort.bbox.maxLat + latMargin) / cellSizeDeg).toInt()
            val minLonCell = floor((resort.bbox.minLon - lonMargin) / cellSizeDeg).toInt()
            val maxLonCell = floor((resort.bbox.maxLon + lonMargin) / cellSizeDeg).toInt()

            for (r in minLatCell..maxLatCell) {
                for (c in minLonCell..maxLonCell) {
                    val key = packCellKey(r, c)
                    grid.getOrPut(key) { ArrayList(2) }.add(resort)
                }
            }
        }
    }

    val size: Int get() = resorts.size

    /**
     * Detects which ski resort contains (lat, lon), applying a 500m village/parking margin.
     * Breaks overlapping resort ties by exact polygon containment, then closest centroid.
     */
    fun findResort(lat: Double, lon: Double): ResortMatch {
        val latCell = floor(lat / cellSizeDeg).toInt()
        val lonCell = floor(lon / cellSizeDeg).toInt()
        val candidates = grid[packCellKey(latCell, lonCell)]

        if (!candidates.isNullOrEmpty()) {
            val latMargin = GeoMath.metersToDegreesLat(bufferMeters)
            val lonMargin = GeoMath.metersToDegreesLon(bufferMeters, lat)

            var bestInside: Resort? = null
            var bestInsideDist = Double.POSITIVE_INFINITY
            var bestBuffer: Resort? = null
            var bestBufferDist = Double.POSITIVE_INFINITY

            for (resort in candidates) {
                if (!resort.bbox.contains(lat, lon, maxOf(latMargin, lonMargin))) continue
                val centroidDist = GeoMath.fastDistanceMeters(lat, lon, resort.centroidLat, resort.centroidLon)

                if (GeoMath.pointInPolygon(lat, lon, resort.boundary)) {
                    if (centroidDist < bestInsideDist) {
                        bestInside = resort
                        bestInsideDist = centroidDist
                    }
                } else if (GeoMath.distanceToPolylineMeters(lat, lon, resort.boundary) <= bufferMeters) {
                    if (centroidDist < bestBufferDist) {
                        bestBuffer = resort
                        bestBufferDist = centroidDist
                    }
                }
            }

            if (bestInside != null) {
                val display = formatDisplayName(bestInside)
                return ResortMatch(
                    resort = bestInside,
                    isBackcountry = false,
                    displayName = display,
                    parentArea = bestInside.parentArea,
                    distanceToCentroidM = bestInsideDist,
                    confidence = 1.0f
                )
            }
            if (bestBuffer != null) {
                val display = formatDisplayName(bestBuffer)
                return ResortMatch(
                    resort = bestBuffer,
                    isBackcountry = false,
                    displayName = display,
                    parentArea = bestBuffer.parentArea,
                    distanceToCentroidM = bestBufferDist,
                    confidence = 0.78f
                )
            }
        }

        // Backcountry fallback: report nearest known resort within 25 km if available
        val nearest = findNearest(lat, lon, maxDistanceM = 25_000.0)
        val label = if (nearest != null) {
            "Backcountry (near ${nearest.first.name})"
        } else {
            "Backcountry"
        }
        return ResortMatch(
            resort = null,
            isBackcountry = true,
            displayName = label,
            parentArea = null,
            distanceToCentroidM = nearest?.second ?: Double.POSITIVE_INFINITY,
            confidence = 0.0f
        )
    }

    /** Returns nearest resort and distance in meters within [maxDistanceM], or null. */
    fun findNearest(lat: Double, lon: Double, maxDistanceM: Double = 50_000.0): Pair<Resort, Double>? {
        var best: Resort? = null
        var bestDist = maxDistanceM
        for (resort in resorts) {
            val d = GeoMath.fastDistanceMeters(lat, lon, resort.centroidLat, resort.centroidLon)
            if (d < bestDist) {
                bestDist = d
                best = resort
            }
        }
        return best?.let { it to bestDist }
    }

    fun getById(id: String): Resort? = resorts.firstOrNull { it.id == id }

    fun allResorts(): List<Resort> = resorts

    private fun formatDisplayName(resort: Resort): String =
        if (!resort.parentArea.isNullOrBlank() && resort.parentArea != resort.name) {
            "${resort.name} · ${resort.parentArea}"
        } else {
            resort.name
        }

    private fun packCellKey(latCell: Int, lonCell: Int): Long =
        (latCell.toLong() shl 32) or (lonCell.toLong() and 0xFFFF_FFFFL)
}
