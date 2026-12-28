package com.snowline.skitracker.data

import android.content.Context
import com.snowline.engine.model.BoundingBox
import com.snowline.engine.model.GeoPoint
import com.snowline.engine.model.LiftFeature
import com.snowline.engine.model.LiftType
import com.snowline.engine.model.PisteDifficulty
import com.snowline.engine.model.PisteFeature
import com.snowline.engine.model.Resort
import com.snowline.engine.model.ResortMatch
import com.snowline.engine.model.ResortPack
import com.snowline.engine.model.TrackPoint
import com.snowline.engine.resort.SpatialResortIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Loads the bundled worldwide offline ski resort spatial index and per-resort piste/lift packs
 * (from bundled assets or user-cached files in `filesDir/resort_packs/`).
 */
class ResortRepository(private val context: Context) {

    @Volatile
    private var spatialIndex: SpatialResortIndex? = null

    private val packCache = ConcurrentHashMap<String, ResortPack>()
    private val packsDir = File(context.filesDir, "resort_packs")

    suspend fun ensureLoaded(): SpatialResortIndex {
        spatialIndex?.let { return it }
        return withContext(Dispatchers.IO) {
            spatialIndex ?: loadIndexFromAssets().also { spatialIndex = it }
        }
    }

    fun getIndexIfLoaded(): SpatialResortIndex? = spatialIndex

    fun findResortSync(lat: Double, lon: Double): ResortMatch {
        val idx = spatialIndex ?: return ResortMatch(
            resort = null,
            isBackcountry = true,
            displayName = "Detecting...",
            parentArea = null,
            distanceToCentroidM = Double.POSITIVE_INFINITY,
            confidence = 0f
        )
        return idx.findResort(lat, lon)
    }

    suspend fun getAllResorts(): List<Resort> = ensureLoaded().allResorts()

    suspend fun searchLocal(query: String): List<Resort> {
        val q = query.trim().lowercase()
        val all = ensureLoaded().allResorts()
        if (q.isEmpty()) return all.sortedBy { it.name }
        return all.filter {
            it.name.lowercase().contains(q) ||
                it.country.lowercase().contains(q) ||
                it.region.lowercase().contains(q) ||
                (it.parentArea?.lowercase()?.contains(q) == true)
        }.sortedBy { it.name }
    }

    suspend fun findResort(lat: Double, lon: Double): ResortMatch =
        ensureLoaded().findResort(lat, lon)

    suspend fun getResortPack(resortId: String?): ResortPack? {
        if (resortId.isNullOrBlank()) return null
        packCache[resortId]?.let { return it }
        return withContext(Dispatchers.IO) {
            val loaded = loadPackFromDiskOrAssets(resortId)
            if (loaded != null) {
                packCache[resortId] = loaded
            }
            loaded
        }
    }

    /**
     * Returns a cached OpenSkiMap/OSM vector pack (`version >= 2`, < 14 days old) covering both
     * [resort] and [trackPoints], fetching live from Overpass if missing/stale and saving to disk.
     * Falls back cleanly to any cached/bundled pack while offline.
     */
    suspend fun getOrFetchResortPack(
        resort: Resort?,
        trackPoints: List<TrackPoint>,
        onlineRepository: ResortOnlineRepository,
        forceRefresh: Boolean = false
    ): ResortPack? {
        val validPts = trackPoints.filter { it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 }
        val packKey = when {
            resort != null -> resort.id
            validPts.isNotEmpty() -> {
                val mid = validPts[validPts.size / 2]
                String.format(Locale.US, "area_%.2f_%.2f", mid.latitude, mid.longitude)
            }
            else -> return null
        }

        val combinedBbox = computeCombinedBbox(resort, validPts)
        val localFile = File(packsDir, "$packKey.json")
        val existingPack = getResortPack(packKey)

        val isFresh = existingPack != null &&
            existingPack.version >= 2 &&
            localFile.exists() &&
            (System.currentTimeMillis() - localFile.lastModified()) < PACK_MAX_AGE_MS

        val coversPoints = existingPack != null && (validPts.isEmpty() || packCoversTrack(existingPack, validPts))

        if (!forceRefresh && isFresh && coversPoints) {
            return existingPack
        }

        if (combinedBbox != null) {
            val fetched = onlineRepository.fetchOpenSkiMapVectorPack(
                packKey = packKey,
                resortName = resort?.name ?: "Ski Area",
                bbox = combinedBbox
            )
            if (fetched != null) {
                saveResortPack(fetched)
                return fetched
            }
        }
        return existingPack
    }

