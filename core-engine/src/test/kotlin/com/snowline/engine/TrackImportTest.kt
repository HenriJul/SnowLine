package com.snowline.engine

import com.snowline.engine.export.GpxExporter
import com.snowline.engine.importer.TrackFileDecoder
import com.snowline.engine.importer.TrackImportPipeline
import com.snowline.engine.model.ActivityState
import com.snowline.engine.model.GeoPoint
import com.snowline.engine.model.LiftFeature
import com.snowline.engine.model.LiftType
import com.snowline.engine.model.PisteDifficulty
import com.snowline.engine.model.PisteFeature
import com.snowline.engine.model.Resort
import com.snowline.engine.model.ResortPack
import com.snowline.engine.model.SegmentType
import com.snowline.engine.model.SkiSession
import com.snowline.engine.model.TrackPoint
import com.snowline.engine.resort.SpatialResortIndex
import com.snowline.engine.tracking.SkiDaySimulator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class TrackImportTest {

    private val valThorens = Resort(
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

    private val pack = ResortPack(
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

    @Test
    fun gpxRoundTripDetectsResortSegmentsRunsAndMatchesPistes() = runBlocking {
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
                accuracyM = 4f,
                slopeDeg = 18f,
                turnGForce = 1f,
                state = ActivityState.SKIING
            )
        }
        val gpx = GpxExporter.export(
            SkiSession("s1", pts.first().timestampMs, pts.last().timestampMs, false),
            pts
        )
        val parsed = TrackFileDecoder.decode(gpx.toByteArray(StandardCharsets.UTF_8), "val_thorens.gpx")
        assertEquals("GPX", parsed.format)
        assertEquals(frames.size, parsed.points.size)

        val result = TrackImportPipeline.process(
            parsed = parsed,
            resortIndex = SpatialResortIndex(listOf(valThorens)),
            packProvider = { if (it == "val_thorens") pack else null }
        )
        assertEquals("Val Thorens · Les 3 Vallées", result.session.displayResortTitle)
        assertEquals(2, result.session.runCount)
        assertEquals(2, result.session.liftCount)
        assertTrue(result.session.totalVerticalDropM > 900f)
        assertTrue(result.segments.any { it.type == SegmentType.LIFT_RIDE && it.matchedName == "Funitel de Péclet" })
        assertTrue(result.segments.any { it.type == SegmentType.SKI_RUN && it.matchedName != null })
    }

    @Test
    fun kmlLineStringAndGxTrackParseCleanly() {
        val kmlLine = """
            <?xml version="1.0" encoding="UTF-8"?>
            <kml xmlns="http://www.opengis.net/kml/2.2">
              <Document>
                <name>Alpine Run</name>
                <Placemark><LineString><coordinates>
                  6.5800,45.2980,2300 6.5850,45.3030,2500 6.5970,45.3115,2850
                </coordinates></LineString></Placemark>
              </Document>
            </kml>
        """.trimIndent()
        val parsedLine = TrackFileDecoder.decode(kmlLine.toByteArray(), "day.kml")
        assertEquals("Alpine Run", parsedLine.title)
        assertEquals(3, parsedLine.points.size)
        assertEquals(2300f, parsedLine.points.first().altitudeM, 0.1f)

        val kmlGx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <kml xmlns="http://www.opengis.net/kml/2.2" xmlns:gx="http://www.google.com/kml/ext/2.2">
              <Document><Placemark><gx:Track>
                <when>2026-01-10T09:00:00Z</when>
                <when>2026-01-10T09:00:05Z</when>
                <gx:coord>6.5970 45.3115 2850</gx:coord>
                <gx:coord>6.5800 45.2980 2300</gx:coord>
              </gx:Track></Placemark></Document>
            </kml>
        """.trimIndent()
        val parsedGx = TrackFileDecoder.decode(kmlGx.toByteArray(), "gx.kml")
        assertEquals(2, parsedGx.points.size)
        assertEquals(5_000L, parsedGx.points[1].timestampMs - parsedGx.points[0].timestampMs)
    }

    @Test
    fun kmzAndSkizZipArchivesDecodeCorrectly() {
        val gpxSample = """
            <gpx version="1.1"><trk><name>Powder Day</name><trkseg>
              <trkpt lat="45.3115" lon="6.5970"><ele>2850</ele><time>2026-01-12T10:00:00Z</time></trkpt>
              <trkpt lat="45.2980" lon="6.5800"><ele>2300</ele><time>2026-01-12T10:02:00Z</time></trkpt>
            </trkseg></trk></gpx>
        """.trimIndent()
        val skizBytes = zipSingle("track.gpx", gpxSample)
        val parsed = TrackFileDecoder.decode(skizBytes, "ski_day.skiz")
        assertTrue(parsed.format.contains("SKIZ"))
        assertEquals("Powder Day", parsed.title)
        assertEquals(2, parsed.points.size)
    }

    @Test
    fun csvTrackParserDecodesValidRows() {
        val csv = """
            timestamp,latitude,longitude,altitude,speed
            1766908800,45.3115,6.5970,2850,12.5
            1766908805,45.3080,6.5910,2780,14.2
        """.trimIndent()
        val parsed = TrackFileDecoder.decode(csv.toByteArray(), "run.csv")
        assertEquals("CSV", parsed.format)
        assertEquals(2, parsed.points.size)
        assertEquals(12.5f, parsed.points.first().speedMps!!, 0.01f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyFileThrowsDescriptiveError() {
        TrackFileDecoder.decode(ByteArray(0), "empty.gpx")
    }

    @Test
    fun multiTrackGpxSplitsIntoSeparateSessionsAndSkipsBadAccuracy() = runBlocking {
        val gpx = """
            <gpx version="1.1">
              <metadata><name>backup</name></metadata>
              <trk>
                <name>day1</name>
                <trkseg>
                  <trkpt lat="45.3115" lon="6.5970"><ele>2850</ele><time>2025-12-13T09:00:00Z</time><extensions><accuracy>4.0</accuracy><speed>10.0</speed></extensions></trkpt>
                  <trkpt lat="45.3100" lon="6.5940"><ele>2800</ele><time>2025-12-13T09:00:10Z</time><extensions><accuracy>95.0</accuracy><speed>10.0</speed></extensions></trkpt>
                  <trkpt lat="45.3080" lon="6.5900"><ele>2750</ele><time>2025-12-13T09:00:20Z</time><extensions><accuracy>5.0</accuracy><speed>10.0</speed></extensions></trkpt>
                  <trkpt lat="45.3050" lon="6.5860"><ele>2650</ele><time>2025-12-13T09:00:40Z</time><extensions><accuracy>4.5</accuracy><speed>12.0</speed></extensions></trkpt>
                  <trkpt lat="45.3020" lon="6.5830"><ele>2550</ele><time>2025-12-13T09:01:00Z</time><extensions><accuracy>4.0</accuracy><speed>12.0</speed></extensions></trkpt>
                  <trkpt lat="45.2980" lon="6.5800"><ele>2450</ele><time>2025-12-13T09:01:20Z</time><extensions><accuracy>4.0</accuracy><speed>12.0</speed></extensions></trkpt>
                </trkseg>
              </trk>
              <trk>
                <name>day2_morning</name>
                <trkseg>
                  <trkpt lat="45.3115" lon="6.5970"><ele>2850</ele><time>2025-12-14T09:00:00Z</time></trkpt>
                  <trkpt lat="45.3080" lon="6.5900"><ele>2750</ele><time>2025-12-14T09:00:20Z</time></trkpt>
                  <trkpt lat="45.3050" lon="6.5860"><ele>2650</ele><time>2025-12-14T09:00:40Z</time></trkpt>
                  <trkpt lat="45.3020" lon="6.5830"><ele>2550</ele><time>2025-12-14T09:01:00Z</time></trkpt>
                  <trkpt lat="45.2980" lon="6.5800"><ele>2450</ele><time>2025-12-14T09:01:20Z</time></trkpt>
                </trkseg>
              </trk>
              <trk>
                <name>day2_evening</name>
                <trkseg>
                  <trkpt lat="45.3115" lon="6.5970"><ele>2850</ele><time>2025-12-14T18:00:00Z</time></trkpt>
                  <trkpt lat="45.3080" lon="6.5900"><ele>2750</ele><time>2025-12-14T18:00:20Z</time></trkpt>
                  <trkpt lat="45.3050" lon="6.5860"><ele>2650</ele><time>2025-12-14T18:00:40Z</time></trkpt>
                  <trkpt lat="45.3020" lon="6.5830"><ele>2550</ele><time>2025-12-14T18:01:00Z</time></trkpt>
                  <trkpt lat="45.2980" lon="6.5800"><ele>2450</ele><time>2025-12-14T18:01:20Z</time></trkpt>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()
        val parsed = TrackFileDecoder.decode(gpx.toByteArray(StandardCharsets.UTF_8), "backup.gpx")
        assertEquals(3, parsed.tracks.size)
        val sessions = TrackImportPipeline.processAll(
            parsed = parsed,
            resortIndex = SpatialResortIndex(listOf(valThorens)),
            packProvider = { null }
        )
        assertEquals(3, sessions.size)
        // Sorted newest first; day1 should have filtered out the 95m accuracy point (5 points left)
        val day1 = sessions.last()
        assertEquals(5, day1.points.size)
    }

    @Test
    fun singleTrackSpanningTwoDaysAutoSplitsByGap() = runBlocking {
        val gpx = """
            <gpx version="1.1">
              <trk><name>combined</name><trkseg>
                <trkpt lat="45.3115" lon="6.5970"><ele>2850</ele><time>2025-12-13T09:00:00Z</time></trkpt>
                <trkpt lat="45.3080" lon="6.5900"><ele>2750</ele><time>2025-12-13T09:00:20Z</time></trkpt>
                <trkpt lat="45.3050" lon="6.5860"><ele>2650</ele><time>2025-12-13T09:00:40Z</time></trkpt>
                <trkpt lat="45.3020" lon="6.5830"><ele>2550</ele><time>2025-12-13T09:01:00Z</time></trkpt>
                <trkpt lat="45.2980" lon="6.5800"><ele>2450</ele><time>2025-12-13T09:01:20Z</time></trkpt>
                <trkpt lat="45.3115" lon="6.5970"><ele>2850</ele><time>2025-12-14T09:00:00Z</time></trkpt>
                <trkpt lat="45.3080" lon="6.5900"><ele>2750</ele><time>2025-12-14T09:00:20Z</time></trkpt>
                <trkpt lat="45.3050" lon="6.5860"><ele>2650</ele><time>2025-12-14T09:00:40Z</time></trkpt>
                <trkpt lat="45.3020" lon="6.5830"><ele>2550</ele><time>2025-12-14T09:01:00Z</time></trkpt>
                <trkpt lat="45.2980" lon="6.5800"><ele>2450</ele><time>2025-12-14T09:01:20Z</time></trkpt>
              </trkseg></trk>
            </gpx>
        """.trimIndent()
        val parsed = TrackFileDecoder.decode(gpx.toByteArray(StandardCharsets.UTF_8), "combined.gpx")
        val sessions = TrackImportPipeline.processAll(
            parsed = parsed,
            resortIndex = SpatialResortIndex(listOf(valThorens)),
            packProvider = { null }
        )
        assertEquals(2, sessions.size)
        assertEquals(5, sessions[0].points.size)
        assertEquals(5, sessions[1].points.size)
    }

    @Test
    fun nativeSkiTracksSkizArchiveDecodesMetricsAndSegments() = runBlocking {
        val trackXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <track version="1.0" name="Day 2 2015/2016" description="Damüls, 25. Dez" activity="skiing" conditions="snow-hard-pack" weather="sunny" rating="4">
              <metrics>
                <maxspeed>21.02</maxspeed>
                <maxdescentspeed>20.33</maxdescentspeed>
                <maxdescentsteepness>25.82</maxdescentsteepness>
                <totalascent>623.3</totalascent>
                <totaldescent>450.5</totaldescent>
                <maxaltitude>2048.7</maxaltitude>
                <minaltitude>1425.5</minaltitude>
                <distance>5684.9</distance>
                <descentdistance>2491.6</descentdistance>
                <ascentdistance>3193.3</ascentdistance>
                <averagedescentspeed>10.2</averagedescentspeed>
                <averageascentspeed>3.32</averageascentspeed>
              </metrics>
            </track>
        """.trimIndent()
        val nodesCsv = """
            1451031002.999,47.3020,9.8820,1900.0,0.0,12.5,0.0,0.0
            1451031012.999,47.3000,9.8800,1800.0,0.0,14.0,0.0,0.0
            1451031022.999,47.2980,9.8780,1650.0,0.0,15.5,0.0,0.0
            1451031032.999,47.2960,9.8760,1500.0,0.0,4.0,0.0,0.0
            1451031100.000,47.2980,9.8790,1750.0,0.0,3.5,0.0,0.0
            1451031200.000,47.3020,9.8820,2048.7,0.0,3.3,0.0,0.0
        """.trimIndent()
        val segmentCsv = """
            4
            1451031002.999,1451031030.000,8,0,0,Abfahrt 1,,ski_run,,,,27.000,10.5,2491.6,-450.5,20.33,12.0,25.82,1450.0,1900.0,1900.0,1450.0
            1451031032.000,1451031200.000,10,0,0,Lift 1,,ski_lift,,,,168.000,3.32,3193.3,623.3,4.2,11.0,27.9,1425.5,2048.7,1425.5,2048.7
        """.trimIndent()

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            listOf(
                "Track.xml" to trackXml,
                "Nodes.csv" to nodesCsv,
                "Segment.csv" to segmentCsv,
                "Photos.csv" to ""
            ).forEach { (name, content) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }
        }

        val parsed = TrackFileDecoder.decode(baos.toByteArray(), "2015_12_25_09_10_02.skiz")
        assertEquals("SKIZ (SkiTracks)", parsed.format)
        assertEquals(6, parsed.points.size)
        assertNotNull(parsed.skizMetadata)
        assertEquals(2, parsed.skizMetadata!!.segments.size)

        val damuls = Resort(
            id = "damuls_mellau",
            name = "Damüls-Mellau",
            parentArea = "Bregenzerwald",
            country = "Austria",
            region = "Vorarlberg",
            centroidLat = 47.302,
            centroidLon = 9.882,
            baseElevationM = 1430,
            summitElevationM = 2050,
            boundary = listOf(
                GeoPoint(47.27, 9.845),
                GeoPoint(47.27, 9.92),
                GeoPoint(47.34, 9.92),
                GeoPoint(47.34, 9.845)
            )
        )
        val result = TrackImportPipeline.processAll(
            parsed = parsed,
            resortIndex = SpatialResortIndex(listOf(damuls)),
            packProvider = { null }
        ).single()

        assertEquals("Damüls-Mellau", result.session.resortName)
        assertEquals(1, result.session.runCount)
        assertEquals(1, result.session.liftCount)
        assertEquals(2491.6f, result.session.descentDistance3dM, 0.1f)
        assertEquals(3193.3f, result.session.ascentDistance3dM, 0.1f)
        assertEquals(3.32f, result.session.avgAscentSpeedMps, 0.01f)
        assertEquals("Packed", result.session.snowCondition)
        assertEquals("Sunny", result.session.weather)
        assertEquals("Skiing", result.session.activityType)
        assertEquals(4, result.session.rating)
        assertEquals(ActivityState.SKIING, result.points.first().state)
        assertEquals(ActivityState.ON_LIFT, result.points.last().state)
    }

    private fun zipSingle(entryName: String, content: String): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry(entryName))
            zos.write(content.toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
        }
        return baos.toByteArray()
    }
}
