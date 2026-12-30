package com.snowline.engine.model

/** Live motion classification used by sensor policy, UI HUD, and segmentation. */
enum class ActivityState {
    IDLE,
    STATIONARY,
    ON_LIFT,
    SKIING,
    WALKING
}

/** Persisted segment classification inside a ski day session. */
enum class SegmentType {
    SKI_RUN,
    LIFT_RIDE,
    TRANSIT,
    PAUSE
}

/** Standard OSM piste difficulty categories. */
enum class PisteDifficulty(val label: String) {
    NOVICE("Green"),
    EASY("Blue"),
    INTERMEDIATE("Red"),
    ADVANCED("Black"),
    FREERIDE("Off-Piste"),
    UNKNOWN("Unrated")
}

/** Lift type metadata from OpenSkiMap / resort packs. */
enum class LiftType(val label: String) {
    GONDOLA("Gondola"),
    CHAIR_LIFT("Chairlift"),
    CABLE_CAR("Cable Car"),
    FUNITEL("Funitel"),
    T_BAR("T-Bar"),
    PLATTER("Platter"),
    MAGIC_CARPET("Magic Carpet"),
    UNKNOWN("Lift")
}

/**
 * Single fused telemetry sample written to disk and plotted on charts/maps.
 * Encoded densely as 44 bytes big-endian by [com.snowline.engine.storage.TrackPointCodec].
 */
data class TrackPoint(
    val timestampMs: Long,
    val latitude: Double,
    val longitude: Double,
    val altitudeMslM: Float,
    val rawGpsAltitudeM: Float,
    val baroPressureHpa: Float,
    val speedMps: Float,
    val verticalSpeedMps: Float,
    val bearingDeg: Float,
    val accuracyM: Float,
    val slopeDeg: Float,
    val turnGForce: Float,
    val state: ActivityState
)

/** Logical ski run, lift ride, transit, or pause segment inside a session. */
data class TrackSegment(
    val id: String,
    val sessionId: String,
    val index: Int,
    val type: SegmentType,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val startAltitudeM: Float,
    val endAltitudeM: Float,
    val verticalDropM: Float,
    val verticalGainM: Float,
    val distance3dM: Float,
    val maxSpeedMps: Float,
    val avgSpeedMps: Float,
    val maxSlopeDeg: Float,
    val avgSlopeDeg: Float,
    val peakTurnG: Float,
    val jumpCount: Int,
    val matchedName: String? = null,
    val difficulty: PisteDifficulty = PisteDifficulty.UNKNOWN,
    val liftType: LiftType? = null
) {
    val durationSec: Long get() = ((endTimeMs - startTimeMs) / 1000L).coerceAtLeast(0L)
}

/** Summary record for a recorded ski day. */
data class SkiSession(
    val id: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val isActive: Boolean,
    val resortId: String? = null,
    val resortName: String = "Detecting...",
    val parentArea: String? = null,
    val country: String? = null,
    val totalVerticalDropM: Float = 0f,
    val totalVerticalGainM: Float = 0f,
    val totalDistance3dM: Float = 0f,
    val descentDistance3dM: Float = 0f,
    val ascentDistance3dM: Float = 0f,
    val maxSpeedMps: Float = 0f,
    val avgDownhillSpeedMps: Float = 0f,
    val avgAscentSpeedMps: Float = 0f,
    val maxAltitudeM: Float = 0f,
    val minAltitudeM: Float = 0f,
    val maxSlopeDeg: Float = 0f,
    val peakTurnG: Float = 0f,
    val runCount: Int = 0,
    val liftCount: Int = 0,
    val jumpCount: Int = 0,
    val skiingDurationSec: Long = 0L,
    val liftDurationSec: Long = 0L,
    val pausedDurationSec: Long = 0L,
    val snowCondition: String? = null,
    val gear: String? = null,
    val notes: String? = null,
    val activityType: String? = null,
    val weather: String? = null,
    val rating: Int? = null
) {
    val totalDurationSec: Long
        get() = ((endTimeMs - startTimeMs) / 1000L).coerceAtLeast(0L)

    val displayResortTitle: String
        get() = if (!parentArea.isNullOrBlank() && parentArea != resortName) {
            "$resortName · $parentArea"
        } else {
            resortName
        }
}

/** Geographic coordinate pair. */
data class GeoPoint(
    val lat: Double,
    val lon: Double
)

