package com.snowline.skitracker.data

import com.snowline.engine.model.BoundingBox
import com.snowline.engine.model.GeoPoint
import com.snowline.engine.model.LiftFeature
import com.snowline.engine.model.LiftType
import com.snowline.engine.model.PisteDifficulty
import com.snowline.engine.model.PisteFeature
import com.snowline.engine.model.Resort
import com.snowline.engine.model.ResortPack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.hypot

data class DailyForecast(
    val date: String,
    val snowfallCm: Float,
    val tempMaxC: Float,
    val tempMinC: Float
)

enum class WeatherCondition {
    CLEAR,
    PARTLY_CLOUDY,
    OVERCAST,
    FOG,
    DRIZZLE,
    RAIN,
    SNOWING,
    SHOWERS,
    SNOW_SHOWERS,
    THUNDERSTORM,
    VARIABLE
}

enum class SnowQuality {
    COLD_DRY,
    FIRM_SUMMIT_SOFT_BASE,
    WARM_SPRING,
    PACKED_WINTER
}

enum class WeatherSource {
    BLENDED,
    MET_NORWAY,
    OPEN_METEO
}

/**
 * Blended multi-model alpine weather combining **MET Norway (Locationforecast 2.0 / Yr.no)**
 * and **Open-Meteo Dual-Elevation (Base & Summit)** with zero API keys required.
 */
data class MountainWeather(
    val baseTempC: Float,
    val baseFeelsLikeC: Float,
    val summitTempC: Float,
    val summitFeelsLikeC: Float,
    val windKmh: Float,
    val windGustsKmh: Float,
    val freezingLevelM: Int?,
    val snowDepthCm: Int,
    val freshSnow72hCm: Float,
    val cloudCoverPct: Int?,
    val seaLevelPressureHpa: Float?,
    val condition: WeatherCondition,
    val snowQuality: SnowQuality,
    val isWindHoldRisk: Boolean,
    val source: WeatherSource,
    val forecast: List<DailyForecast>
)

data class DifficultyStats(
    val count: Int,
    val lengthKm: Float
)

data class OpenSkiMapDetails(
    val openSkiMapId: String,
    val skimapId: String?,
    val status: String?,
    val officialWebsite: String?,
    val green: DifficultyStats,
    val blue: DifficultyStats,
    val red: DifficultyStats,
    val black: DifficultyStats,
    val totalRunKm: Float,
    val totalLifts: Int
)

data class ResortOnlineBundle(
    val resortId: String,
    val weather: MountainWeather?,
    val openSkiMap: OpenSkiMapDetails?,
    val wikiSummary: String?,
    val heroImageUrl: String?,
    val officialMapImageUrl: String?,
    val officialMapPageUrl: String?,
    val skiresortPricesUrl: String,
    val skiresortMapUrl: String,
    val skiresortSnowReportUrl: String,
    val openSkiMapUrl: String?,
    val fetchedAtMs: Long = System.currentTimeMillis()
)

private data class OpenMeteoDual(
    val baseTempC: Float,
    val baseFeelsLikeC: Float,
    val summitTempC: Float,
    val summitFeelsLikeC: Float,
    val windKmh: Float,
    val windGustsKmh: Float,
    val snowDepthCm: Int,
    val freezingLevelM: Int?,
    val weatherCode: Int,
    val forecast: List<DailyForecast>
)

private data class MetNorwayReading(
    val summitTempC: Float,
    val windKmh: Float,
    val cloudCoverPct: Int?,
    val seaLevelPressureHpa: Float?
)

/**
 * Connects Snowline to free, no-API-key online snow & ski resort platforms:
 * - **MET Norway (Locationforecast 2.0 / Yr.no)** + **Open-Meteo Dual-Elevation** blended alpine weather
 * - **OpenSkiMap** (`api.openskimap.org` — global resort search, run/lift statistics, website & SkiMap.org ID)
 * - **Wikipedia REST API** (overview & hero photo)
 * - **Wikimedia Commons** (public/official ski trail map image lookup)
 * - **Skiresort.com** deep links for live lift-pass prices, snow reports, and official trail maps
 */
class ResortOnlineRepository {

    private val bundleCache = ConcurrentHashMap<String, ResortOnlineBundle>()
    private val weatherCache = ConcurrentHashMap<String, Pair<Long, MountainWeather>>()
    private val cacheTtlMs = 20L * 60L * 1000L // 20 minutes