    suspend fun saveResortPack(pack: ResortPack) = withContext(Dispatchers.IO) {
        packCache[pack.resortId] = pack
        runCatching {
            if (!packsDir.exists()) packsDir.mkdirs()
            val root = JSONObject().apply {
                put("resortId", pack.resortId)
                put("resortName", pack.resortName)
                put("version", pack.version)
                put(
                    "pistes",
                    JSONArray().apply {
                        for (p in pack.pistes) {
                            put(
                                JSONObject().apply {
                                    put("id", p.id)
                                    put("name", p.name)
                                    put("difficulty", p.difficulty.name)
                                    put("geometry", encodeGeometry(p.geometry))
                                }
                            )
                        }
                    }
                )
                put(
                    "lifts",
                    JSONArray().apply {
                        for (l in pack.lifts) {
                            put(
                                JSONObject().apply {
                                    put("id", l.id)
                                    put("name", l.name)
                                    put("liftType", l.liftType.name)
                                    put("baseElevationM", l.baseElevationM.toDouble())
                                    put("topElevationM", l.topElevationM.toDouble())
                                    put("geometry", encodeGeometry(l.geometry))
                                }
                            )
                        }
                    }
                )
            }
            File(packsDir, "${pack.resortId}.json").writeText(root.toString())
        }
    }

    private fun computeCombinedBbox(resort: Resort?, pts: List<TrackPoint>): BoundingBox? {
        var minLat = Double.POSITIVE_INFINITY
        var maxLat = Double.NEGATIVE_INFINITY
        var minLon = Double.POSITIVE_INFINITY
        var maxLon = Double.NEGATIVE_INFINITY
        var hasAny = false

        resort?.bbox?.let { b ->
            if (b.minLat.isFinite() && b.maxLat.isFinite() && b.minLon.isFinite() && b.maxLon.isFinite()) {
                minLat = minOf(minLat, b.minLat)
                maxLat = maxOf(maxLat, b.maxLat)
                minLon = minOf(minLon, b.minLon)
                maxLon = maxOf(maxLon, b.maxLon)
                hasAny = true
            }
        }
        for (p in pts) {
            minLat = minOf(minLat, p.latitude)
            maxLat = maxOf(maxLat, p.latitude)
            minLon = minOf(minLon, p.longitude)
            maxLon = maxOf(maxLon, p.longitude)
            hasAny = true
        }
        return if (hasAny) BoundingBox(minLat, maxLat, minLon, maxLon) else null
    }

    private fun packCoversTrack(pack: ResortPack, pts: List<TrackPoint>): Boolean {
        val allGeo = ArrayList<GeoPoint>()
        pack.pistes.forEach { allGeo.addAll(it.geometry) }
        pack.lifts.forEach { allGeo.addAll(it.geometry) }
        if (allGeo.isEmpty()) return false
        val bbox = BoundingBox.fromPoints(allGeo)
        val first = pts.first()
        val last = pts.last()
        val mid = pts[pts.size / 2]
        return bbox.contains(first.latitude, first.longitude, 0.02) &&
            bbox.contains(mid.latitude, mid.longitude, 0.02) &&
            bbox.contains(last.latitude, last.longitude, 0.02)
    }

    private fun encodeGeometry(geom: List<GeoPoint>): JSONArray = JSONArray().apply {
        for (pt in geom) {
            put(JSONArray().put(pt.lat).put(pt.lon))
        }
    }

    companion object {
        private const val PACK_MAX_AGE_MS = 14L * 24L * 60L * 60L * 1000L
    }

    fun isPackCached(resortId: String?): Boolean {
        if (resortId.isNullOrBlank()) return false
        if (packCache.containsKey(resortId)) return true
        if (File(packsDir, "$resortId.json").exists()) return true
        return resortId == "val_thorens"
    }

