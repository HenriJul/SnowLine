package com.snowline.skitracker.data

import android.content.ContentValues
import android.database.Cursor
import androidx.core.database.sqlite.transaction
import com.snowline.engine.model.LiftType
import com.snowline.engine.model.PisteDifficulty
import com.snowline.engine.model.SegmentType
import com.snowline.engine.model.SessionPhoto
import com.snowline.engine.model.SkiSession
import com.snowline.engine.model.TrackPoint
import com.snowline.engine.model.TrackSegment
import com.snowline.engine.storage.TrackPointCodec
import com.snowline.skitracker.data.db.SnowlineDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * High-efficiency SQLite repository backed by WAL mode and binary-packed track chunks.
 * Uses a single-threaded IO dispatcher for serialized, contention-free writes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionRepository(
    private val dbHelper: SnowlineDatabase,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)
) {
    private val writeDispatcher = ioDispatcher
    private val _sessions = MutableStateFlow<List<SkiSession>>(emptyList())
    val sessions: StateFlow<List<SkiSession>> = _sessions.asStateFlow()

    suspend fun refreshSessions(): List<SkiSession> = withContext(Dispatchers.IO) {
        val list = queryAllSessions()
        _sessions.value = list
        list
    }

    suspend fun upsertSession(session: SkiSession) = withContext(writeDispatcher) {
        val db = dbHelper.writableDatabase
        val cv = sessionToContentValues(session)
        // Use update-then-insert instead of CONFLICT_REPLACE: SQLite REPLACE deletes the row
        // first, which fires ON DELETE CASCADE and wipes track_chunks, segments, and photos!
        val updated = db.update("sessions", cv, "id = ?", arrayOf(session.id))
        if (updated == 0) {
            db.insert("sessions", null, cv)
        }
        _sessions.value = queryAllSessions()
    }

    suspend fun upsertSegment(segment: TrackSegment) = withContext(writeDispatcher) {
        val db = dbHelper.writableDatabase
        val cv = segmentToContentValues(segment)
        val updated = db.update("segments", cv, "id = ?", arrayOf(segment.id))
        if (updated == 0) {
            db.insert("segments", null, cv)
        }
    }

    suspend fun upsertSegmentsBatch(segments: List<TrackSegment>) = withContext(writeDispatcher) {
        if (segments.isEmpty()) return@withContext
        val db = dbHelper.writableDatabase
        db.beginTransactionNonExclusive()
        try {
            for (seg in segments) {
                val cv = segmentToContentValues(seg)
                val updated = db.update("segments", cv, "id = ?", arrayOf(seg.id))
                if (updated == 0) {
                    db.insert("segments", null, cv)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun segmentToContentValues(segment: TrackSegment) = ContentValues().apply {
        put("id", segment.id)
        put("session_id", segment.sessionId)
        put("seg_index", segment.index)
        put("seg_type", segment.type.name)
        put("start_time_ms", segment.startTimeMs)
        put("end_time_ms", segment.endTimeMs)
        put("start_alt_m", segment.startAltitudeM)
        put("end_alt_m", segment.endAltitudeM)
        put("vertical_drop_m", segment.verticalDropM)
        put("vertical_gain_m", segment.verticalGainM)
        put("distance_3d_m", segment.distance3dM)
        put("max_speed_mps", segment.maxSpeedMps)
        put("avg_speed_mps", segment.avgSpeedMps)
        put("max_slope_deg", segment.maxSlopeDeg)
        put("avg_slope_deg", segment.avgSlopeDeg)
        put("peak_turn_g", segment.peakTurnG)
        put("jump_count", segment.jumpCount)
        put("matched_name", segment.matchedName)
        put("difficulty", segment.difficulty.name)
        put("lift_type", segment.liftType?.name)
    }

    suspend fun appendTrackChunk(
        sessionId: String,
        chunkIndex: Int,
        points: List<TrackPoint>
    ) = withContext(writeDispatcher) {
        if (points.isEmpty()) return@withContext
        val blob = TrackPointCodec.encode(points)
        val db = dbHelper.writableDatabase
        val cv = ContentValues().apply {
            put("session_id", sessionId)
            put("chunk_index", chunkIndex)
            put("point_count", points.size)
            put("start_ts", points.first().timestampMs)
            put("end_ts", points.last().timestampMs)
            put("data", blob)
        }
        db.insertWithOnConflict("track_chunks", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
    }

    suspend fun insertPhoto(photo: SessionPhoto) = withContext(writeDispatcher) {
        val db = dbHelper.writableDatabase
        val cv = ContentValues().apply {
            put("id", photo.id)
            put("session_id", photo.sessionId)
            put("timestamp_ms", photo.timestampMs)
            put("uri", photo.uri)
            put("lat", photo.latitude)
            put("lon", photo.longitude)
            put("altitude_m", photo.altitudeM)
            put("run_number", photo.runNumber)
        }
        db.insertWithOnConflict("session_photos", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
    }

    suspend fun getSessionById(sessionId: String): SkiSession? = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        db.rawQuery("SELECT * FROM sessions WHERE id = ?", arrayOf(sessionId)).use { c ->
            if (c.moveToFirst()) readSession(c) else null
        }
    }

    suspend fun getAllSegments(): List<TrackSegment> = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        val out = mutableListOf<TrackSegment>()
        db.rawQuery("SELECT * FROM segments ORDER BY start_time_ms ASC", null).use { c ->
            while (c.moveToNext()) {
                out.add(readSegment(c))
            }
        }
        out
    }

    suspend fun replaceSegmentsForSession(
        sessionId: String,
        segments: List<TrackSegment>
    ) = withContext(writeDispatcher) {
        val db = dbHelper.writableDatabase
        db.transaction {
            delete("segments", "session_id = ?", arrayOf(sessionId))
            for (seg in segments) {
                insert("segments", null, segmentToContentValues(seg))
            }
        }
    }

    suspend fun deletePhoto(photoId: String) = withContext(writeDispatcher) {
        val db = dbHelper.writableDatabase
        db.delete("session_photos", "id = ?", arrayOf(photoId))
    }

    suspend fun getSegments(sessionId: String): List<TrackSegment> = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        val out = mutableListOf<TrackSegment>()
        db.rawQuery(
            "SELECT * FROM segments WHERE session_id = ? ORDER BY seg_index ASC",
            arrayOf(sessionId)
        ).use { c ->
            while (c.moveToNext()) {
                out.add(readSegment(c))
            }
        }
        out
    }

    suspend fun getTrackPoints(sessionId: String): List<TrackPoint> = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        val out = ArrayList<TrackPoint>(1024)
        db.rawQuery(
            "SELECT data FROM track_chunks WHERE session_id = ? ORDER BY chunk_index ASC",
            arrayOf(sessionId)
        ).use { c ->
            while (c.moveToNext()) {
                val blob = c.getBlob(0)
                if (blob != null && blob.isNotEmpty()) {
                    out.addAll(TrackPointCodec.decode(blob))
                }
            }
        }
        out
    }

    suspend fun getPhotos(sessionId: String): List<SessionPhoto> = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        val out = mutableListOf<SessionPhoto>()
        db.rawQuery(
            "SELECT * FROM session_photos WHERE session_id = ? ORDER BY timestamp_ms ASC",
            arrayOf(sessionId)
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    SessionPhoto(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        sessionId = c.getString(c.getColumnIndexOrThrow("session_id")),
                        timestampMs = c.getLong(c.getColumnIndexOrThrow("timestamp_ms")),
                        uri = c.getString(c.getColumnIndexOrThrow("uri")),
                        latitude = c.getDouble(c.getColumnIndexOrThrow("lat")),
                        longitude = c.getDouble(c.getColumnIndexOrThrow("lon")),
                        altitudeM = c.getFloat(c.getColumnIndexOrThrow("altitude_m")),
                        runNumber = c.getInt(c.getColumnIndexOrThrow("run_number"))
                    )
                )
            }
        }
        out
    }

    suspend fun deleteSession(sessionId: String) = withContext(writeDispatcher) {
        val db = dbHelper.writableDatabase
        db.delete("sessions", "id = ?", arrayOf(sessionId))
        _sessions.value = queryAllSessions()
    }

    suspend fun getActiveSessions(): List<SkiSession> = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        val out = mutableListOf<SkiSession>()
        db.rawQuery(
            "SELECT * FROM sessions WHERE is_active = 1 ORDER BY start_time_ms DESC",
            null
        ).use { c ->
            while (c.moveToNext()) out.add(readSession(c))
        }
        out
    }

    suspend fun getNextChunkIndex(sessionId: String): Int = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT COALESCE(MAX(chunk_index), -1) + 1 FROM track_chunks WHERE session_id = ?",
            arrayOf(sessionId)
        ).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    suspend fun updateSessionMetadata(
        sessionId: String,
        resortId: String?,
        resortName: String,
        parentArea: String?,
        country: String?,
        snowCondition: String?,
        gear: String?,
        notes: String?,
        activityType: String? = null,
        weather: String? = null,
        rating: Int? = null
    ) = withContext(writeDispatcher) {
        val db = dbHelper.writableDatabase
        val cv = ContentValues().apply {
            put("resort_id", resortId)
            put("resort_name", resortName)
            put("parent_area", parentArea)
            put("country", country)
            put("snow_condition", snowCondition)
            put("gear", gear)
            put("notes", notes)
            put("activity_type", activityType)
            put("weather", weather)
            if (rating != null) put("rating", rating) else putNull("rating")
        }
        db.update("sessions", cv, "id = ?", arrayOf(sessionId))
        _sessions.value = queryAllSessions()
    }

    /**
     * Replaces a session's summary metrics, segmented runs/lifts, and trackpoint chunks
     * atomically **without** deleting the parent `sessions` row (so linked photos survive).
     */
    suspend fun replaceSessionTrackAndSegments(
        session: SkiSession,
        segments: List<TrackSegment>,
        points: List<TrackPoint>,
        chunkSize: Int = 64
    ) = withContext(writeDispatcher) {
        val db = dbHelper.writableDatabase
        db.transaction {
            val sessionCv = sessionToContentValues(session)
            val updated = update("sessions", sessionCv, "id = ?", arrayOf(session.id))
            if (updated == 0) insert("sessions", null, sessionCv)

            delete("segments", "session_id = ?", arrayOf(session.id))
            delete("track_chunks", "session_id = ?", arrayOf(session.id))

            for (seg in segments) {
                insert("segments", null, segmentToContentValues(seg))
            }

            var chunkIdx = 0
            var offset = 0
            while (offset < points.size) {
                val end = (offset + chunkSize).coerceAtMost(points.size)
                val slice = points.subList(offset, end)
                val cv = ContentValues().apply {
                    put("session_id", session.id)
                    put("chunk_index", chunkIdx++)
                    put("point_count", slice.size)
                    put("start_ts", slice.first().timestampMs)
                    put("end_ts", slice.last().timestampMs)
                    put("data", TrackPointCodec.encode(slice))
                }
                insertWithOnConflict("track_chunks", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
                offset = end
            }
        }
        _sessions.value = queryAllSessions()
    }

    /**
     * Atomically persists one or more imported ski sessions, all segmented runs/lifts, and
     * packed binary track chunks inside a single SQLite WAL transaction.
     */
    suspend fun saveImportedSessions(
        items: List<Triple<SkiSession, List<TrackSegment>, List<TrackPoint>>>,
        chunkSize: Int = 64
    ) = withContext(writeDispatcher) {
        if (items.isEmpty()) return@withContext
        val db = dbHelper.writableDatabase
        db.transaction {
            for ((session, segments, points) in items) {
                val sessionCv = sessionToContentValues(session)
                val updated = update("sessions", sessionCv, "id = ?", arrayOf(session.id))
                if (updated == 0) {
                    insert("sessions", null, sessionCv)
                }

                for (seg in segments) {
                    val segCv = segmentToContentValues(seg)
                    val segUpdated = update("segments", segCv, "id = ?", arrayOf(seg.id))
                    if (segUpdated == 0) {
                        insert("segments", null, segCv)
                    }
                }

                var chunkIdx = 0
                var offset = 0
                while (offset < points.size) {
                    val end = (offset + chunkSize).coerceAtMost(points.size)
                    val slice = points.subList(offset, end)
                    val cv = ContentValues().apply {
                        put("session_id", session.id)
                        put("chunk_index", chunkIdx++)
                        put("point_count", slice.size)
                        put("start_ts", slice.first().timestampMs)
                        put("end_ts", slice.last().timestampMs)
                        put("data", TrackPointCodec.encode(slice))
                    }
                    insertWithOnConflict("track_chunks", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
                    offset = end
                }
            }
        }
        _sessions.value = queryAllSessions()
    }

    suspend fun saveImportedSession(
        session: SkiSession,
        segments: List<TrackSegment>,
        points: List<TrackPoint>,
        chunkSize: Int = 64
    ) = saveImportedSessions(listOf(Triple(session, segments, points)), chunkSize)

    private fun queryAllSessions(): List<SkiSession> {
        val db = dbHelper.readableDatabase
        val out = mutableListOf<SkiSession>()
        db.rawQuery("SELECT * FROM sessions ORDER BY start_time_ms DESC", null).use { c ->
            while (c.moveToNext()) {
                out.add(readSession(c))
            }
        }
        return out
    }

    private fun sessionToContentValues(s: SkiSession) = ContentValues().apply {
        put("id", s.id)
        put("start_time_ms", s.startTimeMs)
        put("end_time_ms", s.endTimeMs)
        put("is_active", if (s.isActive) 1 else 0)
        put("resort_id", s.resortId)
        put("resort_name", s.resortName)
        put("parent_area", s.parentArea)
        put("country", s.country)
        put("total_vertical_drop_m", s.totalVerticalDropM)
        put("total_vertical_gain_m", s.totalVerticalGainM)
        put("total_distance_3d_m", s.totalDistance3dM)
        put("descent_distance_3d_m", s.descentDistance3dM)
        put("ascent_distance_3d_m", s.ascentDistance3dM)
        put("max_speed_mps", s.maxSpeedMps)
        put("avg_downhill_speed_mps", s.avgDownhillSpeedMps)
        put("avg_ascent_speed_mps", s.avgAscentSpeedMps)
        put("max_altitude_m", s.maxAltitudeM)
        put("min_altitude_m", s.minAltitudeM)
        put("max_slope_deg", s.maxSlopeDeg)
        put("peak_turn_g", s.peakTurnG)
        put("run_count", s.runCount)
        put("lift_count", s.liftCount)
        put("jump_count", s.jumpCount)
        put("skiing_duration_sec", s.skiingDurationSec)
        put("lift_duration_sec", s.liftDurationSec)
        put("paused_duration_sec", s.pausedDurationSec)
        put("snow_condition", s.snowCondition)
        put("gear", s.gear)
        put("notes", s.notes)
        put("activity_type", s.activityType)
        put("weather", s.weather)
        if (s.rating != null) put("rating", s.rating) else putNull("rating")
    }

    private fun readSession(c: Cursor) = SkiSession(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        startTimeMs = c.getLong(c.getColumnIndexOrThrow("start_time_ms")),
        endTimeMs = c.getLong(c.getColumnIndexOrThrow("end_time_ms")),
        isActive = c.getInt(c.getColumnIndexOrThrow("is_active")) != 0,
        resortId = c.getString(c.getColumnIndexOrThrow("resort_id")),
        resortName = c.getString(c.getColumnIndexOrThrow("resort_name")),
        parentArea = c.getString(c.getColumnIndexOrThrow("parent_area")),
        country = c.getString(c.getColumnIndexOrThrow("country")),
        totalVerticalDropM = c.getFloat(c.getColumnIndexOrThrow("total_vertical_drop_m")),
        totalVerticalGainM = c.getFloat(c.getColumnIndexOrThrow("total_vertical_gain_m")),
        totalDistance3dM = c.getFloat(c.getColumnIndexOrThrow("total_distance_3d_m")),
        descentDistance3dM = c.getFloatOrZero("descent_distance_3d_m"),
        ascentDistance3dM = c.getFloatOrZero("ascent_distance_3d_m"),
        maxSpeedMps = c.getFloat(c.getColumnIndexOrThrow("max_speed_mps")),
        avgDownhillSpeedMps = c.getFloat(c.getColumnIndexOrThrow("avg_downhill_speed_mps")),
        avgAscentSpeedMps = c.getFloatOrZero("avg_ascent_speed_mps"),
        maxAltitudeM = c.getFloat(c.getColumnIndexOrThrow("max_altitude_m")),
        minAltitudeM = c.getFloat(c.getColumnIndexOrThrow("min_altitude_m")),
        maxSlopeDeg = c.getFloat(c.getColumnIndexOrThrow("max_slope_deg")),
        peakTurnG = c.getFloat(c.getColumnIndexOrThrow("peak_turn_g")),
        runCount = c.getInt(c.getColumnIndexOrThrow("run_count")),
        liftCount = c.getInt(c.getColumnIndexOrThrow("lift_count")),
        jumpCount = c.getInt(c.getColumnIndexOrThrow("jump_count")),
        skiingDurationSec = c.getLong(c.getColumnIndexOrThrow("skiing_duration_sec")),
        liftDurationSec = c.getLong(c.getColumnIndexOrThrow("lift_duration_sec")),
        pausedDurationSec = c.getLong(c.getColumnIndexOrThrow("paused_duration_sec")),
        snowCondition = c.getNullableString("snow_condition"),
        gear = c.getNullableString("gear"),
        notes = c.getNullableString("notes"),
        activityType = c.getNullableString("activity_type"),
        weather = c.getNullableString("weather"),
        rating = c.getNullableInt("rating")
    )

    private fun Cursor.getNullableString(columnName: String): String? {
        val idx = getColumnIndex(columnName)
        return if (idx < 0 || isNull(idx)) null else getString(idx)
    }

    private fun Cursor.getNullableInt(columnName: String): Int? {
        val idx = getColumnIndex(columnName)
        return if (idx < 0 || isNull(idx)) null else getInt(idx)
    }

    private fun Cursor.getFloatOrZero(columnName: String): Float {
        val idx = getColumnIndex(columnName)
        return if (idx < 0 || isNull(idx)) 0f else getFloat(idx)
    }

    private fun readSegment(c: Cursor) = TrackSegment(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        sessionId = c.getString(c.getColumnIndexOrThrow("session_id")),
        index = c.getInt(c.getColumnIndexOrThrow("seg_index")),
        type = runCatching { SegmentType.valueOf(c.getString(c.getColumnIndexOrThrow("seg_type"))) }
            .getOrDefault(SegmentType.SKI_RUN),
        startTimeMs = c.getLong(c.getColumnIndexOrThrow("start_time_ms")),
        endTimeMs = c.getLong(c.getColumnIndexOrThrow("end_time_ms")),
        startAltitudeM = c.getFloat(c.getColumnIndexOrThrow("start_alt_m")),
        endAltitudeM = c.getFloat(c.getColumnIndexOrThrow("end_alt_m")),
        verticalDropM = c.getFloat(c.getColumnIndexOrThrow("vertical_drop_m")),
        verticalGainM = c.getFloat(c.getColumnIndexOrThrow("vertical_gain_m")),
        distance3dM = c.getFloat(c.getColumnIndexOrThrow("distance_3d_m")),
        maxSpeedMps = c.getFloat(c.getColumnIndexOrThrow("max_speed_mps")),
        avgSpeedMps = c.getFloat(c.getColumnIndexOrThrow("avg_speed_mps")),
        maxSlopeDeg = c.getFloat(c.getColumnIndexOrThrow("max_slope_deg")),
        avgSlopeDeg = c.getFloat(c.getColumnIndexOrThrow("avg_slope_deg")),
        peakTurnG = c.getFloat(c.getColumnIndexOrThrow("peak_turn_g")),
        jumpCount = c.getInt(c.getColumnIndexOrThrow("jump_count")),
        matchedName = c.getString(c.getColumnIndexOrThrow("matched_name")),
        difficulty = runCatching { PisteDifficulty.valueOf(c.getString(c.getColumnIndexOrThrow("difficulty"))) }
            .getOrDefault(PisteDifficulty.UNKNOWN),
        liftType = c.getString(c.getColumnIndexOrThrow("lift_type"))?.let { raw ->
            runCatching { LiftType.valueOf(raw) }.getOrNull()
        }
    )
}
