package com.snowline.skitracker.data

import android.content.Context
import com.snowline.engine.model.Resort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import java.util.concurrent.ConcurrentHashMap

data class OfflineRegionUiState(
    val regionId: Long,
    val resortId: String,
    val resortName: String,
    val completedResources: Long,
    val requiredResources: Long,
    val sizeBytes: Long,
    val isComplete: Boolean,
    val isDownloading: Boolean,
    val error: String? = null
) {
    val progress: Float
        get() = if (requiredResources > 0L) {
            (completedResources.toFloat() / requiredResources.toFloat()).coerceIn(0f, 1f)
        } else 0f
}

/**
 * Manages MapLibre offline tile regions for ski resorts using the bundled
 * `asset://topo_pistes_style.json` (OpenTopoMap + OpenSnowMap pistes overlay, zoom 11–15).
 */
class OfflineMapManager(private val context: Context) {

    private val offlineManager: OfflineManager by lazy {
        OfflineManager.getInstance(context).apply {
            setOfflineMapboxTileCountLimit(20_000L)
        }
    }

    private val regionHandles = ConcurrentHashMap<String, OfflineRegion>()
    private val _regions = MutableStateFlow<Map<String, OfflineRegionUiState>>(emptyMap())
    val regions: StateFlow<Map<String, OfflineRegionUiState>> = _regions.asStateFlow()

    fun refreshRegions() {
        runCatching {
            offlineManager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
                override fun onList(offlineRegions: Array<OfflineRegion>?) {
                    val list = offlineRegions ?: return
                    val found = LinkedHashMap<String, OfflineRegion>()
                    for (region in list) {
                        val meta = parseMetadata(region.metadata) ?: continue
                        found[meta.first] = region
                        region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                            override fun onStatus(status: OfflineRegionStatus?) {
                                if (status == null) return
                                _regions.update { map ->
                                    map + (meta.first to statusToUi(region.id, meta.first, meta.second, status))
                                }
                            }

                            override fun onError(error: String?) = Unit
                        })
                    }
                    regionHandles.clear()
                    regionHandles.putAll(found)
                    _regions.update { current ->
                        current.filterKeys { it in found.keys }
                    }
                }

                override fun onError(error: String) = Unit
            })
        }
    }

    fun downloadResort(resort: Resort) {
        val current = _regions.value[resort.id]
        if (current?.isDownloading == true) return

        val latSpan = (resort.bbox.maxLat - resort.bbox.minLat).coerceAtLeast(0.02)
        val lonSpan = (resort.bbox.maxLon - resort.bbox.minLon).coerceAtLeast(0.02)
        val halfLat = (latSpan * 0.5 + 0.03).coerceIn(0.035, 0.075)
        val halfLon = (lonSpan * 0.5 + 0.03).coerceIn(0.035, 0.075)

        val bounds = LatLngBounds.Builder()
            .include(LatLng((resort.centroidLat + halfLat).coerceAtMost(85.0), (resort.centroidLon + halfLon).coerceAtMost(180.0)))
            .include(LatLng((resort.centroidLat - halfLat).coerceAtLeast(-85.0), (resort.centroidLon - halfLon).coerceAtLeast(-180.0)))
            .build()

        val pixelRatio = context.resources.displayMetrics.density.coerceIn(1f, 2f)
        val definition = OfflineTilePyramidRegionDefinition(
            STYLE_ASSET_URI,
            bounds,
            11.0,
            15.0,
            pixelRatio
        )
        val metadata = JSONObject().apply {
            put("resortId", resort.id)
            put("resortName", resort.name)
        }.toString().toByteArray(Charsets.UTF_8)

        _regions.update { map ->
            map + (
                resort.id to OfflineRegionUiState(
                    regionId = current?.regionId ?: -1L,
                    resortId = resort.id,
                    resortName = resort.name,
                    completedResources = 0L,
                    requiredResources = 1L,
                    sizeBytes = 0L,
                    isComplete = false,
                    isDownloading = true,
                    error = null
                )
            )
        }

        offlineManager.createOfflineRegion(
            definition,
            metadata,
            object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(region: OfflineRegion) {
                    regionHandles[resort.id] = region
                    region.setObserver(object : OfflineRegion.OfflineRegionObserver {
                        override fun onStatusChanged(status: OfflineRegionStatus) {
                            val ui = statusToUi(region.id, resort.id, resort.name, status)
                            _regions.update { map -> map + (resort.id to ui) }
                            if (status.isComplete) {
                                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                            }
                        }

                        override fun onError(error: OfflineRegionError) {
                            _regions.update { map ->
                                val prev = map[resort.id] ?: return@update map
                                map + (resort.id to prev.copy(isDownloading = false, error = error.message))
                            }
                        }

                        override fun mapboxTileCountLimitExceeded(limit: Long) {
                            _regions.update { map ->
                                val prev = map[resort.id] ?: return@update map
                                map + (
                                    resort.id to prev.copy(
                                        isDownloading = false,
                                        error = context.getString(com.snowline.skitracker.R.string.offline_tile_limit, limit)
                                    )
                                )
                            }
                        }
                    })
                    region.setDownloadState(OfflineRegion.STATE_ACTIVE)
                }

                override fun onError(error: String) {
                    _regions.update { map ->
                        val prev = map[resort.id] ?: return@update map
                        map + (resort.id to prev.copy(isDownloading = false, error = error))
                    }
                }
            }
        )
    }

    fun deleteResortRegion(resortId: String) {
        val handle = regionHandles[resortId]
        if (handle == null) {
            _regions.update { it - resortId }
            return
        }
        handle.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() {
                regionHandles.remove(resortId)
                _regions.update { it - resortId }
            }

            override fun onError(error: String) {
                _regions.update { map ->
                    val prev = map[resortId] ?: return@update map
                    map + (resortId to prev.copy(error = error))
                }
            }
        })
    }

    private fun statusToUi(
        regionId: Long,
        resortId: String,
        resortName: String,
        status: OfflineRegionStatus
    ) = OfflineRegionUiState(
        regionId = regionId,
        resortId = resortId,
        resortName = resortName,
        completedResources = status.completedResourceCount,
        requiredResources = status.requiredResourceCount,
        sizeBytes = status.completedResourceSize,
        isComplete = status.isComplete,
        isDownloading = status.downloadState == OfflineRegion.STATE_ACTIVE && !status.isComplete,
        error = null
    )

    private fun parseMetadata(bytes: ByteArray?): Pair<String, String>? {
        if (bytes == null || bytes.isEmpty()) return null
        return runCatching {
            val o = JSONObject(bytes.toString(Charsets.UTF_8))
            val id = o.getString("resortId")
            val name = o.optString("resortName", id)
            id to name
        }.getOrNull()
    }

    companion object {
        const val STYLE_ASSET_URI = "asset://topo_pistes_style.json"
    }
}
