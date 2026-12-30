package com.snowline.skitracker.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.snowline.engine.importer.TrackImportPipeline
import com.snowline.engine.model.ActivityState
import com.snowline.engine.model.GeoPoint
import com.snowline.engine.model.Resort
import com.snowline.engine.model.ResortMatch
import com.snowline.engine.model.ResortPack
import com.snowline.engine.model.SensorHealth
import com.snowline.engine.model.SessionPhoto
import com.snowline.engine.model.SkiSession
import com.snowline.engine.model.TrackPoint
import com.snowline.engine.model.TrackSegment
import com.snowline.engine.resort.PisteMatcher
import com.snowline.engine.sensors.BarometricAltitudeFilter
import com.snowline.engine.sensors.GnssQualityFilter
import com.snowline.engine.sensors.ImuKinematicsEngine
import com.snowline.engine.sensors.RawGnssFix
import com.snowline.engine.tracking.DriveHomeDetector
import com.snowline.engine.tracking.RunSegmentationEngine
import com.snowline.engine.util.GeoMath
import com.snowline.skitracker.MainActivity
import com.snowline.skitracker.R
import com.snowline.skitracker.SnowlineApp
import com.snowline.skitracker.data.PreferencesStore
import com.snowline.skitracker.data.ResortRepository
import com.snowline.skitracker.data.SessionRepository
import com.snowline.skitracker.sensors.AdaptivePowerPolicy
import com.snowline.skitracker.sensors.AndroidLocationSource
import com.snowline.skitracker.sensors.AndroidSensorHub
import com.snowline.skitracker.sensors.BatteryThermalMonitor
import com.snowline.skitracker.util.Formatters
import com.snowline.skitracker.util.LocalizedLabels
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/** Live UI telemetry snapshot throttled to ~2-4 Hz to avoid over-recomposing Compose. */
data class LiveTrackingState(
    val isTracking: Boolean = false,
    val isPaused: Boolean = false,
    val isDrivePaused: Boolean = false,
    val driveDetectedAtMs: Long? = null,
    val activityState: ActivityState = ActivityState.IDLE,
    val currentSession: SkiSession? = null,
    val currentSpeedMps: Float = 0f,
    val currentAltitudeM: Float = Float.NaN,
    val currentSlopeDeg: Float = 0f,
    val currentResortMatch: ResortMatch? = null,
    val activeResortPack: ResortPack? = null,
    val recentElevationPoints: List<Float> = emptyList(),
    val liveTrackPoints: List<TrackPoint> = emptyList(),
    val liveSegments: List<TrackSegment> = emptyList(),
    val sensorHealth: SensorHealth = SensorHealth(),
    val powerProfileName: String = "Standby",
    val isColdBatteryWarning: Boolean = false,
    val lastPhotoFeedbackMs: Long = 0L
)

/** Singleton state holder bridging [TrackingForegroundService] and Jetpack Compose UI. */
object TrackingStateBus {
    private val _state = MutableStateFlow(LiveTrackingState())
    val state: StateFlow<LiveTrackingState> = _state.asStateFlow()

    @Volatile
    var screenVisible: Boolean = true

    internal fun update(transform: (LiveTrackingState) -> LiveTrackingState) {
        _state.update(transform)
    }

    internal fun reset() {
        _state.value = LiveTrackingState()
    }
}

/**
 * Foreground location service owning the active ski-day recording session.
 *
 * - Runs reliably in a jacket pocket without requiring `ACCESS_BACKGROUND_LOCATION`.
 * - Coordinates GNSS, barometer Kalman fusion, pocket-invariant IMU kinematics,
 *   offline spatial resort detection, piste/lift matching, and WAL-backed chunk persistence.
 * - Includes ultra-conservative Drive-Home Detection (outside resort bounds + sustained
 *   highway speed + flat road vertical profile) and seamless crash/reboot session recovery.
 */
class TrackingForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private lateinit var sessionRepo: SessionRepository
    private lateinit var resortRepo: ResortRepository
    private lateinit var prefsStore: PreferencesStore

    private val gnssFilter = GnssQualityFilter()
    private val baroFilter = BarometricAltitudeFilter()
    private val imuEngine = ImuKinematicsEngine()
    private val segEngine = RunSegmentationEngine()
    private val driveDetector = DriveHomeDetector()

    private lateinit var locationSource: AndroidLocationSource
    private lateinit var sensorHub: AndroidSensorHub
    private lateinit var batteryMonitor: BatteryThermalMonitor

    private var activeSessionId: String = ""
    private var isTracking = false
    private var isPaused = false
    private var isDrivePaused = false
    private var driveDetectedAtMs: Long? = null
    private var skiAreaAnchor: GeoPoint? = null
    private var currentResort: Resort? = null
    private var currentSessionMeta: SkiSession? = null

    private var chunkIndex = 0
    private var totalRecordedPoints = 0
    private val chunkBuffer = ArrayList<TrackPoint>(CHUNK_FLUSH_SIZE)
    private val elevationSparkline = ArrayDeque<Float>(MAX_SPARKLINE_POINTS)
    private val liveTrack = ArrayList<TrackPoint>(512)
    private var lastPoint: TrackPoint? = null
    private var activePack: ResortPack? = null
    private var lastResortCheckMs = 0L
    private var lastUiEmitMs = 0L
    private var lastNotificationMs = 0L
    private var lastSessionPersistMs = 0L

    override fun onCreate() {
        super.onCreate()
        val app = application as SnowlineApp
        sessionRepo = app.container.sessionRepository
        resortRepo = app.container.resortRepository
        prefsStore = app.container.preferencesStore

        createNotificationChannels()

        batteryMonitor = BatteryThermalMonitor(this)
        batteryMonitor.start()

        sensorHub = AndroidSensorHub(
            context = this,
            barometerFilter = baroFilter,
            imuEngine = imuEngine,
            onWakeFromSignificantMotion = {
                if (isTracking && !isPaused && segEngine.state == ActivityState.STATIONARY) {
                    applyPowerPolicy(ActivityState.SKIING)
                }
            }
        )

        locationSource = AndroidLocationSource(this) { rawFix ->
            if (isTracking && !isPaused) {
                serviceScope.launch { processGnssFix(rawFix) }
            }
        }

        serviceScope.launch {
            resortRepo.ensureLoaded()
            emitUiState(force = true)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startLiveTracking()
            ACTION_RESUME_SESSION -> {
                val sid = intent.getStringExtra(EXTRA_SESSION_ID)
                if (!sid.isNullOrBlank()) resumeOrphanedSession(sid)
            }
            ACTION_PAUSE_TOGGLE -> togglePause()
            ACTION_STOP -> stopTrackingAndFinalize()
            ACTION_RESUME_FROM_DRIVE -> resumeFromDrivePause()
            ACTION_STOP_AND_TRIM_DRIVE -> stopAndTrimDriveTail()
            ACTION_ADD_PHOTO -> {
                val uri = intent.getStringExtra(EXTRA_PHOTO_URI)
                if (!uri.isNullOrBlank()) addPhotoMarker(uri)
            }
            ACTION_ACK_FALL -> {
                imuEngine.acknowledgeFallAlert()
                emitUiState(force = true)
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        locationSource.release()
        sensorHub.stop()
        batteryMonitor.stop()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startLiveTracking() {
        if (isTracking) return
        prepareNewSession(System.currentTimeMillis())

        startForegroundSafely(buildNotification(null, ActivityState.STATIONARY, 0f))
        startSensorsAndLocation()
        emitUiState(force = true)
    }

    private fun resumeOrphanedSession(sessionId: String) {
        if (isTracking) return
        startForegroundSafely(buildNotification(null, ActivityState.STATIONARY, 0f))

        serviceScope.launch {
            val existingSession = sessionRepo.getSessionById(sessionId)
            if (existingSession == null) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return@launch
            }
            val existingPoints = sessionRepo.getTrackPoints(sessionId)
            val existingSegments = sessionRepo.getSegments(sessionId)
            val nextChunk = sessionRepo.getNextChunkIndex(sessionId)

            resortRepo.ensureLoaded()
            activeSessionId = sessionId
            isTracking = true
            isPaused = false
            isDrivePaused = false
            driveDetectedAtMs = null
            currentSessionMeta = existingSession
            chunkIndex = nextChunk
            totalRecordedPoints = existingPoints.size
            chunkBuffer.clear()
            elevationSparkline.clear()
            liveTrack.clear()
            lastPoint = null
            lastResortCheckMs = 0L
            currentResort = existingSession.resortId?.let { id ->
                resortRepo.getAllResorts().firstOrNull { it.id == id }
            }
            activePack = existingSession.resortId?.let { resortRepo.getResortPack(it) }

            gnssFilter.reset()
            baroFilter.reset()
            imuEngine.reset()
            driveDetector.reset()

            val startTs = existingPoints.firstOrNull()?.timestampMs ?: existingSession.startTimeMs
            segEngine.startSession(sessionId, startTs)
            segEngine.updateResort(
                resortId = existingSession.resortId,
                resortName = existingSession.resortName,
                parentArea = existingSession.parentArea,
                country = existingSession.country
            )

            skiAreaAnchor = null
            for (pt in existingPoints) {
                val vibHint = when {
                    pt.speedMps >= 2.5f && pt.verticalSpeedMps <= -0.4f -> 2.1f
                    pt.speedMps < 0.5f -> 0.1f
                    else -> 0.8f
                }
                val upd = segEngine.processPoint(pt, vibHint, 0)
                if (upd.state == ActivityState.SKIING && skiAreaAnchor == null) {
                    skiAreaAnchor = GeoPoint(pt.latitude, pt.longitude)
                }
                liveTrack.add(pt.copy(state = upd.state))
                if (elevationSparkline.size >= MAX_SPARKLINE_POINTS) elevationSparkline.removeFirst()
                elevationSparkline.addLast(pt.altitudeMslM)
                lastPoint = pt
            }

            if (liveTrack.size > 1200) {
                val keep = liveTrack.takeLast(1200)
                liveTrack.clear()
                liveTrack.addAll(keep)
            }

            // Preserve any previously matched OpenSkiMap piste/lift names onto replayed segments
            val preservedSegments = segEngine.segments.map { replayed ->
                val prevMatch = existingSegments.firstOrNull { old ->
                    old.type == replayed.type &&
                        !old.matchedName.isNullOrBlank() &&
                        old.startTimeMs <= replayed.endTimeMs &&
                        old.endTimeMs >= replayed.startTimeMs
                }
                if (prevMatch != null) {
                    segEngine.updateSegmentMatch(
                        replayed.id,
                        prevMatch.matchedName,
                        prevMatch.difficulty,
                        prevMatch.liftType
                    )
                    replayed.copy(
                        matchedName = prevMatch.matchedName,
                        difficulty = prevMatch.difficulty,
                        liftType = prevMatch.liftType
                    )
                } else {
                    replayed
                }
            }
            sessionRepo.replaceSegmentsForSession(sessionId, preservedSegments)

            val updatedSession = segEngine.currentSessionSnapshot(isActive = true).copy(
                snowCondition = existingSession.snowCondition,
                gear = existingSession.gear,
                notes = existingSession.notes,
                activityType = existingSession.activityType,
                weather = existingSession.weather,
                rating = existingSession.rating
            )
            sessionRepo.upsertSession(updatedSession)

            startSensorsAndLocation()
            emitUiState(force = true)
            updateNotificationNow()
        }
    }

    private fun startSensorsAndLocation() {
        val prefs = prefsStore.state.value
        val profile = AdaptivePowerPolicy.resolve(
            state = ActivityState.SKIING,
            batteryTempC = batteryMonitor.state.value.temperatureC,
            batteryPercent = batteryMonitor.state.value.percent,
            coldEcoEnabled = prefs.coldEcoModeEnabled,
            screenVisible = TrackingStateBus.screenVisible
        )
        sensorHub.fallDetectionEnabled = prefs.fallDetectionEnabled
        sensorHub.start(profile.imuBatchLatencyUs)
        locationSource.start(profile.gnssIntervalMs, profile.minDistanceM)
    }

    private fun prepareNewSession(startTsMs: Long) {
        activeSessionId = UUID.randomUUID().toString()
        isTracking = true
        isPaused = false
        isDrivePaused = false
        driveDetectedAtMs = null
        skiAreaAnchor = null
        currentResort = null
        currentSessionMeta = null
        chunkIndex = 0
        totalRecordedPoints = 0
        chunkBuffer.clear()
        elevationSparkline.clear()
        liveTrack.clear()
        lastPoint = null
        activePack = null
        lastResortCheckMs = 0L

        gnssFilter.reset()
        baroFilter.reset()
        imuEngine.reset()
        driveDetector.reset()
        segEngine.startSession(activeSessionId, startTsMs)

        serviceScope.launch {
            sessionRepo.upsertSession(segEngine.currentSessionSnapshot(isActive = true, endTimeMs = startTsMs))
        }
    }

    private fun togglePause() {
        if (!isTracking) return
        if (isDrivePaused) {
            resumeFromDrivePause()
            return
        }
        isPaused = !isPaused
        if (isPaused) {
            sensorHub.armSignificantMotionWake()
            locationSource.reconfigure(15_000L, 10f)
        } else {
            sensorHub.cancelSignificantMotionWake()
            applyPowerPolicy(segEngine.state)
        }
        emitUiState(force = true)
        updateNotificationNow()
    }

    private fun resumeFromDrivePause() {
        if (!isTracking) return
        isPaused = false
        isDrivePaused = false
        driveDetectedAtMs = null
        driveDetector.reset()
        cancelDriveAlertNotification()
        sensorHub.cancelSignificantMotionWake()
        applyPowerPolicy(segEngine.state)
        emitUiState(force = true)
        updateNotificationNow()
    }

    private fun stopAndTrimDriveTail() {
        if (!isTracking) {
            cancelDriveAlertNotification()
            stopSelf()
            return
        }
        val trimCutoffMs = driveDetectedAtMs ?: (lastPoint?.timestampMs ?: System.currentTimeMillis())
        isTracking = false
        isPaused = false
        isDrivePaused = false
        driveDetectedAtMs = null
        cancelDriveAlertNotification()
        locationSource.stop()
        sensorHub.stop()

        val remainingPoints = chunkBuffer.toList()
        chunkBuffer.clear()
        val capturedChunkIdx = chunkIndex++
        val sid = activeSessionId
        val pack = activePack
        val meta = currentSessionMeta

        serviceScope.launch {
            if (remainingPoints.isNotEmpty()) {
                sessionRepo.appendTrackChunk(sid, capturedChunkIdx, remainingPoints)
            }
            val base = sessionRepo.getSessionById(sid) ?: segEngine.currentSessionSnapshot(isActive = false).copy(
                snowCondition = meta?.snowCondition,
                gear = meta?.gear,
                notes = meta?.notes,
                activityType = meta?.activityType,
                weather = meta?.weather,
                rating = meta?.rating
            )
            val allPoints = sessionRepo.getTrackPoints(sid)
            val trimmed = allPoints.filter { it.timestampMs <= trimCutoffMs }
            val finalPts = if (trimmed.size >= 2) trimmed else allPoints
            val (recomputed, segments) = TrackImportPipeline.recomputeSession(base, finalPts, pack)
            sessionRepo.replaceSessionTrackAndSegments(recomputed, segments, finalPts)

            TrackingStateBus.update {
                it.copy(
                    isTracking = false,
                    isPaused = false,
                    isDrivePaused = false,
                    driveDetectedAtMs = null,
                    activityState = ActivityState.IDLE,
                    currentSession = recomputed,
                    liveSegments = segments
                )
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun stopTrackingAndFinalize() {
        if (!isTracking) {
            stopSelf()
            return
        }
        isTracking = false
        isPaused = false
        isDrivePaused = false
        driveDetectedAtMs = null
        cancelDriveAlertNotification()
        locationSource.stop()
        sensorHub.stop()

        val endTs = lastPoint?.timestampMs ?: System.currentTimeMillis()
        val meta = currentSessionMeta
        val (rawFinalSession, segments) = segEngine.finishSession(endTs)
        val finalSession = rawFinalSession.copy(
            snowCondition = meta?.snowCondition,
            gear = meta?.gear,
            notes = meta?.notes,
            activityType = meta?.activityType,
            weather = meta?.weather,
            rating = meta?.rating
        )
        val remainingPoints = chunkBuffer.toList()
        chunkBuffer.clear()
        val capturedChunkIdx = chunkIndex++
        val capturedTotalPts = totalRecordedPoints
        val sid = activeSessionId

        val isEmptyQuickStop = capturedTotalPts < 2 || (
            finalSession.resortName == "Detecting..." &&
                finalSession.totalDistance3dM < 25f &&
                finalSession.totalVerticalDropM < 5f &&
                finalSession.runCount == 0 &&
                finalSession.totalDurationSec < 60L
            )

        if (isEmptyQuickStop) {
            serviceScope.launch {
                sessionRepo.deleteSession(sid)
                TrackingStateBus.update {
                    it.copy(
                        isTracking = false,
                        isPaused = false,
                        isDrivePaused = false,
                        driveDetectedAtMs = null,
                        activityState = ActivityState.IDLE,
                        currentSession = null,
                        liveTrackPoints = emptyList(),
                        liveSegments = emptyList()
                    )
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return
        }

        serviceScope.launch {
            if (remainingPoints.isNotEmpty()) {
                sessionRepo.appendTrackChunk(sid, capturedChunkIdx, remainingPoints)
            }
            val pack = activePack
            val matchedSegments = segments.map { seg ->
                if (seg.matchedName == null && pack != null) {
                    val segPts = liveTrack.filter { it.timestampMs in seg.startTimeMs..seg.endTimeMs }
                    val m = PisteMatcher.matchSegment(seg.type, segPts, pack)
                    seg.copy(matchedName = m.matchedName, difficulty = m.difficulty, liftType = m.liftType)
                } else {
                    seg
                }
            }
            sessionRepo.replaceSegmentsForSession(sid, matchedSegments)
            sessionRepo.upsertSession(finalSession)

            TrackingStateBus.update {
                it.copy(
                    isTracking = false,
                    isPaused = false,
                    isDrivePaused = false,
                    driveDetectedAtMs = null,
                    activityState = ActivityState.IDLE,
                    currentSession = finalSession,
                    liveSegments = matchedSegments
                )
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun addPhotoMarker(uri: String) {
        if (activeSessionId.isBlank()) return
        val pt = lastPoint
        val lat = pt?.latitude ?: currentResort?.centroidLat ?: 0.0
        val lon = pt?.longitude ?: currentResort?.centroidLon ?: 0.0
        val alt = pt?.altitudeMslM ?: currentResort?.baseElevationM?.toFloat() ?: 0f
        val session = segEngine.currentSessionSnapshot(isActive = true)
        val photo = SessionPhoto(
            id = UUID.randomUUID().toString(),
            sessionId = activeSessionId,
            timestampMs = System.currentTimeMillis(),
            uri = uri,
            latitude = lat,
            longitude = lon,
            altitudeM = alt,
            runNumber = (session.runCount + if (segEngine.state == ActivityState.SKIING) 1 else 0).coerceAtLeast(1)
        )
        serviceScope.launch {
            sessionRepo.insertPhoto(photo)
            TrackingStateBus.update { it.copy(lastPhotoFeedbackMs = System.currentTimeMillis()) }
        }
    }

    private suspend fun processGnssFix(rawFix: RawGnssFix) {
        val filtered = gnssFilter.evaluate(rawFix) ?: run {
            emitUiState(force = false)
            return
        }

        val fusedAlt = baroFilter.onGnssAltitude(
            altitudeMslM = rawFix.altitudeMslM,
            verticalAccuracyM = rawFix.accuracyM,
            timestampMs = rawFix.timestampMs
        )

        // Periodically run offline spatial resort detection (every 15s or first fix)
        val nowMs = rawFix.timestampMs
        if (lastResortCheckMs == 0L || nowMs - lastResortCheckMs >= 15_000L) {
            lastResortCheckMs = nowMs
            val match = resortRepo.findResort(rawFix.latitude, rawFix.longitude)
            val resort = match.resort
            if (resort != null) {
                currentResort = resort
                if (activePack?.resortId != resort.id) {
                    activePack = resortRepo.getResortPack(resort.id)
                    serviceScope.launch {
                        val fetched = runCatching {
                            resortRepo.getOrFetchResortPack(
                                resort = resort,
                                trackPoints = emptyList(),
                                onlineRepository = (application as SnowlineApp).container.resortOnlineRepository
                            )
                        }.getOrNull()
                        if (fetched != null && currentResort?.id == resort.id) {
                            activePack = fetched
                            TrackingStateBus.update { it.copy(activeResortPack = fetched) }
                        }
                    }
                }
            }
            segEngine.updateResort(
                resortId = resort?.id ?: currentResort?.id,
                resortName = resort?.name ?: currentResort?.name ?: match.displayName,
                parentArea = resort?.parentArea ?: currentResort?.parentArea,
                country = resort?.country ?: currentResort?.country
            )
            TrackingStateBus.update {
                it.copy(currentResortMatch = match, activeResortPack = activePack)
            }
        }

        // Lift terminal barometer anchor calibration
        val liftTopAlt = PisteMatcher.findNearbyLiftTopElevation(rawFix.latitude, rawFix.longitude, activePack)
        if (liftTopAlt != null) {
            baroFilter.calibrateToKnownElevation(liftTopAlt.toDouble())
        }

        val prev = lastPoint
        val slopeDeg = if (prev != null && filtered.horizontalDistanceM > 0.5) {
            GeoMath.slopePitchDegrees(filtered.horizontalDistanceM, (fusedAlt - prev.altitudeMslM).toDouble())
        } else {
            0f
        }

        val imuMetrics = sensorHub.latestImuMetrics

        val tp = TrackPoint(
            timestampMs = rawFix.timestampMs,
            latitude = rawFix.latitude,
            longitude = rawFix.longitude,
            altitudeMslM = fusedAlt,
            rawGpsAltitudeM = rawFix.rawEllipsoidAltitudeM.toFloat(),
            baroPressureHpa = baroFilter.currentBaroPressureHpa,
            speedMps = filtered.smoothedSpeedMps,
            verticalSpeedMps = baroFilter.currentVerticalSpeedMps,
            bearingDeg = filtered.effectiveBearingDeg,
            accuracyM = rawFix.accuracyM,
            slopeDeg = slopeDeg,
            turnGForce = imuMetrics.lateralGForce,
            state = segEngine.state
        )

        val update = segEngine.processPoint(tp, imuMetrics.vibrationRmsMps2, imuMetrics.jumpCount)
        sensorHub.isSkiingMode = update.state == ActivityState.SKIING

        val stamped = tp.copy(state = update.state)
        if (update.state == ActivityState.SKIING && skiAreaAnchor == null) {
            skiAreaAnchor = GeoPoint(stamped.latitude, stamped.longitude)
        }

        lastPoint = stamped
        totalRecordedPoints++
        liveTrack.add(stamped)
        chunkBuffer.add(stamped)

        if (elevationSparkline.size >= MAX_SPARKLINE_POINTS) {
            elevationSparkline.removeFirst()
        }
        elevationSparkline.addLast(fusedAlt)

        // Persist trackpoint chunk batch to WAL SQLite
        if (chunkBuffer.size >= CHUNK_FLUSH_SIZE) {
            val batch = chunkBuffer.toList()
            chunkBuffer.clear()
            sessionRepo.appendTrackChunk(activeSessionId, chunkIndex++, batch)
        }

        // Match & persist completed segment
        update.completedSegment?.let { completed ->
            val match = PisteMatcher.matchSegment(completed.type, update.completedSegmentPoints, activePack)
            segEngine.updateSegmentMatch(completed.id, match.matchedName, match.difficulty, match.liftType)
            val enriched = completed.copy(
                matchedName = match.matchedName,
                difficulty = match.difficulty,
                liftType = match.liftType
            )
            sessionRepo.upsertSegment(enriched)
        }

        // Persist session summary periodically
        val wallNow = System.currentTimeMillis()
        if (wallNow - lastSessionPersistMs >= 10_000L) {
            lastSessionPersistMs = wallNow
            val meta = currentSessionMeta
            sessionRepo.upsertSession(
                update.session.copy(
                    snowCondition = meta?.snowCondition,
                    gear = meta?.gear,
                    notes = meta?.notes,
                    activityType = meta?.activityType,
                    weather = meta?.weather,
                    rating = meta?.rating
                )
            )
        }

        // Ultra-safe Drive-Home detection (never triggers inside resort bounds or during descent/ascent)
        if (prefsStore.state.value.driveProtectionEnabled) {
            val driveRes = driveDetector.evaluate(stamped, currentResort, skiAreaAnchor)
            if (driveRes.isDriving) {
                isPaused = true
                isDrivePaused = true
                driveDetectedAtMs = driveRes.driveStartMs
                sensorHub.armSignificantMotionWake()
                locationSource.reconfigure(15_000L, 10f)
                postDriveAlertNotification()
                emitUiState(force = true)
                updateNotificationNow()
                return
            }
        }

        applyPowerPolicy(update.state)
        emitUiState(force = false)
        if (wallNow - lastNotificationMs >= 2_500L) {
            lastNotificationMs = wallNow
            updateNotificationNow()
        }
    }

    private fun applyPowerPolicy(state: ActivityState) {
        val prefs = prefsStore.state.value
        val batt = batteryMonitor.state.value
        val profile = AdaptivePowerPolicy.resolve(
            state = state,
            batteryTempC = batt.temperatureC,
            batteryPercent = batt.percent,
            coldEcoEnabled = prefs.coldEcoModeEnabled,
            screenVisible = TrackingStateBus.screenVisible
        )
        locationSource.reconfigure(profile.gnssIntervalMs, profile.minDistanceM)
        sensorHub.updateBatchLatency(profile.imuBatchLatencyUs)
        if (state == ActivityState.STATIONARY) {
            sensorHub.armSignificantMotionWake()
        } else {
            sensorHub.cancelSignificantMotionWake()
        }
    }

    private fun emitUiState(force: Boolean) {
        val wallNow = System.currentTimeMillis()
        if (!force && wallNow - lastUiEmitMs < 250L) return
        lastUiEmitMs = wallNow

        val prefs = prefsStore.state.value
        val batt = batteryMonitor.state.value
        val gnssStats = locationSource.gnssStats.value
        val caps = sensorHub.capabilities
        val state = segEngine.state
        val profile = AdaptivePowerPolicy.resolve(
            state = state,
            batteryTempC = batt.temperatureC,
            batteryPercent = batt.percent,
            coldEcoEnabled = prefs.coldEcoModeEnabled,
            screenVisible = TrackingStateBus.screenVisible
        )
        val pt = lastPoint
        val health = SensorHealth(
            hasBarometer = caps.hasBarometer,
            hasRotationVector = caps.hasRotationVector,
            hasGyroscope = caps.hasGyroscope,
            hasMagnetometer = caps.hasMagnetometer,
            hasSignificantMotion = caps.hasSignificantMotion,
            hasStepDetector = caps.hasStepDetector,
            gnssSatellitesUsed = gnssStats.satellitesUsed,
            gnssSatellitesVisible = gnssStats.satellitesVisible,
            gnssAccuracyM = pt?.accuracyM ?: Float.NaN,
            geoidOffsetM = gnssStats.geoidOffsetM,
            baroPressureHpa = pt?.baroPressureHpa ?: baroFilter.currentBaroPressureHpa,
            seaLevelPressureHpa = baroFilter.currentSeaLevelPressureHpa,
            fusedAltitudeM = pt?.altitudeMslM ?: baroFilter.currentAltitudeM,
            imuVibrationRms = imuEngine.currentVibrationRms(),
            imuLateralG = imuEngine.currentLateralG(),
            imuWorldAccelZ = sensorHub.latestImuMetrics.verticalAccelMps2,
            magneticFieldUt = sensorHub.magneticFieldUt,
            magneticInterference = sensorHub.magneticInterference,
            batteryPercent = batt.percent,
            batteryTempC = batt.temperatureC,
            isCharging = batt.isCharging,
            activeGnssIntervalMs = profile.gnssIntervalMs,
            rejectedFixesCount = gnssFilter.rejectedCount,
            fallAlertTriggered = sensorHub.latestImuMetrics.fallDetected
        )

        val meta = currentSessionMeta
        TrackingStateBus.update { current ->
            current.copy(
                isTracking = isTracking,
                isPaused = isPaused,
                isDrivePaused = isDrivePaused,
                driveDetectedAtMs = driveDetectedAtMs,
                activityState = if (isPaused) ActivityState.STATIONARY else state,
                currentSession = if (isTracking) {
                    segEngine.currentSessionSnapshot(true).copy(
                        snowCondition = meta?.snowCondition,
                        gear = meta?.gear,
                        notes = meta?.notes,
                        activityType = meta?.activityType,
                        weather = meta?.weather,
                        rating = meta?.rating
                    )
                } else {
                    current.currentSession
                },
                currentSpeedMps = if (isPaused) 0f else (pt?.speedMps ?: 0f),
                currentAltitudeM = pt?.altitudeMslM ?: Float.NaN,
                currentSlopeDeg = pt?.slopeDeg ?: 0f,
                recentElevationPoints = elevationSparkline.toList(),
                liveTrackPoints = if (liveTrack.size > 1200) liveTrack.takeLast(1200) else liveTrack.toList(),
                liveSegments = segEngine.segments,
                sensorHealth = health,
                powerProfileName = profile.name,
                isColdBatteryWarning = profile.isColdWarning
            )
        }
    }

    private fun startForegroundSafely(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotificationNow() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val session = if (isTracking) segEngine.currentSessionSnapshot(true) else null
        nm.notify(
            NOTIFICATION_ID,
            buildNotification(session, segEngine.state, lastPoint?.speedMps ?: 0f)
        )
    }

    private fun postDriveAlertNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val resumeIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, TrackingForegroundService::class.java).apply { action = ACTION_RESUME_FROM_DRIVE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val trimIntent = PendingIntent.getService(
            this,
            12,
            Intent(this, TrackingForegroundService::class.java).apply { action = ACTION_STOP_AND_TRIM_DRIVE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_snowline_launcher)
            .setContentTitle(getString(R.string.notif_drive_title))
            .setContentText(getString(R.string.notif_drive_short))
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(getString(R.string.notif_drive_big))
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(false)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.notif_drive_resume), resumeIntent)
            .addAction(0, getString(R.string.notif_drive_trim), trimIntent)
            .build()
        nm.notify(DRIVE_ALERT_NOTIFICATION_ID, notification)
    }

    private fun cancelDriveAlertNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(DRIVE_ALERT_NOTIFICATION_ID)
    }

    private fun buildNotification(
        session: SkiSession?,
        state: ActivityState,
        speedMps: Float
    ): Notification {
        val unit = prefsStore.state.value.unitSystem
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TrackingForegroundService::class.java).apply { action = ACTION_PAUSE_TOGGLE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, TrackingForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stateLabel = when {
            isDrivePaused -> getString(R.string.notif_state_drive_paused)
            isPaused -> getString(R.string.state_paused)
            state == ActivityState.SKIING -> getString(R.string.state_skiing)
            state == ActivityState.ON_LIFT -> getString(R.string.state_on_lift)
            else -> getString(R.string.notif_state_tracking)
        }
        val title = session?.let {
            "$stateLabel · ${LocalizedLabels.resortDisplayName(this, it.displayResortTitle)}"
        } ?: getString(R.string.notif_starting)
        val vert = session?.let { Formatters.formatVertical(it.totalVerticalDropM, unit) } ?: "0 m"
        val speedStr = "${Formatters.formatSpeed(speedMps, unit, 0)} ${Formatters.speedUnit(unit)}"
        val runs = session?.runCount ?: 0

        return NotificationCompat.Builder(this, CHANNEL_TRACKING)
            .setSmallIcon(R.drawable.ic_snowline_launcher)
            .setContentTitle(title)
            .setContentText(getString(R.string.notif_text, speedStr, vert, runs))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openIntent)
            .addAction(0, if (isPaused) getString(R.string.notif_action_resume) else getString(R.string.notif_action_pause), pauseIntent)
            .addAction(0, getString(R.string.notif_action_end_day), stopIntent)
            .build()
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val tracking = NotificationChannel(
            CHANNEL_TRACKING,
            getString(R.string.notification_channel_tracking),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_tracking_desc)
            setShowBadge(false)
        }
        val alerts = NotificationChannel(
            CHANNEL_ALERTS,
            getString(R.string.notification_channel_alerts),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = getString(R.string.notification_channel_alerts_desc)
        }
        nm.createNotificationChannel(tracking)
        nm.createNotificationChannel(alerts)
    }

    companion object {
        const val ACTION_START = "com.snowline.action.START"
        const val ACTION_RESUME_SESSION = "com.snowline.action.RESUME_SESSION"
        const val ACTION_PAUSE_TOGGLE = "com.snowline.action.PAUSE_TOGGLE"
        const val ACTION_STOP = "com.snowline.action.STOP"
        const val ACTION_RESUME_FROM_DRIVE = "com.snowline.action.RESUME_FROM_DRIVE"
        const val ACTION_STOP_AND_TRIM_DRIVE = "com.snowline.action.STOP_AND_TRIM_DRIVE"
        const val ACTION_ADD_PHOTO = "com.snowline.action.ADD_PHOTO"
        const val ACTION_ACK_FALL = "com.snowline.action.ACK_FALL"
        const val EXTRA_PHOTO_URI = "extra_photo_uri"
        const val EXTRA_SESSION_ID = "extra_session_id"

        private const val CHANNEL_TRACKING = "snowline_tracking"
        private const val CHANNEL_ALERTS = "snowline_alerts"
        private const val NOTIFICATION_ID = 1001
        private const val DRIVE_ALERT_NOTIFICATION_ID = 1002
        private const val CHUNK_FLUSH_SIZE = 30
        private const val MAX_SPARKLINE_POINTS = 90

        fun sendAction(
            context: Context,
            action: String,
            photoUri: String? = null,
            sessionId: String? = null
        ) {
            val intent = Intent(context, TrackingForegroundService::class.java).apply {
                this.action = action
                if (photoUri != null) putExtra(EXTRA_PHOTO_URI, photoUri)
                if (sessionId != null) putExtra(EXTRA_SESSION_ID, sessionId)
            }
            if (action == ACTION_START || action == ACTION_RESUME_SESSION) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
