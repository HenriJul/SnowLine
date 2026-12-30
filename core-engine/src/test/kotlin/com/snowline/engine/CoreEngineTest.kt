package com.snowline.engine

import com.snowline.engine.export.GpxExporter
import com.snowline.engine.export.KmlExporter
import com.snowline.engine.model.ActivityState
import com.snowline.engine.model.GeoPoint
import com.snowline.engine.model.LiftFeature
import com.snowline.engine.model.LiftType
import com.snowline.engine.model.PisteDifficulty
import com.snowline.engine.model.PisteFeature
import com.snowline.engine.model.Resort
import com.snowline.engine.model.ResortPack
import com.snowline.engine.model.SegmentType
import com.snowline.engine.model.TrackPoint
import com.snowline.engine.resort.PisteMatcher
import com.snowline.engine.resort.SpatialResortIndex
import com.snowline.engine.sensors.BarometricAltitudeFilter
import com.snowline.engine.sensors.GnssQualityFilter
import com.snowline.engine.sensors.ImuKinematicsEngine
import com.snowline.engine.sensors.RawGnssFix
import com.snowline.engine.storage.TrackPointCodec
import com.snowline.engine.importer.TrackFileDecoder
import com.snowline.engine.importer.TrackImportPipeline
import com.snowline.engine.tracking.DriveHomeDetector
import com.snowline.engine.tracking.RunSegmentationEngine
import com.snowline.engine.tracking.SkiDaySimulator
import com.snowline.engine.util.GeoMath
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CoreEngineTest {

    @Test
    fun barometricFilterTracksSubMeterDeltaAndCompensatesWeatherDrift() {
        val filter = BarometricAltitudeFilter()
        val t0 = 1_000_000L
        // Anchor at 2300m
        filter.onGnssAltitude(2300.0, 5.0f, t0)
        val pStart = pressureAt(2300.0, 1013.25)
        filter.onBarometerReading(pStart.toFloat(), t0 + 100)

        // Small 0.5m descent resolves accurately
        val pDown = pressureAt(2299.5, 1013.25)
        val altAfterSmallDrop = filter.onBarometerReading(pDown.toFloat(), t0 + 1100)
        assertTrue("Expected ~2299.5m, got $altAfterSmallDrop", abs(altAfterSmallDrop - 2299.5f) < 0.35f)

        // Simulate weather front dropping sea-level pressure from 1013.25 -> 1005.0 hPa while staying at 2300m
        var t = t0 + 2000
        repeat(400) {
            val frontP = pressureAt(2300.0, 1005.0)
            filter.onBarometerReading(frontP.toFloat(), t)
            filter.onGnssAltitude(2300.0, 4.0f, t)
            t += 1_000L
        }
        assertTrue(
            "Expected p0 to drift down toward 1005 hPa, got ${filter.currentSeaLevelPressureHpa}",
            filter.currentSeaLevelPressureHpa < 1008.0f
        )
        assertTrue(
            "Expected calibrated altitude near 2300m, got ${filter.currentAltitudeM}",
            abs(filter.currentAltitudeM - 2300f) < 15f
        )
    }

    @Test
    fun barometricFilterFallbackWithoutBarometer() {
        val filter = BarometricAltitudeFilter()
        var t = 0L
        // Noisy GNSS readings around 2500m
        val samples = listOf(2500.0, 2518.0, 2485.0, 2506.0, 2494.0, 2502.0)
        var lastAlt = 0f
        for (s in samples) {
            lastAlt = filter.onGnssAltitude(s, 10f, t)
            t += 1_000L
        }
        assertTrue("Smoothed altitude should stay near 2500m, got $lastAlt", abs(lastAlt - 2500f) < 10f)
    }

    @Test
    fun gnssQualityFilterRejectsMultipathAndImpossibleAcceleration() {
        val filter = GnssQualityFilter(maxAccuracyM = 25f, minSatellites = 4, maxAccelerationMps2 = 16f)
        val t0 = 1_000_000L
        val valid1 = RawGnssFix(t0, 45.3000, 6.5800, 2300.0, 2348.0, 5.0f, 10.0f, 0f, false, 12)
        assertNotNull(filter.evaluate(valid1))

        // Poor accuracy fix rejected
        val badAcc = valid1.copy(timestampMs = t0 + 1000, accuracyM = 40f)
        assertNull(filter.evaluate(badAcc))

        // Low satellite count rejected
        val lowSats = valid1.copy(timestampMs = t0 + 2000, satellitesUsed = 3)
        assertNull(filter.evaluate(lowSats))

        // Teleportation spike (500m in 1s) rejected
        val teleport = valid1.copy(timestampMs = t0 + 1000, latitude = 45.3050, speedMps = 12f)
        assertNull(filter.evaluate(teleport))

        // Reasonable next fix accepted
        val valid2 = valid1.copy(timestampMs = t0 + 1000, latitude = 45.3001, speedMps = 11.1f)
        val out = filter.evaluate(valid2)
        assertNotNull(out)
        assertTrue(out!!.smoothedSpeedMps in 10.0f..11.5f)
        assertEquals(3, filter.rejectedCount)
    }

    @Test
    fun imuKinematicsIsPocketOrientationInvariantAndDetectsJump() {
        val upright = ImuKinematicsEngine(windowSamples = 10)
        val rotated = ImuKinematicsEngine(windowSamples = 10)
        // 90-degree rotation around X axis: (x, y, z) -> (x, -z, y)
        val rot90X = floatArrayOf(
            1f, 0f, 0f,
            0f, 0f, -1f,
            0f, 1f, 0f
        )
        rotated.updateRotationMatrix(rot90X)

        var t = 0L
        repeat(10) {
            val m1 = upright.onLinearAcceleration(3.0f, 4.0f, 1.5f, t, isSkiing = true)
            // Inverse-rotated phone acceleration representing the same world vector
            val m2 = rotated.onLinearAcceleration(3.0f, 1.5f, -4.0f, t, isSkiing = true)
            assertEquals(m1.vibrationRmsMps2, m2.vibrationRmsMps2, 0.01f)
            assertEquals(m1.lateralGForce, m2.lateralGForce, 0.01f)
            t += 40L
        }

        // Simulate jump: 350ms freefall (wz = -9.8 -> total ~0g), then landing (wz = +14 -> ~2.4g)
        repeat(9) {
            upright.onLinearAcceleration(0f, 0f, -9.5f, t, isSkiing = true)
            t += 50L
        }
        val landing = upright.onLinearAcceleration(0f, 0f, 14.0f, t, isSkiing = true)
        assertEquals(1, landing.jumpCount)
        assertTrue("Expected airtime >= 250ms, got ${landing.lastJumpAirtimeMs}", landing.lastJumpAirtimeMs >= 250L)
    }

    @Test
    fun runSegmentationEngineDetectsFullSimulatedSkiDay() {
        val frames = SkiDaySimulator.generateValThorensDay()
        val gnss = GnssQualityFilter()
        val baro = BarometricAltitudeFilter()
        val imu = ImuKinematicsEngine(windowSamples = 6)
        val seg = RunSegmentationEngine()
        val pack = sampleValThorensPack()

        seg.startSession(sessionId = "sim-test", startTimeMs = frames.first().fix.timestampMs)
        val allPoints = mutableListOf<TrackPoint>()

        for (f in frames) {
            val filtered = gnss.evaluate(f.fix) ?: continue
            baro.onBarometerReading(f.pressureHpa, f.fix.timestampMs)
            val alt = baro.onGnssAltitude(f.fix.altitudeMslM, 4.0f, f.fix.timestampMs)
            val imuMetrics = imu.onLinearAcceleration(
                f.accelX, f.accelY, f.accelZ,
                f.fix.timestampMs,
                isSkiing = seg.state == ActivityState.SKIING
            )
            val slope = GeoMath.slopePitchDegrees(
                filtered.horizontalDistanceM,
                (alt - (allPoints.lastOrNull()?.altitudeMslM ?: alt)).toDouble()
            )
            val tp = TrackPoint(
                timestampMs = f.fix.timestampMs,
                latitude = f.fix.latitude,
                longitude = f.fix.longitude,
                altitudeMslM = alt,
                rawGpsAltitudeM = f.fix.altitudeMslM.toFloat(),
                baroPressureHpa = f.pressureHpa,
                speedMps = filtered.smoothedSpeedMps,
                verticalSpeedMps = baro.currentVerticalSpeedMps,
                bearingDeg = filtered.effectiveBearingDeg,
                accuracyM = f.fix.accuracyM,
                slopeDeg = slope,
                turnGForce = imuMetrics.lateralGForce,
                state = seg.state
            )
            allPoints.add(tp)
            val update = seg.processPoint(tp, imuMetrics.vibrationRmsMps2, imuMetrics.jumpCount)
            update.completedSegment?.let { completed ->
                val match = PisteMatcher.matchSegment(completed.type, update.completedSegmentPoints, pack)
                seg.updateSegmentMatch(completed.id, match.matchedName, match.difficulty, match.liftType)
            }
        }

        val (session, segments) = seg.finishSession(frames.last().fix.timestampMs)
        assertEquals("Expected 2 ski runs in simulated day, segments=$segments", 2, session.runCount)
        assertEquals("Expected 2 lifts in simulated day, segments=$segments", 2, session.liftCount)
        assertTrue("Expected vertical drop > 900m, got ${session.totalVerticalDropM}", session.totalVerticalDropM > 900f)
        assertTrue("Expected 3D distance > 6000m, got ${session.totalDistance3dM}", session.totalDistance3dM > 6000f)

        val matchedRuns = segments.filter { it.type == SegmentType.SKI_RUN && it.matchedName != null }
        assertTrue("Expected pistes matched in Val Thorens pack, got $segments", matchedRuns.isNotEmpty())
        val matchedLifts = segments.filter { it.type == SegmentType.LIFT_RIDE && it.matchedName == "Funitel de Péclet" }
        assertTrue("Expected Funitel de Péclet matched, got $segments", matchedLifts.isNotEmpty())
    }

    @Test
    fun spatialResortIndexDetectsMegaResortAndBackcountry() {
        val valThorens = Resort(
            id = "val_thorens",
            name = "Val Thorens",
            parentArea = "Les 3 Vallées",
            country = "France",
            region = "Savoie",
            centroidLat = 45.2980,
            centroidLon = 6.5800,
            baseElevationM = 1800,
            summitElevationM = 3230,
            boundary = listOf(
                GeoPoint(45.27, 6.55),
                GeoPoint(45.27, 6.63),
                GeoPoint(45.33, 6.63),
                GeoPoint(45.33, 6.55)
            )
        )
        val whistler = Resort(
            id = "whistler",
            name = "Whistler Blackcomb",
            parentArea = null,
            country = "Canada",
            region = "British Columbia",
            centroidLat = 50.1163,
            centroidLon = -122.9574,
            baseElevationM = 652,
            summitElevationM = 2284,
            boundary = listOf(
                GeoPoint(50.04, -123.02),
                GeoPoint(50.04, -122.84),
                GeoPoint(50.16, -122.84),
                GeoPoint(50.16, -123.02)
            )
        )

        val index = SpatialResortIndex(listOf(valThorens, whistler))

        val insideVt = index.findResort(45.30, 6.59)
        assertFalse(insideVt.isBackcountry)
        assertEquals("Val Thorens · Les 3 Vallées", insideVt.displayName)
        assertEquals(1.0f, insideVt.confidence, 0.01f)

        val insideWhistler = index.findResort(50.10, -122.95)
        assertFalse(insideWhistler.isBackcountry)
        assertEquals("Whistler Blackcomb", insideWhistler.displayName)

        val backcountry = index.findResort(46.00, 7.00)
        assertTrue(backcountry.isBackcountry)
        assertEquals("Backcountry", backcountry.displayName)
    }

    @Test
    fun trackPointCodecRoundTripAndCompactSize() {
        val sample = listOf(
            TrackPoint(
                timestampMs = 1_766_908_800_000L,
                latitude = 45.2981234,
                longitude = 6.5805678,
                altitudeMslM = 2543.6f,
                rawGpsAltitudeM = 2592.1f,
                baroPressureHpa = 744.2f,
                speedMps = 17.85f,
                verticalSpeedMps = -5.42f,
                bearingDeg = 213.4f,
                accuracyM = 4.2f,
                slopeDeg = 21.7f,
                turnGForce = 1.62f,
                state = ActivityState.SKIING
            ),
            TrackPoint(
                timestampMs = 1_766_908_801_000L,
                latitude = 45.2979876,
                longitude = 6.5804321,
                altitudeMslM = 2538.1f,
                rawGpsAltitudeM = 2586.5f,
                baroPressureHpa = 744.7f,
                speedMps = 18.21f,
                verticalSpeedMps = -5.50f,
                bearingDeg = 215.0f,
                accuracyM = 3.9f,
                slopeDeg = 22.1f,
                turnGForce = 1.85f,
                state = ActivityState.SKIING
            )
        )

        val bytes = TrackPointCodec.encode(sample)
        assertEquals(sample.size * TrackPointCodec.BYTES_PER_POINT, bytes.size)
        assertEquals(44, TrackPointCodec.BYTES_PER_POINT)

        val decoded = TrackPointCodec.decode(bytes)
        assertEquals(sample.size, decoded.size)
        for (i in sample.indices) {
            assertEquals(sample[i].timestampMs, decoded[i].timestampMs)
            assertEquals(sample[i].latitude, decoded[i].latitude, 1e-6)
            assertEquals(sample[i].longitude, decoded[i].longitude, 1e-6)
            assertEquals(sample[i].altitudeMslM, decoded[i].altitudeMslM, 0.01f)
            assertEquals(sample[i].speedMps, decoded[i].speedMps, 0.02f)
            assertEquals(sample[i].slopeDeg, decoded[i].slopeDeg, 0.11f)
            assertEquals(sample[i].turnGForce, decoded[i].turnGForce, 0.02f)
            assertEquals(sample[i].state, decoded[i].state)
        }
    }

    @Test
    fun gpxAndKmlExportersProduceValidXml() {
        val frames = SkiDaySimulator.generateValThorensDay().take(20)
        val pts = frames.map {
            TrackPoint(
                timestampMs = it.fix.timestampMs,
                latitude = it.fix.latitude,
                longitude = it.fix.longitude,
                altitudeMslM = it.fix.altitudeMslM.toFloat(),
                rawGpsAltitudeM = it.fix.rawEllipsoidAltitudeM.toFloat(),
                baroPressureHpa = it.pressureHpa,
                speedMps = it.fix.speedMps,
                verticalSpeedMps = 3.9f,
                bearingDeg = 45f,
                accuracyM = it.fix.accuracyM,
                slopeDeg = 18f,
                turnGForce = 1.0f,
                state = ActivityState.ON_LIFT
            )
        }
        val session = RunSegmentationEngine().run {
            startSession("exp-1", pts.first().timestampMs)
            updateResort("val_thorens", "Val Thorens", "Les 3 Vallées", "France")
            currentSessionSnapshot(false, pts.last().timestampMs)
        }
        val gpx = GpxExporter.export(session, pts)
        assertTrue(gpx.contains("<gpx version=\"1.1\""))
        assertTrue(gpx.contains("Val Thorens · Les 3 Vallées"))
        assertTrue(gpx.contains("<trkpt"))
        assertTrue(gpx.contains("<ele>"))

        val kml = KmlExporter.export(session, emptyList(), pts)
        assertTrue(kml.contains("<kml xmlns="))
        assertTrue(kml.contains("<altitudeMode>absolute</altitudeMode>"))
        assertTrue(kml.contains("<coordinates>"))
    }

    @Test
    fun driveHomeDetectorNeverTriggersWhileSkiingOrOnLift() {
        val resort = Resort(
            id = "val_thorens",
            name = "Val Thorens",
            parentArea = "Les 3 Vallées",
            country = "France",
            region = "Savoie",
            centroidLat = 45.2980,
            centroidLon = 6.5800,
            baseElevationM = 1800,
            summitElevationM = 3230,
            boundary = listOf(
                GeoPoint(45.27, 6.55),
                GeoPoint(45.27, 6.63),
                GeoPoint(45.33, 6.63),
                GeoPoint(45.33, 6.55)
            )
        )
        val anchor = GeoPoint(45.2980, 6.5800)

        fun pt(tsMs: Long, lat: Double, lon: Double, alt: Float, spd: Float) = TrackPoint(
            timestampMs = tsMs,
            latitude = lat,
            longitude = lon,
            altitudeMslM = alt,
            rawGpsAltitudeM = alt,
            baroPressureHpa = Float.NaN,
            speedMps = spd,
            verticalSpeedMps = 0f,
            bearingDeg = 0f,
            accuracyM = 4f,
            slopeDeg = 0f,
            turnGForce = 1f,
            state = ActivityState.SKIING
        )

        // 1. Fast downhill skier (22 m/s, 150s, -450m drop, even far outside resort) -> NEVER triggers
        val det1 = DriveHomeDetector()
        var triggered = false
        for (s in 0..150 step 5) {
            val lat = 45.40 + s * 0.00019
            val r = det1.evaluate(pt(s * 1000L, lat, 6.58, 2800f - s * 3f, 22f), resort, anchor)
            if (r.isDriving) triggered = true
        }
        assertFalse("Downhill skier must never trigger drive detection", triggered)

        // 2. Fast flat cat-track inside resort bounds (16 m/s, 150s, -5m drop) -> NEVER triggers
        val det2 = DriveHomeDetector()
        triggered = false
        for (s in 0..150 step 5) {
            val lat = 45.285 + (s % 40) * 0.00015
            val r = det2.evaluate(pt(s * 1000L, lat, 6.58, 2300f - s * 0.03f, 16f), resort, anchor)
            if (r.isDriving) triggered = true
        }
        assertFalse("Flat cat-track inside resort must never trigger drive detection", triggered)

        // 3. Fast gondola climb (+400m gain, 11 m/s, 180s) -> NEVER triggers
        val det3 = DriveHomeDetector()
        triggered = false
        for (s in 0..180 step 5) {
            val lat = 45.40 + s * 0.00010
            val r = det3.evaluate(pt(s * 1000L, lat, 6.58, 1800f + s * 2.2f, 11f), resort, anchor)
            if (r.isDriving) triggered = true
        }
        assertFalse("Gondola climb must never trigger drive detection", triggered)

        // 4. Flat highway drive 5 km outside resort (18 m/s, 135s, ±4m) -> MUST trigger
        val det4 = DriveHomeDetector()
        var triggerResult: com.snowline.engine.tracking.DriveDetectionResult? = null
        val tBase = 10_000_000L
        for (s in 0..135 step 5) {
            // ~0.000162 deg lat/m at 45° -> 18 m/s = 0.000162 * 18 deg/s
            val lat = 45.42 + s * 0.000162
            val alt = 820f + if (s % 10 == 0) 0.5f else -0.5f
            val r = det4.evaluate(pt(tBase + s * 1000L, lat, 6.58, alt, 18f), resort, anchor)
            if (r.isDriving && triggerResult == null) triggerResult = r
        }
        assertNotNull("Sustained flat highway drive outside resort must trigger", triggerResult)
        assertEquals(tBase, triggerResult!!.driveStartMs)
    }

    @Test
    fun recomputeSessionTrimsTailAndPreservesMetadata() = runBlocking {
        val frames = SkiDaySimulator.generateValThorensDay()
        val pts = frames.map {
            TrackPoint(
                timestampMs = it.fix.timestampMs,
                latitude = it.fix.latitude,
                longitude = it.fix.longitude,
                altitudeMslM = it.fix.altitudeMslM.toFloat(),
                rawGpsAltitudeM = it.fix.rawEllipsoidAltitudeM.toFloat(),
                baroPressureHpa = it.pressureHpa,
                speedMps = it.fix.speedMps,
                verticalSpeedMps = 0f,
                bearingDeg = 0f,
                accuracyM = it.fix.accuracyM,
                slopeDeg = 12f,
                turnGForce = 1f,
                state = ActivityState.SKIING
            )
        }
        val base = RunSegmentationEngine().run {
            startSession("trim-1", pts.first().timestampMs)
            updateResort("val_thorens", "Val Thorens", "Les 3 Vallées", "France")
            currentSessionSnapshot(isActive = true, endTimeMs = pts.last().timestampMs)
        }.copy(snowCondition = "Powder", gear = "Black Crows Atris", notes = "Bluebird!")

        val trimmedPts = pts.take(pts.size / 2)
        val (recomputed, _) = TrackImportPipeline.recomputeSession(base, trimmedPts, sampleValThorensPack())
        assertFalse(recomputed.isActive)
        assertEquals("trim-1", recomputed.id)
        assertEquals("Powder", recomputed.snowCondition)
        assertEquals("Black Crows Atris", recomputed.gear)
        assertEquals("Bluebird!", recomputed.notes)
        assertEquals(trimmedPts.last().timestampMs, recomputed.endTimeMs)
        assertTrue(recomputed.totalDistance3dM > 0f)
    }

    @Test
    fun multiTrackGpxExportAllRoundTrips() {
        val frames = SkiDaySimulator.generateValThorensDay().take(40)
        fun mkPts(offsetMs: Long) = frames.map {
            TrackPoint(
                timestampMs = it.fix.timestampMs + offsetMs,
                latitude = it.fix.latitude,
                longitude = it.fix.longitude,
                altitudeMslM = it.fix.altitudeMslM.toFloat(),
                rawGpsAltitudeM = it.fix.rawEllipsoidAltitudeM.toFloat(),
                baroPressureHpa = it.pressureHpa,
                speedMps = it.fix.speedMps,
                verticalSpeedMps = 0f,
                bearingDeg = 0f,
                accuracyM = it.fix.accuracyM,
                slopeDeg = 12f,
                turnGForce = 1f,
                state = ActivityState.SKIING
            )
        }
        val pts1 = mkPts(0L)
        val pts2 = mkPts(86_400_000L)
        val s1 = RunSegmentationEngine().run {
            startSession("bk-1", pts1.first().timestampMs)
            updateResort("val_thorens", "Val Thorens", "Les 3 Vallées", "France")
            currentSessionSnapshot(false, pts1.last().timestampMs)
        }
        val s2 = RunSegmentationEngine().run {
            startSession("bk-2", pts2.first().timestampMs)
            updateResort("whistler", "Whistler Blackcomb", null, "Canada")
            currentSessionSnapshot(false, pts2.last().timestampMs)
        }

        val xml = GpxExporter.exportAll(listOf(s1 to pts1, s2 to pts2))
        val parsed = TrackFileDecoder.decode(xml.byteInputStream(), "snowline_backup.gpx")
        assertEquals(2, parsed.tracks.size)
        assertEquals(40, parsed.tracks[0].points.size)
        assertEquals(40, parsed.tracks[1].points.size)
    }

    @Test
    fun pisteMatcherIdentifiesCompoundRunsDeduplicatesRefsAndPrefersNamed() {
        val pack = ResortPack(
            resortId = "damuls",
            resortName = "Damüls",
            version = 2,
            pistes = listOf(
                PisteFeature(
                    id = "p3",
                    name = "#3 Hohes Licht",
                    difficulty = PisteDifficulty.EASY,
                    geometry = listOf(GeoPoint(47.3000, 9.8800), GeoPoint(47.2950, 9.8800))
                ),
                PisteFeature(
                    id = "p1",
                    name = "#1 Herzegg",
                    difficulty = PisteDifficulty.INTERMEDIATE,
                    geometry = listOf(GeoPoint(47.2950, 9.8800), GeoPoint(47.2900, 9.8800))
                ),
                PisteFeature(
                    id = "p1_dup",
                    name = "#1 Herzegg Abfahrt",
                    difficulty = PisteDifficulty.INTERMEDIATE,
                    geometry = listOf(GeoPoint(47.2925, 9.8800), GeoPoint(47.2900, 9.8800))
                ),
                PisteFeature(
                    id = "unnamed_conn",
                    name = "",
                    difficulty = PisteDifficulty.EASY,
                    // Slightly closer (5m east), unnamed connector should lose to named piste within 18m bonus
                    geometry = listOf(GeoPoint(47.3000, 9.88006), GeoPoint(47.2950, 9.88006))
                )
            ),
            lifts = emptyList()
        )

        val runPts = (0..20).map { i ->
            val lat = 47.3000 - i * 0.0005
            val lon = if (i <= 10) 9.88005 else 9.88000
            TrackPoint(
                timestampMs = i * 1000L,
                latitude = lat,
                longitude = lon,
                altitudeMslM = 2000f - i * 15f,
                rawGpsAltitudeM = 2000f - i * 15f,
                baroPressureHpa = Float.NaN,
                speedMps = 12f,
                verticalSpeedMps = -3f,
                bearingDeg = 180f,
                accuracyM = 4f,
                slopeDeg = 15f,
                turnGForce = 1f,
                state = ActivityState.SKIING
            )
        }

        val res = PisteMatcher.matchSegment(SegmentType.SKI_RUN, runPts, pack)
        assertEquals("#3 Hohes Licht → #1 Herzegg", res.matchedName)
        assertEquals(2, res.matchedPistes.size)
        assertEquals("#3 Hohes Licht", res.matchedPistes[0].name)
        assertEquals("#1 Herzegg", res.matchedPistes[1].name)
        assertTrue(res.overlapFraction > 0.9f)

        assertTrue(PisteMatcher.isPlaceholderSegmentName("Abfahrt 1"))
        assertTrue(PisteMatcher.isPlaceholderSegmentName("Lift 3"))
        assertTrue(PisteMatcher.isPlaceholderSegmentName("Run #12"))
        assertTrue(PisteMatcher.isPlaceholderSegmentName(null))
        assertFalse(PisteMatcher.isPlaceholderSegmentName("#1 Herzegg"))
        assertFalse(PisteMatcher.isPlaceholderSegmentName("Uga-Express"))
    }

    @Test
    fun resortCompletionAndPolylineLengthWorkAccurately() {
        val pack = ResortPack(
            resortId = "damuls",
            resortName = "Damüls",
            version = 2,
            pistes = listOf(
                PisteFeature("p1a", "#1 Herzegg", PisteDifficulty.EASY, listOf(GeoPoint(47.3000, 9.8800), GeoPoint(47.2910, 9.8800))),
                PisteFeature("p1b", "#1 Herzegg Variante", PisteDifficulty.EASY, listOf(GeoPoint(47.2950, 9.8800), GeoPoint(47.2910, 9.8800))),
                PisteFeature("p2", "#2 Uga", PisteDifficulty.INTERMEDIATE, listOf(GeoPoint(47.3000, 9.8850), GeoPoint(47.2900, 9.8850))),
                PisteFeature("p3", "#3 Hohes Licht", PisteDifficulty.EASY, listOf(GeoPoint(47.3050, 9.8800), GeoPoint(47.3000, 9.8800))),
                PisteFeature("p_unnamed", "", PisteDifficulty.EASY, listOf(GeoPoint(47.3000, 9.8820), GeoPoint(47.2990, 9.8820)))
            ),
            lifts = listOf(
                LiftFeature("l1", "Uga-Express", LiftType.CHAIR_LIFT, 1400f, 1800f, listOf(GeoPoint(47.29, 9.88), GeoPoint(47.30, 9.88))),
                LiftFeature("l2", "Gipfelbahn", LiftType.GONDOLA, 1400f, 2000f, listOf(GeoPoint(47.29, 9.89), GeoPoint(47.30, 9.89)))
            )
        )
        val segs = listOf(
            com.snowline.engine.model.TrackSegment(
                id = "s1", sessionId = "ses1", index = 1, type = SegmentType.SKI_RUN,
                startTimeMs = 0L, endTimeMs = 60_000L, startAltitudeM = 2000f, endAltitudeM = 1700f,
                verticalDropM = 300f, verticalGainM = 0f, distance3dM = 1200f,
                maxSpeedMps = 18f, avgSpeedMps = 12f, maxSlopeDeg = 22f, avgSlopeDeg = 14f,
                peakTurnG = 1.4f, jumpCount = 0, matchedName = "#3 Hohes Licht → #1 Herzegg",
                difficulty = PisteDifficulty.EASY
            ),
            com.snowline.engine.model.TrackSegment(
                id = "s2", sessionId = "ses1", index = 2, type = SegmentType.LIFT_RIDE,
                startTimeMs = 60_000L, endTimeMs = 180_000L, startAltitudeM = 1700f, endAltitudeM = 2000f,
                verticalDropM = 0f, verticalGainM = 300f, distance3dM = 900f,
                maxSpeedMps = 5f, avgSpeedMps = 4f, maxSlopeDeg = 15f, avgSlopeDeg = 10f,
                peakTurnG = 1f, jumpCount = 0, matchedName = "Uga-Express",
                liftType = LiftType.CHAIR_LIFT
            )
        )

        val comp = PisteMatcher.computeResortCompletion(pack, segs)
        assertEquals(2, comp.skiedPistes)
        assertEquals(3, comp.totalPistes) // unnamed + #1 duplicate excluded
        assertEquals(1, comp.riddenLifts)
        assertEquals(2, comp.totalLifts)
        assertTrue("#1" in comp.skiedPisteKeys)
        assertTrue("#3" in comp.skiedPisteKeys)

        val lenM = PisteMatcher.computePolylineLengthMeters(pack.pistes[0].geometry)
        assertTrue("Expected ~1000m, got $lenM", lenM in 950.0..1050.0)
    }

    private fun pressureAt(altM: Double, seaLevelP: Double): Double =
        seaLevelP * Math.pow(1.0 - altM / 44330.0, 1.0 / 0.19029495718363465)

    private fun sampleValThorensPack(): ResortPack = ResortPack(
        resortId = "val_thorens",
        resortName = "Val Thorens",
        version = 1,
        pistes = listOf(
            PisteFeature(
                id = "christine",
                name = "Christine",
                difficulty = PisteDifficulty.INTERMEDIATE,
                geometry = listOf(
                    GeoPoint(45.3115, 6.5970),
                    GeoPoint(45.3055, 6.5865),
                    GeoPoint(45.2980, 6.5800)
                )
            ),
            PisteFeature(
                id = "col",
                name = "Col",
                difficulty = PisteDifficulty.EASY,
                geometry = listOf(
                    GeoPoint(45.3115, 6.5970),
                    GeoPoint(45.3030, 6.5930),
                    GeoPoint(45.2980, 6.5800)
                )
            )
        ),
        lifts = listOf(
            LiftFeature(
                id = "funitel_peclet",
                name = "Funitel de Péclet",
                liftType = LiftType.FUNITEL,
                baseElevationM = 2300f,
                topElevationM = 2850f,
                geometry = listOf(
                    GeoPoint(45.2980, 6.5800),
                    GeoPoint(45.3115, 6.5970)
                )
            )
        )
    )
}
