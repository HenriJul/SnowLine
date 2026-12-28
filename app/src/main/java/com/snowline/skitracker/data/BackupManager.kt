package com.snowline.skitracker.data

import android.content.Context
import com.snowline.engine.export.GpxExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Exports all recorded ski days, session metadata (resort overrides, snow condition, gear,
 * notes), and bookmarked resorts into a single portable `.zip` archive compatible with
 * Snowline's importer and any standard GPX 1.1 tool.
 */
class BackupManager(
    private val context: Context,
    private val sessionRepository: SessionRepository,
    private val preferencesStore: PreferencesStore
) {
    suspend fun exportFullBackupZip(): File = withContext(Dispatchers.IO) {
        val sessions = sessionRepository.refreshSessions()
        if (sessions.isEmpty()) {
            throw IllegalStateException("No ski days to back up yet.")
        }

        val items = sessions.map { s -> s to sessionRepository.getTrackPoints(s.id) }
        val gpxXml = GpxExporter.exportAll(items)
        val prefs = preferencesStore.state.value

        val metaJson = JSONObject().apply {
            put("version", 1)
            put("exportedAtMs", System.currentTimeMillis())
            put(
                "sessions",
                JSONArray().apply {
                    for (s in sessions) {
                        put(
                            JSONObject().apply {
                                put("startTimeMs", s.startTimeMs)
                                put("endTimeMs", s.endTimeMs)
                                put("resortId", s.resortId)
                                put("resortName", s.resortName)
                                put("parentArea", s.parentArea)
                                put("country", s.country)
                                put("snowCondition", s.snowCondition)
                                put("gear", s.gear)
                                put("notes", s.notes)
                                put("activityType", s.activityType)
                                put("weather", s.weather)
                                put("rating", s.rating)
                            }
                        )
                    }
                }
            )
            put("bookmarkedResortIds", JSONArray(prefs.bookmarkedResortIds.toList()))
            put(
                "customBookmarkedResorts",
                JSONArray().apply {
                    for (r in prefs.customBookmarkedResorts) {
                        put(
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
                }
            )
        }.toString(2)

        val dateStr = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val outFile = File(dir, "snowline_backup_$dateStr.zip")

        ZipOutputStream(FileOutputStream(outFile).buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(GPX_ENTRY_NAME))
            zip.write(gpxXml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry(META_ENTRY_NAME))
            zip.write(metaJson.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }

        outFile
    }

    companion object {
        const val GPX_ENTRY_NAME = "snowline_tracks.gpx"
        const val META_ENTRY_NAME = "snowline_backup_meta.json"
    }
}
