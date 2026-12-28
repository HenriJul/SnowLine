package com.snowline.skitracker.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.snowline.engine.model.GeoPoint
import com.snowline.engine.model.Resort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

enum class UnitSystem { METRIC, IMPERIAL }

enum class AppLanguage(val tag: String?, val nativeLabel: String) {
    SYSTEM(null, "System"),
    ENGLISH("en", "English"),
    GERMAN("de", "Deutsch")
}

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class MapLayerStyle(val label: String) {
    TOPO_PISTES("Topo + Pistes"),
    SATELLITE_PISTES("Satellite"),
    VECTOR_PISTES("Vector"),
    OFFLINE("Offline")
}

data class AppPreferences(
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val mapLayerStyle: MapLayerStyle = MapLayerStyle.TOPO_PISTES,
    val autoPauseEnabled: Boolean = true,
    val coldEcoModeEnabled: Boolean = true,
    val volumeButtonShortcut: Boolean = true,
    val fallDetectionEnabled: Boolean = false,
    val dynamicColorEnabled: Boolean = false,
    val map3dPitchEnabled: Boolean = true,
    val mapColorMode: MapColorMode = MapColorMode.SPEED,
    val driveProtectionEnabled: Boolean = true,
    val bookmarkedResortIds: Set<String> = emptySet(),
    val customBookmarkedResorts: List<Resort> = emptyList()
)

enum class MapColorMode(val label: String) {
    SPEED("Speed"),
    ALTITUDE("Altitude"),
    SLOPE("Slope °")
}

/**
 * Lightweight zero-overhead SharedPreferences store exposed as a reactive [StateFlow].
 */
class PreferencesStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("snowline_prefs", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppPreferences> = _state.asStateFlow()

    private fun load(): AppPreferences = AppPreferences(
        unitSystem = enumValueOrDefault(prefs.getString("unit_system", null), UnitSystem.METRIC),
        appLanguage = enumValueOrDefault(prefs.getString("app_language", null), AppLanguage.SYSTEM),
        themeMode = enumValueOrDefault(prefs.getString("theme_mode", null), ThemeMode.SYSTEM),
        mapLayerStyle = enumValueOrDefault(prefs.getString("map_layer_style", null), MapLayerStyle.TOPO_PISTES),
        autoPauseEnabled = prefs.getBoolean("auto_pause", true),
        coldEcoModeEnabled = prefs.getBoolean("cold_eco", true),
        volumeButtonShortcut = prefs.getBoolean("volume_shortcut", true),
        fallDetectionEnabled = prefs.getBoolean("fall_detection", false),
        dynamicColorEnabled = prefs.getBoolean("dynamic_color", false),
        map3dPitchEnabled = prefs.getBoolean("map_3d", true),
        mapColorMode = enumValueOrDefault(prefs.getString("map_color_mode", null), MapColorMode.SPEED),
        driveProtectionEnabled = prefs.getBoolean("drive_protection", true),
        bookmarkedResortIds = prefs.getStringSet("bookmarked_resort_ids", emptySet())?.toSet().orEmpty(),
        customBookmarkedResorts = decodeCustomResorts(prefs.getString("bookmarked_custom_resorts", null))
    )

    fun update(transform: (AppPreferences) -> AppPreferences) {
        _state.update { current ->
            val next = transform(current)
            prefs.edit {
                putString("unit_system", next.unitSystem.name)
                putString("app_language", next.appLanguage.name)
                putString("theme_mode", next.themeMode.name)
                putString("map_layer_style", next.mapLayerStyle.name)
                putBoolean("auto_pause", next.autoPauseEnabled)
                putBoolean("cold_eco", next.coldEcoModeEnabled)
                putBoolean("volume_shortcut", next.volumeButtonShortcut)
                putBoolean("fall_detection", next.fallDetectionEnabled)
                putBoolean("dynamic_color", next.dynamicColorEnabled)
                putBoolean("map_3d", next.map3dPitchEnabled)
                putString("map_color_mode", next.mapColorMode.name)
                putBoolean("drive_protection", next.driveProtectionEnabled)
                putStringSet("bookmarked_resort_ids", next.bookmarkedResortIds)
                putString("bookmarked_custom_resorts", encodeCustomResorts(next.customBookmarkedResorts))
            }
            next
        }
    }

    /**
     * Toggles a resort bookmark. For online-only OpenSkiMap resorts (`id.startsWith("osm_")`),
     * stores lightweight metadata so it stays browsable in the Saved tab even offline.
     */
    fun toggleBookmark(resort: Resort) {
        update { current ->
            val removing = resort.id in current.bookmarkedResortIds
            val nextIds = if (removing) {
                current.bookmarkedResortIds - resort.id
            } else {
                current.bookmarkedResortIds + resort.id
            }
            val nextCustom = if (resort.id.startsWith("osm_")) {
                if (removing) {
                    current.customBookmarkedResorts.filterNot { it.id == resort.id }
                } else {
                    (current.customBookmarkedResorts.filterNot { it.id == resort.id } + resort)
                }
            } else {
                current.customBookmarkedResorts
            }
            current.copy(
                bookmarkedResortIds = nextIds,
                customBookmarkedResorts = nextCustom
            )
        }
    }

    /** Merges restored bookmarks from a backup archive without overwriting existing ones. */
    fun mergeBookmarks(ids: Set<String>, customResorts: List<Resort>): Int {
        var added = 0
        update { current ->
            val newIds = ids - current.bookmarkedResortIds
            added = newIds.size
            val mergedCustom = (current.customBookmarkedResorts + customResorts).distinctBy { it.id }
            current.copy(
                bookmarkedResortIds = current.bookmarkedResortIds + ids,
                customBookmarkedResorts = mergedCustom
            )
        }
        return added
    }

    private fun encodeCustomResorts(resorts: List<Resort>): String {
        val arr = JSONArray()
        for (r in resorts) {
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("name", r.name)
                    put("parentArea", r.parentArea)
                    put("country", r.country)
                    put("region", r.region)
                    put("centroidLat", r.centroidLat)
                    put("centroidLon", r.centroidLon)
                    put("baseElevationM", r.baseElevationM)
                    put("summitElevationM", r.summitElevationM)
                    put("dayPassPrice", r.dayPassPrice)
                    put("slopesKm", r.slopesKm)
                    put("liftsCount", r.liftsCount)
                    put("websiteUrl", r.websiteUrl)
                    put("skiresortSlug", r.skiresortSlug)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeCustomResorts(raw: String?): List<Resort> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<Resort>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val lat = o.optDouble("centroidLat", Double.NaN)
                val lon = o.optDouble("centroidLon", Double.NaN)
                if (lat.isNaN() || lon.isNaN()) continue
                val poly = listOf(
                    GeoPoint(lat - 0.02, lon - 0.02),
                    GeoPoint(lat - 0.02, lon + 0.02),
                    GeoPoint(lat + 0.02, lon + 0.02),
                    GeoPoint(lat + 0.02, lon - 0.02)
                )
                out.add(
                    Resort(
                        id = o.getString("id"),
                        name = o.getString("name"),
                        parentArea = o.optString("parentArea").takeIf { it.isNotBlank() && it != "null" },
                        country = o.optString("country", "Global"),
                        region = o.optString("region", ""),
                        centroidLat = lat,
                        centroidLon = lon,
                        baseElevationM = o.optInt("baseElevationM", 0),
                        summitElevationM = o.optInt("summitElevationM", 0),
                        boundary = poly,
                        dayPassPrice = o.optString("dayPassPrice").takeIf { it.isNotBlank() && it != "null" },
                        slopesKm = if (o.has("slopesKm") && !o.isNull("slopesKm")) o.optInt("slopesKm") else null,
                        liftsCount = if (o.has("liftsCount") && !o.isNull("liftsCount")) o.optInt("liftsCount") else null,
                        websiteUrl = o.optString("websiteUrl").takeIf { it.isNotBlank() && it != "null" },
                        skiresortSlug = o.optString("skiresortSlug").takeIf { it.isNotBlank() && it != "null" }
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    private inline fun <reified T : Enum<T>> enumValueOrDefault(raw: String?, default: T): T =
        if (raw == null) default else runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
}