    private fun loadIndexFromAssets(): SpatialResortIndex {
        val raw = context.assets.open("resorts_index.json").bufferedReader().use { it.readText() }
        val arr = JSONArray(raw)
        val resorts = ArrayList<Resort>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val polyArr = o.getJSONArray("boundary")
            val poly = ArrayList<GeoPoint>(polyArr.length())
            for (j in 0 until polyArr.length()) {
                val pt = polyArr.getJSONArray(j)
                poly.add(GeoPoint(pt.getDouble(0), pt.getDouble(1)))
            }
            resorts.add(
                Resort(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    parentArea = o.optString("parentArea").takeIf { it.isNotBlank() && it != "null" },
                    country = o.getString("country"),
                    region = o.optString("region", ""),
                    centroidLat = o.getDouble("centroidLat"),
                    centroidLon = o.getDouble("centroidLon"),
                    baseElevationM = o.getInt("baseElevationM"),
                    summitElevationM = o.getInt("summitElevationM"),
                    boundary = poly,
                    dayPassPrice = o.optString("dayPassPrice").takeIf { it.isNotBlank() && it != "null" },
                    slopesKm = if (o.has("slopesKm") && !o.isNull("slopesKm")) o.optInt("slopesKm") else null,
                    liftsCount = if (o.has("liftsCount") && !o.isNull("liftsCount")) o.optInt("liftsCount") else null,
                    websiteUrl = o.optString("websiteUrl").takeIf { it.isNotBlank() && it != "null" },
                    skiresortSlug = o.optString("skiresortSlug").takeIf { it.isNotBlank() && it != "null" },
                    officialMapImageUrl = o.optString("officialMapImageUrl").takeIf { it.isNotBlank() && it != "null" }
                )
            )
        }
        return SpatialResortIndex(resorts)
    }

    private fun loadPackFromDiskOrAssets(resortId: String): ResortPack? {
        val localFile = File(packsDir, "$resortId.json")
        val rawJson = when {
            localFile.exists() -> runCatching { localFile.readText() }.getOrNull()
            else -> runCatching {
                context.assets.open("sample_packs/$resortId.json").bufferedReader().use { it.readText() }
            }.getOrNull()
        } ?: return null

        return runCatching { parseResortPack(rawJson) }.getOrNull()
    }

    private fun parseResortPack(raw: String): ResortPack {
        val obj = JSONObject(raw)
        val pistesArr = obj.optJSONArray("pistes") ?: JSONArray()
        val pistes = ArrayList<PisteFeature>(pistesArr.length())
        for (i in 0 until pistesArr.length()) {
            val p = pistesArr.getJSONObject(i)
            val geom = parseGeometry(p.getJSONArray("geometry"))
            val diff = runCatching {
                PisteDifficulty.valueOf(p.optString("difficulty", "UNKNOWN"))
            }.getOrDefault(PisteDifficulty.UNKNOWN)
            pistes.add(
                PisteFeature(
                    id = p.getString("id"),
                    name = p.getString("name"),
                    difficulty = diff,
                    geometry = geom
                )
            )
        }

        val liftsArr = obj.optJSONArray("lifts") ?: JSONArray()
        val lifts = ArrayList<LiftFeature>(liftsArr.length())
        for (i in 0 until liftsArr.length()) {
            val l = liftsArr.getJSONObject(i)
            val geom = parseGeometry(l.getJSONArray("geometry"))
            val lType = runCatching {
                LiftType.valueOf(l.optString("liftType", "UNKNOWN"))
            }.getOrDefault(LiftType.UNKNOWN)
            lifts.add(
                LiftFeature(
                    id = l.getString("id"),
                    name = l.getString("name"),
                    liftType = lType,
                    baseElevationM = l.optDouble("baseElevationM", 0.0).toFloat(),
                    topElevationM = l.optDouble("topElevationM", 0.0).toFloat(),
                    geometry = geom
                )
            )
        }

        return ResortPack(
            resortId = obj.getString("resortId"),
            resortName = obj.getString("resortName"),
            version = obj.optInt("version", 1),
            pistes = pistes,
            lifts = lifts
        )
    }

    private fun parseGeometry(arr: JSONArray): List<GeoPoint> {
        val out = ArrayList<GeoPoint>(arr.length())
        for (i in 0 until arr.length()) {
            val pair = arr.getJSONArray(i)
            out.add(GeoPoint(pair.getDouble(0), pair.getDouble(1)))
        }
        return out
    }
}
