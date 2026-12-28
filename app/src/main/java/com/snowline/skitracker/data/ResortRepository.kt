package com.snowline.skitracker.data

import android.content.Context
import com.snowline.engine.model.GeoPoint
import com.snowline.engine.model.LiftFeature
import com.snowline.engine.model.LiftType
import com.snowline.engine.model.PisteDifficulty
import com.snowline.engine.model.PisteFeature
import com.snowline.engine.model.Resort
import com.snowline.engine.model.ResortMatch
import com.snowline.engine.model.ResortPack
import com.snowline.engine.resort.SpatialResortIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
