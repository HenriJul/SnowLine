package com.snowline.skitracker

import android.app.Application
import com.snowline.skitracker.data.BackupManager
import com.snowline.skitracker.data.OfflineMapManager
import com.snowline.skitracker.data.PreferencesStore
import com.snowline.skitracker.data.ResortOnlineRepository
import com.snowline.skitracker.data.ResortRepository
import com.snowline.skitracker.data.SessionRepository
import com.snowline.skitracker.data.TrackImportManager
import com.snowline.skitracker.data.db.SnowlineDatabase
import org.maplibre.android.MapLibre

/** Manual dependency injection container — zero KAPT/Hilt startup or build overhead. */
class AppContainer(application: Application) {
    val database = SnowlineDatabase(application)
    val sessionRepository = SessionRepository(database)
    val resortRepository = ResortRepository(application)
    val resortOnlineRepository = ResortOnlineRepository()
    val preferencesStore = PreferencesStore(application)
    val offlineMapManager = OfflineMapManager(application)
    val backupManager = BackupManager(application, sessionRepository, preferencesStore)
    val trackImportManager = TrackImportManager(
        application,
        sessionRepository,
        resortRepository,
        resortOnlineRepository,
        preferencesStore
    )
}

class SnowlineApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // Initialize MapLibre runtime once at application start
        runCatching { MapLibre.getInstance(this) }
        container = AppContainer(this)
    }
}
