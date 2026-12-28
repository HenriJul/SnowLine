package com.snowline.skitracker.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.snowline.engine.importer.ImportedSessionResult
import com.snowline.engine.importer.TrackFileDecoder
import com.snowline.engine.importer.TrackImportPipeline
import com.snowline.engine.model.GeoPoint
import com.snowline.engine.model.Resort
import com.snowline.engine.model.SegmentType
import com.snowline.engine.resort.PisteMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.min

/** Summary returned after importing a log file or full Snowline backup ZIP. */
data class ImportSummary(
    val imported: List<ImportedSessionResult>,
    val skippedDuplicates: Int,
    val restoredBookmarks: Int
)

private data class BackupSessionMeta(
    val startTimeMs: Long,
    val resortId: String?,
    val resortName: String?,
    val parentArea: String?,
    val country: String?,
    val snowCondition: String?,
    val gear: String?,
    val notes: String?,
    val activityType: String? = null,
    val weather: String? = null,
    val rating: Int? = null
)

private data class BackupMetaPayload(
    val sessions: List<BackupSessionMeta>,
    val bookmarkedIds: Set<String>,
    val customResorts: List<Resort>
)

/**
 * Coordinates streaming a document URI directly into [TrackFileDecoder] (up to 250 MB
 * with minimal heap overhead), automatically separating multi-day/multi-track backups,
 * skipping duplicate overlapping sessions, restoring Snowline backup metadata/bookmarks
 * when importing a `.zip` backup, and persisting atomically into WAL SQLite.
 */