    suspend fun fetchWeatherOnly(resort: Resort): MountainWeather? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        weatherCache[resort.id]?.let { (ts, weather) ->
            if (now - ts < cacheTtlMs) {
                return@withContext weather
            }
        }
        val fetched = runCatching { fetchBlendedWeather(resort) }.getOrNull() ?: return@withContext null
        weatherCache[resort.id] = now to fetched
        fetched
    }

    suspend fun searchGlobalResorts(
        query: String,
        languageCode: String = Locale.getDefault().language
    ): List<Resort> = withContext(Dispatchers.IO) {
        val lang = languageCode.lowercase(Locale.ROOT).take(2).ifBlank { "en" }
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val body = httpGet("https://api.openskimap.org/search?query=$encoded") ?: return@withContext emptyList()
        runCatching {
            val arr = JSONArray(body)
            val out = ArrayList<Resort>(minOf(arr.length(), 20))
            for (i in 0 until minOf(arr.length(), 20)) {
                val feat = arr.optJSONObject(i) ?: continue
                val props = feat.optJSONObject("properties") ?: continue
                if (props.optString("type") != "skiArea") continue
                val name = props.optString("name").takeIf { it.isNotBlank() } ?: continue
                val id = props.optString("id").takeIf { it.isNotBlank() } ?: continue
                val (lat, lon) = extractCentroid(feat.optJSONObject("geometry")) ?: continue
                val localizedPlaces = props.optJSONArray("places")?.optJSONObject(0)
                    ?.optJSONObject("localized")
                val place = localizedPlaces?.optJSONObject(lang) ?: localizedPlaces?.optJSONObject("en")
                val country = place?.optString("country").orEmpty().ifBlank { "Global" }
                val region = place?.optString("region").orEmpty()
                val stats = parseOpenSkiMapStats(props)
                val (baseM, summitM) = extractElevationBand(props)
                val website = props.optJSONArray("websites")?.optString(0)?.takeIf { it.isNotBlank() }
                val poly = listOf(
                    GeoPoint(lat - 0.02, lon - 0.02),
                    GeoPoint(lat - 0.02, lon + 0.02),
                    GeoPoint(lat + 0.02, lon + 0.02),
                    GeoPoint(lat + 0.02, lon - 0.02)
                )
                out.add(
                    Resort(
                        id = "osm_$id",
                        name = name,
                        parentArea = null,
                        country = country,
                        region = region,
                        centroidLat = lat,
                        centroidLon = lon,
                        baseElevationM = baseM,
                        summitElevationM = summitM,
                        boundary = poly,
                        dayPassPrice = null,
                        slopesKm = stats?.totalRunKm?.toInt()?.takeIf { it > 0 },
                        liftsCount = stats?.totalLifts?.takeIf { it > 0 },
                        websiteUrl = website,
                        skiresortSlug = slugify(name)
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    suspend fun fetchResortBundle(
        resort: Resort,
        languageCode: String = Locale.getDefault().language
    ): ResortOnlineBundle = withContext(Dispatchers.IO) {
        val lang = languageCode.lowercase(Locale.ROOT).take(2).ifBlank { "en" }
        val cacheKey = "${resort.id}_$lang"
        val now = System.currentTimeMillis()
        bundleCache[cacheKey]?.let { cached ->
            if (now - cached.fetchedAtMs < cacheTtlMs) {
                return@withContext cached
            }
        }

        val bundle = coroutineScope {
            val cachedWeather = weatherCache[resort.id]?.takeIf { now - it.first < cacheTtlMs }?.second
            val weatherDef = async { cachedWeather ?: runCatching { fetchBlendedWeather(resort) }.getOrNull() }
            val osmDef = async { runCatching { fetchOpenSkiMapDetails(resort) }.getOrNull() }
            val wikiDef = async { runCatching { fetchWikipediaSummary(resort, lang) }.getOrDefault(null to null) }
            val mapImgDef = async {
                resort.officialMapImageUrl
                    ?: runCatching { fetchCommonsTrailMapImage(resort) }.getOrNull()
            }

            val weather = weatherDef.await()
            if (weather != null && cachedWeather == null) {
                weatherCache[resort.id] = System.currentTimeMillis() to weather
            }
            val openSkiMap = osmDef.await()
            val (wikiSummary, heroUrl) = wikiDef.await()
            val mapImage = mapImgDef.await()

            val slug = resort.skiresortSlug?.takeIf { it.isNotBlank() } ?: slugify(resort.name)
            val skiresortPricesUrl = "https://www.skiresort.com/en/ski-resort/$slug/ski-passes/"
            val skiresortMapUrl = "https://www.skiresort.com/en/ski-resort/$slug/trail-map/"
            val skiresortSnowReportUrl = "https://www.skiresort.com/en/ski-resort/$slug/snow-report/"
            val skimapPageUrl = openSkiMap?.skimapId?.let { "https://skimap.org/skiareas/view/$it" }
            val openSkiMapUrl = openSkiMap?.openSkiMapId?.let { "https://openskimap.org/?obj=$it" }

            ResortOnlineBundle(
                resortId = resort.id,
                weather = weather,
                openSkiMap = openSkiMap,
                wikiSummary = wikiSummary,
                heroImageUrl = heroUrl,
                officialMapImageUrl = mapImage,
                officialMapPageUrl = skimapPageUrl ?: skiresortMapUrl,
                skiresortPricesUrl = skiresortPricesUrl,
                skiresortMapUrl = skiresortMapUrl,
                skiresortSnowReportUrl = skiresortSnowReportUrl,
                openSkiMapUrl = openSkiMapUrl
            )
        }
        bundleCache[cacheKey] = bundle
        bundle
    }

    private suspend fun fetchBlendedWeather(resort: Resort): MountainWeather? = coroutineScope {
        val openMeteoDef = async { runCatching { fetchOpenMeteoDual(resort) }.getOrNull() }
        val metNoDef = async { runCatching { fetchMetNorway(resort) }.getOrNull() }

        val om = openMeteoDef.await()
        val met = metNoDef.await()
        if (om == null && met == null) return@coroutineScope null

        val summitTemp = when {
            om != null && met != null -> (om.summitTempC + met.summitTempC) * 0.5f
            om != null -> om.summitTempC
            else -> met!!.summitTempC
        }
        val elevDiffM = (resort.summitElevationM - resort.baseElevationM).coerceAtLeast(0)
        val lapseOffset = elevDiffM * 0.0065f
        val baseTemp = om?.baseTempC ?: (summitTemp + lapseOffset)

        val windKmh = when {
            om != null && met != null -> (om.windKmh + met.windKmh) * 0.5f
            om != null -> om.windKmh
            else -> met!!.windKmh
        }
        val gustsKmh = maxOf(om?.windGustsKmh ?: 0f, windKmh * 1.35f)
        val summitFeels = om?.summitFeelsLikeC ?: estimateWindChill(summitTemp, windKmh)
        val baseFeels = om?.baseFeelsLikeC ?: estimateWindChill(baseTemp, windKmh * 0.7f)

        val forecast = om?.forecast ?: emptyList()
        val fresh72h = forecast.take(3).sumOf { it.snowfallCm.toDouble() }.toFloat()
        val freezeLevel = om?.freezingLevelM
        val snowQuality = classifySnowQuality(freezeLevel, resort.baseElevationM, resort.summitElevationM, baseTemp, summitTemp)
        val source = when {
            om != null && met != null -> WeatherSource.BLENDED
            met != null -> WeatherSource.MET_NORWAY
            else -> WeatherSource.OPEN_METEO
        }
        val condition = when {
            om != null -> wmoCondition(om.weatherCode)
            (met?.cloudCoverPct ?: 0) >= 75 -> WeatherCondition.OVERCAST
            (met?.cloudCoverPct ?: 0) >= 35 -> WeatherCondition.PARTLY_CLOUDY
            else -> WeatherCondition.CLEAR
        }

        MountainWeather(
            baseTempC = baseTemp,
            baseFeelsLikeC = baseFeels,
            summitTempC = summitTemp,
            summitFeelsLikeC = summitFeels,
            windKmh = windKmh,
            windGustsKmh = gustsKmh,
            freezingLevelM = freezeLevel,
            snowDepthCm = om?.snowDepthCm ?: 0,
            freshSnow72hCm = fresh72h,
            cloudCoverPct = met?.cloudCoverPct,
            seaLevelPressureHpa = met?.seaLevelPressureHpa,
            condition = condition,
            snowQuality = snowQuality,
            isWindHoldRisk = gustsKmh >= 60f || windKmh >= 45f,
            source = source,
            forecast = forecast
        )
    }

    private fun fetchOpenMeteoDual(resort: Resort): OpenMeteoDual? {
        val baseElev = resort.baseElevationM.coerceAtLeast(0)
        val summitElev = resort.summitElevationM.coerceAtLeast(baseElev)
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f,%.4f&longitude=%.4f,%.4f" +
                "&elevation=%d,%d" +
                "&current=temperature_2m,apparent_temperature,wind_speed_10m,wind_gusts_10m,snow_depth,weather_code" +
                "&hourly=freezing_level_height" +
                "&daily=snowfall_sum,temperature_2m_max,temperature_2m_min&forecast_days=5&timezone=auto",
            resort.centroidLat, resort.centroidLat,
            resort.centroidLon, resort.centroidLon,
            baseElev, summitElev
        )
        val body = httpGet(url)?.trim() ?: return null
        val baseObj: JSONObject
        val summitObj: JSONObject
        if (body.startsWith("[")) {
            val arr = JSONArray(body)
            if (arr.length() < 2) return null
            baseObj = arr.getJSONObject(0)
            summitObj = arr.getJSONObject(1)
        } else {
            val single = JSONObject(body)
            baseObj = single
            summitObj = single
        }

        val baseCur = baseObj.optJSONObject("current") ?: return null
        val summitCur = summitObj.optJSONObject("current") ?: baseCur
        val baseTemp = baseCur.optDouble("temperature_2m", Double.NaN).toFloat()
        val summitTemp = summitCur.optDouble("temperature_2m", Double.NaN).toFloat()
        if (baseTemp.isNaN() || summitTemp.isNaN()) return null

        val baseFeels = baseCur.optDouble("apparent_temperature", baseTemp.toDouble()).toFloat()
        val summitFeels = summitCur.optDouble("apparent_temperature", summitTemp.toDouble()).toFloat()
        val wind = summitCur.optDouble("wind_speed_10m", 0.0).toFloat()
        val gusts = summitCur.optDouble("wind_gusts_10m", wind.toDouble()).toFloat()
        val snowM = summitCur.optDouble("snow_depth", 0.0)
        val wmo = summitCur.optInt("weather_code", 0)

        // Match current hour's freezing level height
        var freezeM: Int? = null
        val hourly = summitObj.optJSONObject("hourly")
        val curHourPrefix = summitCur.optString("time").take(13) // "YYYY-MM-DDTHH"
        if (hourly != null) {
            val times = hourly.optJSONArray("time")
            val levels = hourly.optJSONArray("freezing_level_height")
            if (times != null && levels != null) {
                var idx = 0
                for (i in 0 until times.length()) {
                    if (times.optString(i).startsWith(curHourPrefix)) {
                        idx = i
                        break
                    }
                }
                val lv = levels.optDouble(idx, Double.NaN)
                if (!lv.isNaN()) freezeM = lv.toInt().coerceAtLeast(0)
            }
        }

        // Base-level daily temps + summit snowfall
        val forecast = ArrayList<DailyForecast>(5)
        val baseDaily = baseObj.optJSONObject("daily")
        val summitDaily = summitObj.optJSONObject("daily") ?: baseDaily
        if (baseDaily != null) {
            val dates = baseDaily.optJSONArray("time")
            val maxs = baseDaily.optJSONArray("temperature_2m_max")
            val mins = baseDaily.optJSONArray("temperature_2m_min")
            val snows = summitDaily?.optJSONArray("snowfall_sum")
            val n = dates?.length() ?: 0
            for (i in 0 until n) {
                forecast.add(
                    DailyForecast(
                        date = dates?.optString(i).orEmpty(),
                        snowfallCm = snows?.optDouble(i, 0.0)?.toFloat() ?: 0f,
                        tempMaxC = maxs?.optDouble(i, 0.0)?.toFloat() ?: 0f,
                        tempMinC = mins?.optDouble(i, 0.0)?.toFloat() ?: 0f
                    )
                )
            }
        }

        return OpenMeteoDual(
            baseTempC = baseTemp,
            baseFeelsLikeC = baseFeels,
            summitTempC = summitTemp,
            summitFeelsLikeC = summitFeels,
            windKmh = wind,
            windGustsKmh = gusts,
            snowDepthCm = (snowM * 100.0).toInt().coerceAtLeast(0),
            freezingLevelM = freezeM,
            weatherCode = wmo,
            forecast = forecast
        )
    }

    private fun fetchMetNorway(resort: Resort): MetNorwayReading? {
        val elev = resort.summitElevationM.coerceAtLeast(0)
        val url = String.format(
            Locale.US,
            "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=%.4f&lon=%.4f&altitude=%d",
            resort.centroidLat,
            resort.centroidLon,
            elev
        )
        val body = httpGet(
            url,
            userAgent = "SnowlineAndroid/1.0 (https://github.com/snowline-app)"
        ) ?: return null
        val instant = JSONObject(body)
            .optJSONObject("properties")
            ?.optJSONArray("timeseries")
            ?.optJSONObject(0)
            ?.optJSONObject("data")
            ?.optJSONObject("instant")
            ?.optJSONObject("details") ?: return null
        val temp = instant.optDouble("air_temperature", Double.NaN).toFloat()
        if (temp.isNaN()) return null
        val windMps = instant.optDouble("wind_speed", 0.0).toFloat()
        val clouds = instant.optDouble("cloud_area_fraction", Double.NaN)
        val pressure = instant.optDouble("air_pressure_at_sea_level", Double.NaN)
        return MetNorwayReading(
            summitTempC = temp,
            windKmh = windMps * 3.6f,
            cloudCoverPct = if (!clouds.isNaN()) clouds.toInt() else null,
            seaLevelPressureHpa = if (!pressure.isNaN()) pressure.toFloat() else null
        )
    }

    private fun classifySnowQuality(
        freezingLevelM: Int?,
        baseElevM: Int,
        summitElevM: Int,
        baseTempC: Float,
        summitTempC: Float
    ): SnowQuality = when {
        freezingLevelM != null && summitElevM > 0 && freezingLevelM < baseElevM -> SnowQuality.COLD_DRY
        freezingLevelM != null && summitElevM > 0 && freezingLevelM <= summitElevM -> SnowQuality.FIRM_SUMMIT_SOFT_BASE
        summitTempC <= -4f && baseTempC <= 0f -> SnowQuality.COLD_DRY
        baseTempC > 2f -> SnowQuality.WARM_SPRING
        else -> SnowQuality.PACKED_WINTER
    }

    private fun estimateWindChill(tempC: Float, windKmh: Float): Float {
        if (tempC > 10f || windKmh < 4.8f) return tempC
        val v = Math.pow(windKmh.toDouble(), 0.16)
        return (13.12 + 0.6215 * tempC - 11.37 * v + 0.3965 * tempC * v).toFloat()
    }

    private fun fetchOpenSkiMapDetails(resort: Resort): OpenSkiMapDetails? {
        val cleanQuery = resort.name.substringBefore(",").substringBefore("–").trim()
        val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
        val body = httpGet("https://api.openskimap.org/search?query=$encoded") ?: return null
        val arr = JSONArray(body)
        var bestProps: JSONObject? = null
        var bestScore = Double.POSITIVE_INFINITY

        for (i in 0 until arr.length()) {
            val feat = arr.optJSONObject(i) ?: continue
            val props = feat.optJSONObject("properties") ?: continue
            if (props.optString("type") != "skiArea") continue
            val (lat, lon) = extractCentroid(feat.optJSONObject("geometry")) ?: continue
            val dist = hypot(lat - resort.centroidLat, lon - resort.centroidLon)
            if (dist < bestScore) {
                bestScore = dist
                bestProps = props
            }
        }
        val props = bestProps ?: return null
        if (bestScore > 0.35) return null
        return parseOpenSkiMapStats(props)
    }

    private fun parseOpenSkiMapStats(props: JSONObject): OpenSkiMapDetails? {
        val id = props.optString("id").takeIf { it.isNotBlank() } ?: return null
        var skimapId: String? = null
        val sources = props.optJSONArray("sources")
        if (sources != null) {
            for (i in 0 until sources.length()) {
                val src = sources.optJSONObject(i) ?: continue
                if (src.optString("type") == "skimap.org") {
                    skimapId = src.optString("id").takeIf { it.isNotBlank() }
                    break
                }
            }
        }
        val website = props.optJSONArray("websites")?.optString(0)?.takeIf { it.isNotBlank() }
        val status = props.optString("status").takeIf { it.isNotBlank() }
        val stats = props.optJSONObject("statistics")
        val byDiff = stats?.optJSONObject("runs")
            ?.optJSONObject("byActivity")
            ?.optJSONObject("downhill")
            ?.optJSONObject("byDifficulty")

        fun diffStats(key: String): DifficultyStats {
            val o = byDiff?.optJSONObject(key) ?: return DifficultyStats(0, 0f)
            return DifficultyStats(
                count = o.optInt("count", 0),
                lengthKm = o.optDouble("lengthInKm", 0.0).toFloat()
            )
        }

        val green = diffStats("novice")
        val blue = diffStats("easy")
        val red = diffStats("intermediate")
        val black = diffStats("advanced")
        val expert = diffStats("expert")
        val combinedBlack = DifficultyStats(black.count + expert.count, black.lengthKm + expert.lengthKm)
        val totalKm = green.lengthKm + blue.lengthKm + red.lengthKm + combinedBlack.lengthKm

        var totalLifts = 0
        val liftByType = stats?.optJSONObject("lifts")?.optJSONObject("byType")
        if (liftByType != null) {
            val keys = liftByType.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                totalLifts += liftByType.optJSONObject(k)?.optInt("count", 0) ?: 0
            }
        }

        return OpenSkiMapDetails(
            openSkiMapId = id,
            skimapId = skimapId,
            status = status,
            officialWebsite = website,
            green = green,
            blue = blue,
            red = red,
            black = combinedBlack,
            totalRunKm = totalKm,
            totalLifts = totalLifts
        )
    }

    private fun fetchWikipediaSummary(resort: Resort, languageCode: String): Pair<String?, String?> {
        val cleanName = resort.name.substringBefore(",").trim()
        val queries = if (languageCode == "de") {
            listOf(
                "de" to cleanName,
                "de" to "$cleanName (Skigebiet)",
                "de" to "Skigebiet $cleanName",
                "en" to cleanName,
                "en" to "$cleanName ski resort"
            )
        } else {
            listOf(
                "en" to cleanName,
                "en" to "$cleanName ski resort"
            )
        }
        for ((hostLang, title) in queries) {
            val slug = URLEncoder.encode(title.replace(' ', '_'), "UTF-8")
            val body = httpGet("https://$hostLang.wikipedia.org/api/rest_v1/page/summary/$slug") ?: continue
            val json = runCatching { JSONObject(body) }.getOrNull() ?: continue
            if (json.optString("type") == "disambiguation") continue
            val extract = json.optString("extract").takeIf { it.isNotBlank() }
            val img = json.optJSONObject("thumbnail")?.optString("source")?.takeIf { it.isNotBlank() }
            if (extract != null) return extract to img
        }
        return null to null
    }

    private fun fetchCommonsTrailMapImage(resort: Resort): String? {
        val cleanName = resort.name.substringBefore(",").substringBefore("–").trim()
        val query = URLEncoder.encode("$cleanName piste map OR ski map OR trail map", "UTF-8")
        val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search" +
            "&gsrnamespace=6&gsrsearch=$query&gsrlimit=6&prop=imageinfo&iiprop=url|mime|size&iiurlwidth=1280&format=json"
        val body = httpGet(url) ?: return null
        val pages = JSONObject(body).optJSONObject("query")?.optJSONObject("pages") ?: return null
        val keys = pages.keys()
        while (keys.hasNext()) {
            val page = pages.optJSONObject(keys.next()) ?: continue
            val title = page.optString("title").lowercase(Locale.US)
            val isLikelyMap = title.contains("map") || title.contains("piste") || title.contains("plan")
            if (!isLikelyMap) continue
            val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
            val mime = info.optString("mime")
            if (!mime.startsWith("image/") || mime.contains("svg")) continue
            val width = info.optInt("width", 0)
            if (width < 400) continue
            return info.optString("thumburl").takeIf { it.isNotBlank() }
                ?: info.optString("url").takeIf { it.isNotBlank() }
        }
        return null
    }

    private fun extractCentroid(geom: JSONObject?): Pair<Double, Double>? {
        geom ?: return null
        val type = geom.optString("type")
        val coords = geom.optJSONArray("coordinates") ?: return null
        return when (type) {
            "Point" -> {
                if (coords.length() >= 2) coords.optDouble(1) to coords.optDouble(0) else null
            }
            "Polygon" -> {
                val ring = coords.optJSONArray(0) ?: return null
                averageRing(ring)
            }
            "MultiPolygon" -> {
                val firstPoly = coords.optJSONArray(0)?.optJSONArray(0) ?: return null
                averageRing(firstPoly)
            }
            else -> null
        }
    }

    private fun averageRing(ring: JSONArray): Pair<Double, Double>? {
        if (ring.length() == 0) return null
        var sumLat = 0.0
        var sumLon = 0.0
        var count = 0
        for (i in 0 until ring.length()) {
            val pt = ring.optJSONArray(i) ?: continue
            if (pt.length() >= 2) {
                sumLon += pt.optDouble(0)
                sumLat += pt.optDouble(1)
                count++
            }
        }
        return if (count > 0) (sumLat / count) to (sumLon / count) else null
    }

    private fun extractElevationBand(props: JSONObject): Pair<Int, Int> {
        val downhill = props.optJSONObject("statistics")
            ?.optJSONObject("runs")
            ?.optJSONObject("byActivity")
            ?.optJSONObject("downhill")
        val min = downhill?.optDouble("minElevation", Double.NaN)
        val max = downhill?.optDouble("maxElevation", Double.NaN)
        val base = if (min != null && !min.isNaN() && min > 0) min.toInt() else 0
        val summit = if (max != null && !max.isNaN() && max > 0) max.toInt() else 0
        return base to summit
    }

    private fun wmoCondition(code: Int): WeatherCondition = when (code) {
        0 -> WeatherCondition.CLEAR
        1, 2 -> WeatherCondition.PARTLY_CLOUDY
        3 -> WeatherCondition.OVERCAST
        45, 48 -> WeatherCondition.FOG
        51, 53, 55 -> WeatherCondition.DRIZZLE
        61, 63, 65 -> WeatherCondition.RAIN
        71, 73, 75, 77 -> WeatherCondition.SNOWING
        80, 81, 82 -> WeatherCondition.SHOWERS
        85, 86 -> WeatherCondition.SNOW_SHOWERS
        95, 96, 99 -> WeatherCondition.THUNDERSTORM
        else -> WeatherCondition.VARIABLE
    }

    private fun slugify(name: String): String =
        name.lowercase(Locale.US)
            .substringBefore(",")
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')

    /**
     * Fetches crisp vector pistes and lifts for a ski area from OpenStreetMap's Overpass API
     * (the upstream source used by OpenSkiMap), inheriting tags from piste relations and
     * deduplicating fragmented way names by piste ref.
     */
    suspend fun fetchOpenSkiMapVectorPack(
        packKey: String,
        resortName: String,
        bbox: BoundingBox
    ): ResortPack? = withContext(Dispatchers.IO) {
        if (!bbox.minLat.isFinite() || !bbox.maxLat.isFinite() ||
            !bbox.minLon.isFinite() || !bbox.maxLon.isFinite()
        ) return@withContext null

        val pad = 0.015
        val centerLat = ((bbox.minLat + bbox.maxLat) * 0.5).coerceIn(-85.0, 85.0)
        val centerLon = ((bbox.minLon + bbox.maxLon) * 0.5).coerceIn(-180.0, 180.0)
        val maxHalfSpan = 0.175 // 0.35 deg total max span
        val south = maxOf(centerLat - maxHalfSpan, (bbox.minLat - pad).coerceAtLeast(-85.0))
        val north = minOf(centerLat + maxHalfSpan, (bbox.maxLat + pad).coerceAtMost(85.0))
        val west = maxOf(centerLon - maxHalfSpan, (bbox.minLon - pad).coerceAtLeast(-180.0))
        val east = minOf(centerLon + maxHalfSpan, (bbox.maxLon + pad).coerceAtMost(180.0))

        val query = String.format(
            Locale.US,
            "[out:json][timeout:15];(" +
                "way[\"piste:type\"=\"downhill\"](%.4f,%.4f,%.4f,%.4f);" +
                "relation[\"piste:type\"=\"downhill\"](%.4f,%.4f,%.4f,%.4f);" +
                "way[\"aerialway\"~\"^(cable_car|gondola|mixed_lift|chair_lift|drag_lift|t-bar|j-bar|platter|rope_tow|magic_carpet)$\"](%.4f,%.4f,%.4f,%.4f);" +
                ");out body geom;",
            south, west, north, east,
            south, west, north, east,
            south, west, north, east
        )
        val postBody = "data=" + URLEncoder.encode(query, "UTF-8")
        val endpoints = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter"
        )
        var responseJson: String? = null
        for (ep in endpoints) {
            responseJson = httpPost(ep, postBody)
            if (!responseJson.isNullOrBlank()) break
        }
        val body = responseJson ?: return@withContext null
        runCatching { parseOverpassResortPack(packKey, resortName, body) }.getOrNull()
    }

    private fun parseOverpassResortPack(
        packKey: String,
        resortName: String,
        jsonBody: String
    ): ResortPack? {
        val elements = JSONObject(jsonBody).optJSONArray("elements") ?: return null
        val relTagsByWay = HashMap<Long, JSONObject>()

        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            if (el.optString("type") != "relation") continue
            val tags = el.optJSONObject("tags") ?: continue
            val members = el.optJSONArray("members") ?: continue
            for (j in 0 until members.length()) {
                val m = members.optJSONObject(j) ?: continue
                if (m.optString("type") == "way") {
                    relTagsByWay.putIfAbsent(m.optLong("ref"), tags)
                }
            }
        }

        data class RawPiste(
            val id: String,
            val ref: String?,
            val name: String?,
            val difficulty: PisteDifficulty,
            val geometry: List<GeoPoint>
        )

        val rawPistes = ArrayList<RawPiste>()
        val lifts = ArrayList<LiftFeature>()
        val shortestNameByRef = HashMap<String, String>()

        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            if (el.optString("type") != "way") continue
            val tags = el.optJSONObject("tags") ?: continue
            val geomArr = el.optJSONArray("geometry") ?: continue
            if (geomArr.length() < 2) continue

            val pts = ArrayList<GeoPoint>(geomArr.length())
            for (j in 0 until geomArr.length()) {
                val p = geomArr.optJSONObject(j) ?: continue
                val lat = p.optDouble("lat", Double.NaN)
                val lon = p.optDouble("lon", Double.NaN)
                if (!lat.isNaN() && !lon.isNaN()) pts.add(GeoPoint(lat, lon))
            }
            if (pts.size < 2) continue

            val id = el.optLong("id").toString()
            if (tags.optString("piste:type") == "downhill") {
                val rtags = relTagsByWay[el.optLong("id")]
                val name = pickTag(tags, rtags, "piste:name", "name")
                val ref = pickTag(tags, rtags, "piste:ref", "ref")
                val diffStr = pickTag(tags, rtags, "piste:difficulty")?.lowercase(Locale.US)
                val diff = mapOsmDifficulty(diffStr)
                if (!ref.isNullOrBlank() && !name.isNullOrBlank()) {
                    val key = ref.lowercase(Locale.US)
                    val prev = shortestNameByRef[key]
                    if (prev == null || name.length < prev.length) {
                        shortestNameByRef[key] = name
                    }
                }
                rawPistes.add(RawPiste(id, ref, name, diff, pts))
            } else if (tags.has("aerialway")) {
                val aerial = tags.optString("aerialway").lowercase(Locale.US)
                val liftType = mapOsmLiftType(aerial)
                val name = tags.optString("name").takeIf { it.isNotBlank() }
                    ?: tags.optString("ref").takeIf { it.isNotBlank() }
                    ?: liftType.label
                lifts.add(
                    LiftFeature(
                        id = "lift_$id",
                        name = name,
                        liftType = liftType,
                        baseElevationM = 0f,
                        topElevationM = 0f,
                        geometry = pts
                    )
                )
            }
        }

        val pistes = rawPistes.map { rp ->
            val cleanName = if (!rp.ref.isNullOrBlank()) {
                val unified = shortestNameByRef[rp.ref.lowercase(Locale.US)] ?: rp.name
                when {
                    unified.isNullOrBlank() -> "Piste ${rp.ref}"
                    unified.contains(rp.ref, ignoreCase = true) -> unified
                    else -> "#${rp.ref} $unified"
                }
            } else {
                rp.name.orEmpty()
            }
            PisteFeature(
                id = "piste_${rp.id}",
                name = cleanName,
                difficulty = rp.difficulty,
                geometry = rp.geometry
            )
        }

        if (pistes.isEmpty() && lifts.isEmpty()) return null
        return ResortPack(
            resortId = packKey,
            resortName = resortName,
            version = 2,
            pistes = pistes,
            lifts = lifts
        )
    }

    private fun pickTag(primary: JSONObject, fallback: JSONObject?, vararg keys: String): String? {
        for (k in keys) {
            val v = primary.optString(k).trim()
            if (v.isNotEmpty()) return v
        }
        if (fallback != null) {
            for (k in keys) {
                val v = fallback.optString(k).trim()
                if (v.isNotEmpty()) return v
            }
        }
        return null
    }

    private fun mapOsmDifficulty(raw: String?): PisteDifficulty = when (raw) {
        "novice" -> PisteDifficulty.NOVICE
        "easy" -> PisteDifficulty.EASY
        "intermediate" -> PisteDifficulty.INTERMEDIATE
        "advanced", "expert" -> PisteDifficulty.ADVANCED
        "freeride", "extreme" -> PisteDifficulty.FREERIDE
        else -> PisteDifficulty.UNKNOWN
    }

    private fun mapOsmLiftType(raw: String): LiftType = when (raw) {
        "gondola", "mixed_lift" -> LiftType.GONDOLA
        "chair_lift" -> LiftType.CHAIR_LIFT
        "cable_car" -> LiftType.CABLE_CAR
        "t-bar", "drag_lift", "j-bar" -> LiftType.T_BAR
        "platter", "rope_tow" -> LiftType.PLATTER
        "magic_carpet" -> LiftType.MAGIC_CARPET
        else -> LiftType.UNKNOWN
    }

    private fun httpGet(
        urlStr: String,
        userAgent: String = "SnowlineAndroid/1.0"
    ): String? = runCatching {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun httpPost(
        urlStr: String,
        formBody: String,
        userAgent: String = "SnowlineAndroid/1.0"
    ): String? = runCatching {
        val bytes = formBody.toByteArray(Charsets.UTF_8)
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
            setFixedLengthStreamingMode(bytes.size)
        }
        try {
            conn.outputStream.use { it.write(bytes) }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