/** Axis-aligned bounding box for fast spatial rejection. */
data class BoundingBox(
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double
) {
    fun contains(lat: Double, lon: Double, marginDeg: Double = 0.0): Boolean =
        lat >= minLat - marginDeg &&
            lat <= maxLat + marginDeg &&
            lon >= minLon - marginDeg &&
            lon <= maxLon + marginDeg

    companion object {
        fun fromPoints(points: List<GeoPoint>): BoundingBox {
            var minLat = Double.POSITIVE_INFINITY
            var maxLat = Double.NEGATIVE_INFINITY
            var minLon = Double.POSITIVE_INFINITY
            var maxLon = Double.NEGATIVE_INFINITY
            for (p in points) {
                if (p.lat < minLat) minLat = p.lat
                if (p.lat > maxLat) maxLat = p.lat
                if (p.lon < minLon) minLon = p.lon
                if (p.lon > maxLon) maxLon = p.lon
            }
            return BoundingBox(minLat, maxLat, minLon, maxLon)
        }
    }
}

/** Offline ski resort entry loaded from bundled spatial index (or online search). */
data class Resort(
    val id: String,
    val name: String,
    val parentArea: String?,
    val country: String,
    val region: String,
    val centroidLat: Double,
    val centroidLon: Double,
    val baseElevationM: Int,
    val summitElevationM: Int,
    val boundary: List<GeoPoint>,
    val bbox: BoundingBox = BoundingBox.fromPoints(boundary),
    val dayPassPrice: String? = null,
    val slopesKm: Int? = null,
    val liftsCount: Int? = null,
    val websiteUrl: String? = null,
    val skiresortSlug: String? = null,
    val officialMapImageUrl: String? = null
)

/** Result of offline spatial resort detection. */
data class ResortMatch(
    val resort: Resort?,
    val isBackcountry: Boolean,
    val displayName: String,
    val parentArea: String?,
    val distanceToCentroidM: Double,
    val confidence: Float
)

/** Vector piste feature inside a downloadable or bundled resort pack. */
data class PisteFeature(
    val id: String,
    val name: String,
    val difficulty: PisteDifficulty,
    val geometry: List<GeoPoint>
)

/** Vector lift feature inside a downloadable or bundled resort pack. */
data class LiftFeature(
    val id: String,
    val name: String,
    val liftType: LiftType,
    val baseElevationM: Float,
    val topElevationM: Float,
    val geometry: List<GeoPoint>
)

/** Detailed offline pack for a specific ski resort. */
data class ResortPack(
    val resortId: String,
    val resortName: String,
    val version: Int,
    val pistes: List<PisteFeature>,
    val lifts: List<LiftFeature>
)

/** Live hardware & signal health exposed in Track pill and Sensor Diagnostics. */
data class SensorHealth(
    val hasBarometer: Boolean = false,
    val hasRotationVector: Boolean = false,
    val hasGyroscope: Boolean = false,
    val hasMagnetometer: Boolean = false,
    val hasSignificantMotion: Boolean = false,
    val hasStepDetector: Boolean = false,
    val gnssSatellitesUsed: Int = 0,
    val gnssSatellitesVisible: Int = 0,
    val gnssAccuracyM: Float = Float.NaN,
    val geoidOffsetM: Float = 0f,
    val baroPressureHpa: Float = Float.NaN,
    val seaLevelPressureHpa: Float = 1013.25f,
    val fusedAltitudeM: Float = Float.NaN,
    val imuVibrationRms: Float = 0f,
    val imuLateralG: Float = 1f,
    val imuWorldAccelZ: Float = 0f,
    val magneticFieldUt: Float = 0f,
    val magneticInterference: Boolean = false,
    val batteryPercent: Int = 100,
    val batteryTempC: Float = 20f,
    val isCharging: Boolean = false,
    val activeGnssIntervalMs: Long = 1000L,
    val rejectedFixesCount: Int = 0,
    val fallAlertTriggered: Boolean = false
)

/** Photo marker linked to a timestamp and location inside a session. */
data class SessionPhoto(
    val id: String,
    val sessionId: String,
    val timestampMs: Long,
    val uri: String,
    val latitude: Double,
    val longitude: Double,
    val altitudeM: Float,
    val runNumber: Int
)

/** Individual named piste matched along a ski run segment. */
data class PisteHit(
    val name: String,
    val difficulty: PisteDifficulty,
    val matchedPoints: Int,
    val fraction: Float
)

/** Match result returned by [com.snowline.engine.resort.PisteMatcher]. */
data class SegmentMatchResult(
    val matchedName: String?,
    val difficulty: PisteDifficulty = PisteDifficulty.UNKNOWN,
    val liftType: LiftType? = null,
    val overlapFraction: Float = 0f,
    val matchedPistes: List<PisteHit> = emptyList()
)

/** Resort-wide piste & lift collection progress derived from matched segments. */
data class ResortCompletion(
    val skiedPistes: Int,
    val totalPistes: Int,
    val riddenLifts: Int,
    val totalLifts: Int,
    val skiedPisteKeys: Set<String>,
    val collectedPisteNames: List<Pair<String, PisteDifficulty>>
)