class TrackImportManager(
    private val context: Context,
    private val sessionRepository: SessionRepository,
    private val resortRepository: ResortRepository,
    private val onlineRepository: ResortOnlineRepository,
    private val preferencesStore: PreferencesStore
) {
    suspend fun importFromUri(uri: Uri): Result<ImportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = queryDisplayName(uri)
            val backupMeta = if (fileName?.endsWith(".zip", ignoreCase = true) == true) {
                readBackupMetadata(uri)
            } else {
                null
            }

            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException(context.getString(com.snowline.skitracker.R.string.import_error_open_file))
            val parsed = stream.use { input ->
                TrackFileDecoder.decode(input, fileName)
            }

            val resortIndex = resortRepository.ensureLoaded()
            val results = TrackImportPipeline.processAll(
                parsed = parsed,
                resortIndex = resortIndex,
                packProvider = { resortId ->
                    runCatching {
                        resortRepository.getOrFetchResortPack(
                            resort = resortIndex.getById(resortId),
                            trackPoints = emptyList(),
                            onlineRepository = onlineRepository
                        )
                    }.getOrElse { resortRepository.getResortPack(resortId) }
                }
            )

            // Fallback: match unnamed/backcountry sessions or placeholder SKIZ segments against live OSM pack covering full track
            val enrichedResults = results.map { item ->
                val needsMatch = item.segments.any { seg ->
                    (seg.type == SegmentType.SKI_RUN || seg.type == SegmentType.LIFT_RIDE) &&
                        PisteMatcher.isPlaceholderSegmentName(seg.matchedName)
                }
                if (!needsMatch || item.points.size < 2) return@map item
                val fullPack = runCatching {
                    resortRepository.getOrFetchResortPack(
                        resort = item.resortMatch.resort,
                        trackPoints = item.points,
                        onlineRepository = onlineRepository
                    )
                }.getOrNull() ?: return@map item
                val matchedSegs = item.segments.map { seg ->
                    if ((seg.type == SegmentType.SKI_RUN || seg.type == SegmentType.LIFT_RIDE) &&
                        PisteMatcher.isPlaceholderSegmentName(seg.matchedName)
                    ) {
                        val segPts = item.points.filter { it.timestampMs in seg.startTimeMs..seg.endTimeMs }
                        val m = PisteMatcher.matchSegment(seg.type, segPts, fullPack)
                        if (m.matchedName != null || m.difficulty != seg.difficulty || m.liftType != null) {
                            seg.copy(
                                matchedName = m.matchedName ?: seg.matchedName,
                                difficulty = if (m.difficulty != com.snowline.engine.model.PisteDifficulty.UNKNOWN) m.difficulty else seg.difficulty,
                                liftType = m.liftType ?: seg.liftType
                            )
                        } else seg
                    } else seg
                }
                item.copy(segments = matchedSegs)
            }

            // Duplicate protection against existing Logbook entries and within the same batch
            val existing = sessionRepository.refreshSessions()
            val existingWindows = existing.map { it.startTimeMs to it.endTimeMs }.toMutableList()
            val accepted = ArrayList<ImportedSessionResult>(enrichedResults.size)
            var skipped = 0

            for (item in enrichedResults) {
                val s = item.session
                val isDuplicate = existingWindows.any { (eStart, eEnd) ->
                    isOverlappingDuplicate(s.startTimeMs, s.endTimeMs, eStart, eEnd)
                }
                if (isDuplicate) {
                    skipped++
                } else {
                    val meta = backupMeta?.sessions?.firstOrNull {
                        abs(it.startTimeMs - s.startTimeMs) <= 60_000L
                    }
                    val enrichedSession = if (meta != null) {
                        s.copy(
                            resortId = meta.resortId ?: s.resortId,
                            resortName = meta.resortName?.takeIf { it.isNotBlank() } ?: s.resortName,
                            parentArea = meta.parentArea ?: s.parentArea,
                            country = meta.country ?: s.country,
                            snowCondition = meta.snowCondition,
                            gear = meta.gear,
                            notes = meta.notes,
                            activityType = meta.activityType ?: s.activityType,
                            weather = meta.weather ?: s.weather,
                            rating = meta.rating ?: s.rating
                        )
                    } else {
                        s
                    }
                    accepted.add(item.copy(session = enrichedSession))
                    existingWindows.add(enrichedSession.startTimeMs to enrichedSession.endTimeMs)
                }
            }

            if (accepted.isNotEmpty()) {
                sessionRepository.saveImportedSessions(
                    accepted.map { Triple(it.session, it.segments, it.points) }
                )
            }

            val restoredBookmarks = if (backupMeta != null &&
                (backupMeta.bookmarkedIds.isNotEmpty() || backupMeta.customResorts.isNotEmpty())
            ) {
                preferencesStore.mergeBookmarks(backupMeta.bookmarkedIds, backupMeta.customResorts)
            } else {
                0
            }

            ImportSummary(
                imported = accepted,
                skippedDuplicates = skipped,
                restoredBookmarks = restoredBookmarks
            )
        }
    }

    private fun isOverlappingDuplicate(
        aStart: Long,
        aEnd: Long,
        bStart: Long,
        bEnd: Long
    ): Boolean {
        if (abs(aStart - bStart) <= 300_000L && abs(aEnd - bEnd) <= 300_000L) {
            return true
        }
        val durA = (aEnd - aStart).coerceAtLeast(0L)
        val durB = (bEnd - bStart).coerceAtLeast(0L)
        val minDur = min(durA, durB)
        if (minDur >= 60_000L) {
            val overlap = (min(aEnd, bEnd) - maxOf(aStart, bStart)).coerceAtLeast(0L)
            if (overlap >= minDur * 0.80) {
                return true
            }
        }
        return false
    }

    private fun readBackupMetadata(uri: Uri): BackupMetaPayload? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(raw.buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.endsWith(BackupManager.META_ENTRY_NAME)) {
                        val jsonText = zip.readBytes().toString(Charsets.UTF_8)
                        return@runCatching parseBackupMeta(jsonText)
                    }
                    entry = zip.nextEntry
                }
            }
        }
        null
    }.getOrNull()

    private fun parseBackupMeta(jsonText: String): BackupMetaPayload {
        val root = JSONObject(jsonText)
        val sessionsArr = root.optJSONArray("sessions")
        val sessionsMeta = ArrayList<BackupSessionMeta>()
        if (sessionsArr != null) {
            for (i in 0 until sessionsArr.length()) {
                val o = sessionsArr.optJSONObject(i) ?: continue
                sessionsMeta.add(
                    BackupSessionMeta(
                        startTimeMs = o.optLong("startTimeMs", 0L),
                        resortId = o.optNullableString("resortId"),
                        resortName = o.optNullableString("resortName"),
                        parentArea = o.optNullableString("parentArea"),
                        country = o.optNullableString("country"),
                        snowCondition = o.optNullableString("snowCondition"),
                        gear = o.optNullableString("gear"),
                        notes = o.optNullableString("notes"),
                        activityType = o.optNullableString("activityType"),
                        weather = o.optNullableString("weather"),
                        rating = if (o.has("rating") && !o.isNull("rating")) o.optInt("rating").takeIf { it in 1..5 } else null
                    )
                )
            }
        }

        val bmArr = root.optJSONArray("bookmarkedResortIds")
        val bmIds = mutableSetOf<String>()
        if (bmArr != null) {
            for (i in 0 until bmArr.length()) {
                val id = bmArr.optString(i)
                if (id.isNotBlank()) bmIds.add(id)
            }
        }

        val customArr = root.optJSONArray("customBookmarkedResorts")
        val customResorts = ArrayList<Resort>()
        if (customArr != null) {
            for (i in 0 until customArr.length()) {
                val o = customArr.optJSONObject(i) ?: continue
                val lat = o.optDouble("centroidLat", Double.NaN)
                val lon = o.optDouble("centroidLon", Double.NaN)
                val id = o.optString("id")
                val name = o.optString("name")
                if (lat.isNaN() || lon.isNaN() || id.isBlank() || name.isBlank()) continue
                customResorts.add(
                    Resort(
                        id = id,
                        name = name,
                        parentArea = o.optNullableString("parentArea"),
                        country = o.optString("country", "Global"),
                        region = o.optString("region", ""),
                        centroidLat = lat,
                        centroidLon = lon,
                        baseElevationM = o.optInt("baseElevationM", 0),
                        summitElevationM = o.optInt("summitElevationM", 0),
                        boundary = listOf(
                            GeoPoint(lat - 0.02, lon - 0.02),
                            GeoPoint(lat - 0.02, lon + 0.02),
                            GeoPoint(lat + 0.02, lon + 0.02),
                            GeoPoint(lat + 0.02, lon - 0.02)
                        ),
                        dayPassPrice = o.optNullableString("dayPassPrice"),
                        slopesKm = if (o.has("slopesKm") && !o.isNull("slopesKm")) o.optInt("slopesKm") else null,
                        liftsCount = if (o.has("liftsCount") && !o.isNull("liftsCount")) o.optInt("liftsCount") else null,
                        websiteUrl = o.optNullableString("websiteUrl"),
                        skiresortSlug = o.optNullableString("skiresortSlug")
                    )
                )
            }
        }

        return BackupMetaPayload(sessionsMeta, bmIds, customResorts)
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() && it != "null" }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment
}
