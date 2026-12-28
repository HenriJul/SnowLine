package com.snowline.skitracker.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Crash-safe SQLite database configured with Write-Ahead Logging (WAL) so even a sudden
 * cold-weather battery shutdown preserves recorded ski telemetry up to the last flushed chunk.
 */
class SnowlineDatabase(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        db.execSQL("PRAGMA synchronous=NORMAL")
        db.execSQL("PRAGMA temp_store=MEMORY")
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE sessions (
                id TEXT PRIMARY KEY NOT NULL,
                start_time_ms INTEGER NOT NULL,
                end_time_ms INTEGER NOT NULL,
                is_active INTEGER NOT NULL,
                resort_id TEXT,
                resort_name TEXT NOT NULL,
                parent_area TEXT,
                country TEXT,
                total_vertical_drop_m REAL NOT NULL DEFAULT 0,
                total_vertical_gain_m REAL NOT NULL DEFAULT 0,
                total_distance_3d_m REAL NOT NULL DEFAULT 0,
                max_speed_mps REAL NOT NULL DEFAULT 0,
                avg_downhill_speed_mps REAL NOT NULL DEFAULT 0,
                max_altitude_m REAL NOT NULL DEFAULT 0,
                min_altitude_m REAL NOT NULL DEFAULT 0,
                max_slope_deg REAL NOT NULL DEFAULT 0,
                peak_turn_g REAL NOT NULL DEFAULT 1,
                run_count INTEGER NOT NULL DEFAULT 0,
                lift_count INTEGER NOT NULL DEFAULT 0,
                jump_count INTEGER NOT NULL DEFAULT 0,
                skiing_duration_sec INTEGER NOT NULL DEFAULT 0,
                lift_duration_sec INTEGER NOT NULL DEFAULT 0,
                paused_duration_sec INTEGER NOT NULL DEFAULT 0,
                snow_condition TEXT,
                gear TEXT,
                notes TEXT,
                descent_distance_3d_m REAL NOT NULL DEFAULT 0,
                ascent_distance_3d_m REAL NOT NULL DEFAULT 0,
                avg_ascent_speed_mps REAL NOT NULL DEFAULT 0,
                activity_type TEXT,
                weather TEXT,
                rating INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_sessions_start ON sessions(start_time_ms DESC)")

        db.execSQL(
            """
            CREATE TABLE segments (
                id TEXT PRIMARY KEY NOT NULL,
                session_id TEXT NOT NULL,
                seg_index INTEGER NOT NULL,
                seg_type TEXT NOT NULL,
                start_time_ms INTEGER NOT NULL,
                end_time_ms INTEGER NOT NULL,
                start_alt_m REAL NOT NULL,
                end_alt_m REAL NOT NULL,
                vertical_drop_m REAL NOT NULL,
                vertical_gain_m REAL NOT NULL,
                distance_3d_m REAL NOT NULL,
                max_speed_mps REAL NOT NULL,
                avg_speed_mps REAL NOT NULL,
                max_slope_deg REAL NOT NULL,
                avg_slope_deg REAL NOT NULL,
                peak_turn_g REAL NOT NULL,
                jump_count INTEGER NOT NULL,
                matched_name TEXT,
                difficulty TEXT NOT NULL,
                lift_type TEXT,
                FOREIGN KEY(session_id) REFERENCES sessions(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_segments_session ON segments(session_id, seg_index)")

        db.execSQL(
            """
            CREATE TABLE track_chunks (
                session_id TEXT NOT NULL,
                chunk_index INTEGER NOT NULL,
                point_count INTEGER NOT NULL,
                start_ts INTEGER NOT NULL,
                end_ts INTEGER NOT NULL,
                data BLOB NOT NULL,
                PRIMARY KEY(session_id, chunk_index),
                FOREIGN KEY(session_id) REFERENCES sessions(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE session_photos (
                id TEXT PRIMARY KEY NOT NULL,
                session_id TEXT NOT NULL,
                timestamp_ms INTEGER NOT NULL,
                uri TEXT NOT NULL,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                altitude_m REAL NOT NULL,
                run_number INTEGER NOT NULL,
                FOREIGN KEY(session_id) REFERENCES sessions(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_photos_session ON session_photos(session_id, timestamp_ms)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE sessions ADD COLUMN snow_condition TEXT")
            db.execSQL("ALTER TABLE sessions ADD COLUMN gear TEXT")
            db.execSQL("ALTER TABLE sessions ADD COLUMN notes TEXT")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE sessions ADD COLUMN descent_distance_3d_m REAL NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE sessions ADD COLUMN ascent_distance_3d_m REAL NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE sessions ADD COLUMN avg_ascent_speed_mps REAL NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE sessions ADD COLUMN activity_type TEXT")
            db.execSQL("ALTER TABLE sessions ADD COLUMN weather TEXT")
            db.execSQL("ALTER TABLE sessions ADD COLUMN rating INTEGER")
        }
    }

    companion object {
        private const val DB_NAME = "snowline.db"
        private const val DB_VERSION = 3
    }
}
