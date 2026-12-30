package com.snowline.skitracker.ui.map

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.snowline.engine.model.ActivityState
import com.snowline.engine.model.GeoPoint
import com.snowline.engine.model.LiftFeature
import com.snowline.engine.model.PisteDifficulty
import com.snowline.engine.model.PisteFeature
import com.snowline.engine.model.Resort
import com.snowline.engine.model.ResortPack
import com.snowline.engine.model.SegmentType
import com.snowline.engine.model.SessionPhoto
import com.snowline.engine.model.SkiSession
import com.snowline.engine.model.TrackPoint
import com.snowline.engine.model.TrackSegment
import com.snowline.engine.resort.PisteMatcher
import com.snowline.engine.util.GeoMath
import com.snowline.skitracker.R
import com.snowline.skitracker.data.MapColorMode
import com.snowline.skitracker.data.MapLayerStyle
import com.snowline.skitracker.data.OfflineMapManager
import com.snowline.skitracker.data.ResortOnlineRepository
import com.snowline.skitracker.data.ResortRepository
import com.snowline.skitracker.data.SessionRepository
import com.snowline.skitracker.data.UnitSystem
import com.snowline.skitracker.service.LiveTrackingState
import com.snowline.skitracker.ui.components.DifficultyBadge
import com.snowline.skitracker.ui.components.FullScreenPhotoViewerDialog
import com.snowline.skitracker.ui.components.difficultyColor
import com.snowline.skitracker.ui.theme.AlpineOrange
import com.snowline.skitracker.ui.theme.LiftAmber
import com.snowline.skitracker.ui.theme.SuccessMint
import com.snowline.skitracker.util.Formatters
import com.snowline.skitracker.util.localizedCountry
import com.snowline.skitracker.util.localizedLiftType
import com.snowline.skitracker.util.localizedPisteDifficulty
import com.snowline.skitracker.util.localizedResortDisplayName
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.tan

private const val SRC_OSM_PISTES = "snowline-osm-pistes"
private const val SRC_OSM_LIFTS = "snowline-osm-lifts"
private const val SRC_OSM_SELECTED = "snowline-osm-selected"
private const val SRC_RUNS_DIM = "snowline-runs-dim"
private const val SRC_RUNS = "snowline-runs"
private const val SRC_LIFTS = "snowline-lifts"
private const val SRC_MARKERS = "snowline-markers"
private const val SRC_PHOTO_PINS = "snowline-photo-pins"
private const val SRC_INSPECT_PIN = "snowline-inspect-pin"
private const val SRC_PISTES_OVERLAY = "opensnowmap-pistes"
private const val LAYER_OSM_PISTES_CASING = "snowline-osm-pistes-casing"
private const val LAYER_OSM_PISTES = "snowline-osm-pistes-layer"
private const val LAYER_OSM_PISTES_LABELS = "snowline-osm-pistes-labels"
private const val LAYER_OSM_LIFTS = "snowline-osm-lifts-layer"
private const val LAYER_OSM_LIFTS_LABELS = "snowline-osm-lifts-labels"
private const val LAYER_OSM_SELECTED = "snowline-osm-selected-layer"
private const val LAYER_RUNS_DIM = "snowline-runs-dim-layer"
private const val LAYER_RUNS = "snowline-runs-layer"
private const val LAYER_LIFTS = "snowline-lifts-layer"
private const val LAYER_MARKERS = "snowline-markers-layer"
private const val LAYER_PHOTO_PINS = "snowline-photo-pins-layer"
private const val LAYER_INSPECT_PIN = "snowline-inspect-pin-layer"
private const val LAYER_PISTES_OVERLAY = "opensnowmap-pistes-layer"
private const val LAYER_OPENSNOWMAP_RASTER = "opensnowmap-layer"

private sealed class MapSelection {
    data class Piste(
        val feature: PisteFeature,
        val lengthM: Double,
        val skiedCount: Int,
        val tapLat: Double,
        val tapLon: Double
    ) : MapSelection()

    data class Lift(
        val feature: LiftFeature,
        val lengthM: Double,
        val riddenCount: Int,
        val tapLat: Double,
        val tapLon: Double
    ) : MapSelection()

    data class GpsPoint(
        val point: TrackPoint,
        val pisteName: String?,
        val difficulty: PisteDifficulty,
        val isLift: Boolean
    ) : MapSelection()
}

/**
 * Interactive Ski Map supporting online **MapLibre Native** tile styles with worldwide
 * **OpenSnowMap pistes & lifts** overlay (Topo, Satellite, Vector) plus offline cached regions
 * (`asset://topo_pistes_style.json`) and an Offline Vector fallback.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    liveState: LiveTrackingState,
    sessions: List<SkiSession>,
    selectedSessionId: String?,
    sessionRepository: SessionRepository,
    resortRepository: ResortRepository,
    mapLayerStyle: MapLayerStyle,
    colorMode: MapColorMode,
    is3dEnabled: Boolean,
    onMapLayerStyleChange: (MapLayerStyle) -> Unit,
    onColorModeChange: (MapColorMode) -> Unit,
    onToggle3d: () -> Unit,
    modifier: Modifier = Modifier,
    unitSystem: UnitSystem = UnitSystem.METRIC,
    focusSegmentId: String? = null,
    focusResort: Resort? = null,
    offlineMapManager: OfflineMapManager? = null,
    onlineRepository: ResortOnlineRepository? = null,
    onSelectSession: ((String?) -> Unit)? = null,
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var savedSession by remember { mutableStateOf<SkiSession?>(null) }
    var savedPoints by remember { mutableStateOf<List<TrackPoint>>(emptyList()) }
    var savedSegments by remember { mutableStateOf<List<TrackSegment>>(emptyList()) }
    var savedPhotos by remember { mutableStateOf<List<SessionPhoto>>(emptyList()) }
    var savedPack by remember { mutableStateOf<ResortPack?>(null) }
    var showSessionPicker by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf<MapSelection?>(null) }
    var viewingPhoto by remember { mutableStateOf<SessionPhoto?>(null) }

    val offlineRegions = offlineMapManager?.regions?.collectAsState()?.value.orEmpty()
    LaunchedEffect(offlineMapManager) {
        offlineMapManager?.refreshRegions()
    }

    val isResortPreview = focusResort != null
    val showLive = !isResortPreview && liveState.isTracking && liveState.liveTrackPoints.size >= 2 && selectedSessionId == null

    val targetSavedId = if (isResortPreview) null else (selectedSessionId ?: sessions.firstOrNull()?.id)
    LaunchedEffect(targetSavedId, showLive, focusResort?.id, liveState.lastPhotoFeedbackMs) {
        selection = null
        if (focusResort != null) {
            savedSession = null
            savedPoints = emptyList()
            savedSegments = emptyList()
            savedPhotos = emptyList()
            val localPack = resortRepository.getResortPack(focusResort.id)
            savedPack = localPack
            if (onlineRepository != null) {
                val livePack = resortRepository.getOrFetchResortPack(focusResort, emptyList(), onlineRepository)
                if (livePack != null) savedPack = livePack
            }
            return@LaunchedEffect
        }
        if (showLive) {
            val liveSid = liveState.currentSession?.id
            savedPhotos = if (!liveSid.isNullOrBlank()) sessionRepository.getPhotos(liveSid) else emptyList()
            return@LaunchedEffect
        }
        if (targetSavedId == null) {
            savedSession = null
            savedPoints = emptyList()
            savedSegments = emptyList()
            savedPhotos = emptyList()
            savedPack = null
            return@LaunchedEffect
        }
        val s = sessionRepository.getSessionById(targetSavedId)
        val pts = sessionRepository.getTrackPoints(targetSavedId)
        savedSession = s
        savedPoints = pts
        savedSegments = sessionRepository.getSegments(targetSavedId)
        savedPhotos = sessionRepository.getPhotos(targetSavedId)
        savedPack = resortRepository.getResortPack(s?.resortId)
        if (onlineRepository != null) {
            val resort = s?.resortId?.let { resortRepository.ensureLoaded().getById(it) }
            val livePack = resortRepository.getOrFetchResortPack(resort, pts, onlineRepository)
            if (livePack != null) savedPack = livePack
        }
    }

    val points = if (isResortPreview) emptyList() else if (showLive) liveState.liveTrackPoints else savedPoints
    val activeSegments = if (isResortPreview) emptyList() else if (showLive) liveState.liveSegments else savedSegments
    val pack = if (showLive) liveState.activeResortPack else savedPack
    val focusedSegment = remember(focusSegmentId, savedSegments) {
        if (focusSegmentId.isNullOrBlank()) null
        else savedSegments.firstOrNull { it.id == focusSegmentId }
    }
    val focusedPoints = remember(points, focusedSegment) {
        if (focusedSegment == null) emptyList()
        else points.filter { it.timestampMs in focusedSegment.startTimeMs..focusedSegment.endTimeMs }
    }

    viewingPhoto?.let { photo ->
        FullScreenPhotoViewerDialog(
            photo = photo,
            unitSystem = unitSystem,
            onDismiss = { viewingPhoto = null }
        )
    }

    val rawTitleLabel = when {
        focusResort != null -> focusResort.name
        showLive -> liveState.currentResortMatch?.displayName
            ?: liveState.currentSession?.displayResortTitle
            ?: stringResource(R.string.map_live_track)
        savedSession != null -> savedSession!!.displayResortTitle
        liveState.currentResortMatch != null -> liveState.currentResortMatch.displayName
        else -> "Val Thorens · Les 3 Vallées"
    }
    val titleLabel = localizedResortDisplayName(rawTitleLabel)

    val focusResortCountry = focusResort?.let { localizedCountry(it.country) }
    val subtitleLabel = when {
        focusResort != null -> buildString {
            if (!focusResort.parentArea.isNullOrBlank()) append("${focusResort.parentArea} · ")
            if (focusResort.region.isNotBlank()) append("${focusResort.region}, ")
            append(focusResortCountry)
        }
        focusedSegment != null -> {
            val label = focusedSegment.matchedName ?: if (focusedSegment.type == SegmentType.SKI_RUN) {
                stringResource(R.string.detail_run_label, focusedSegment.index)
            } else {
                stringResource(R.string.detail_lift_label, focusedSegment.index)
            }
            stringResource(R.string.map_focused_header, label, Formatters.formatDuration(focusedSegment.durationSec))
        }
        savedSession != null -> Formatters.formatDate(savedSession!!.startTimeMs)
        else -> null
    }

    val activeOfflineState = focusResort?.let { offlineRegions[it.id] }
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val density = LocalDensity.current.density

    if (showSessionPicker && onSelectSession != null) {
        ModalBottomSheet(onDismissRequest = { showSessionPicker = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    stringResource(R.string.map_picker_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (liveState.isTracking) {
                        item(key = "live") {
                            SessionPickerRow(
                                title = liveState.currentSession?.displayResortTitle ?: stringResource(R.string.map_live_track),
                                subtitle = stringResource(R.string.map_recording_now, liveState.liveTrackPoints.size),
                                badge = stringResource(R.string.map_badge_live),
                                isSelected = selectedSessionId == null,
                                onClick = {
                                    showSessionPicker = false
                                    onSelectSession(null)
                                }
                            )
                        }
                    }
                    items(sessions, key = { it.id }) { s ->
                        val isSel = (selectedSessionId == s.id) || (selectedSessionId == null && !liveState.isTracking && s.id == sessions.firstOrNull()?.id)
                        SessionPickerRow(
                            title = s.displayResortTitle,
                            subtitle = stringResource(
                                R.string.map_picker_session_sub,
                                Formatters.formatDate(s.startTimeMs),
                                Formatters.formatVertical(s.totalVerticalDropM, unitSystem),
                                s.runCount
                            ),
                            badge = if (s.isActive) stringResource(R.string.map_badge_live) else null,
                            isSelected = isSel,
                            onClick = {
                                showSessionPicker = false
                                onSelectSession(s.id)
                            }
                        )
                    }
                }
            }
        }
    }

    val mapBody: @Composable (Modifier) -> Unit = { boxModifier ->
        Box(modifier = boxModifier.background(MaterialTheme.colorScheme.background)) {
            if (mapLayerStyle == MapLayerStyle.OFFLINE) {
                OfflineVectorTrackCanvas(
                    points = points,
                    focusedPoints = focusedPoints,
                    photos = savedPhotos,
                    resortPack = pack,
                    colorMode = colorMode,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                MapLibreOnlineMapView(
                    points = points,
                    focusedPoints = focusedPoints,
                    segments = activeSegments,
                    photos = savedPhotos,
                    focusResort = focusResort,
                    resortPack = pack,
                    mapLayerStyle = mapLayerStyle,
                    colorMode = colorMode,
                    is3dEnabled = is3dEnabled,
                    selection = selection,
                    onSelectionChange = { selection = it },
                    onPhotoClick = { viewingPhoto = it },
                    onMapReady = { mapRef = it },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Top control strip: online layer picker + color mode chips + 3D toggle
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MapLayerStyle.entries.forEach { style ->
                        val styleLabel = when (style) {
                            MapLayerStyle.TOPO_PISTES -> stringResource(R.string.map_layer_topo)
                            MapLayerStyle.SATELLITE_PISTES -> stringResource(R.string.map_layer_satellite)
                            MapLayerStyle.VECTOR_PISTES -> stringResource(R.string.map_layer_vector)
                            MapLayerStyle.OFFLINE -> stringResource(R.string.map_layer_offline)
                        }
                        FilterChip(
                            selected = mapLayerStyle == style,
                            onClick = { onMapLayerStyleChange(style) },
                            leadingIcon = if (mapLayerStyle == style) {
                                { Icon(Icons.Rounded.Layers, null, Modifier.size(15.dp)) }
                            } else null,
                            label = { Text(styleLabel, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = surfaceColor.copy(alpha = 0.90f),
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.95f)
                            )
                        )
                    }
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!isResortPreview) {
                        MapColorMode.entries.forEach { mode ->
                            val modeLabel = when (mode) {
                                MapColorMode.SPEED -> stringResource(R.string.map_color_speed)
                                MapColorMode.ALTITUDE -> stringResource(R.string.map_color_altitude)
                                MapColorMode.SLOPE -> stringResource(R.string.map_color_slope)
                            }
                            FilterChip(
                                selected = colorMode == mode,
                                onClick = { onColorModeChange(mode) },
                                label = { Text(modeLabel, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = surfaceColor.copy(alpha = 0.88f)
                                )
                            )
                        }
                    }
                    if (mapLayerStyle != MapLayerStyle.OFFLINE) {
                        FilterChip(
                            selected = is3dEnabled,
                            onClick = onToggle3d,
                            leadingIcon = { Icon(Icons.Rounded.Terrain, null, Modifier.size(15.dp)) },
                            label = {
                                Text(
                                    if (is3dEnabled) "3D" else "2D",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = surfaceColor.copy(alpha = 0.88f)
                            )
                        )
                    }
                    if (focusResort != null && offlineMapManager != null) {
                        val state = activeOfflineState
                        FilterChip(
                            selected = state?.isComplete == true,
                            onClick = {
                                if (state?.isDownloading != true && state?.isComplete != true) {
                                    offlineMapManager.downloadResort(focusResort)
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (state?.isComplete == true) Icons.Rounded.CloudDone else Icons.Rounded.CloudDownload,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            label = {
                                Text(
                                    when {
                                        state?.isComplete == true -> stringResource(R.string.map_offline_saved)
                                        state?.isDownloading == true -> stringResource(R.string.map_offline_saving, (state.progress * 100).toInt())
                                        else -> stringResource(R.string.map_offline_cache)
                                    },
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = surfaceColor.copy(alpha = 0.90f),
                                selectedContainerColor = SuccessMint.copy(alpha = 0.22f)
                            )
                        )
                    }
                }
            }

            // Recenter / Fit Track FAB (online map modes)
            if (mapLayerStyle != MapLayerStyle.OFFLINE) {
                FloatingActionButton(
                    onClick = {
                        val map = mapRef ?: return@FloatingActionButton
                        val fitPts = if (focusedPoints.size >= 2) focusedPoints else points
                        fitCameraToTrackOrResort(map, fitPts, focusResort, pack, is3dEnabled, density, animate = true)
                    },
                    containerColor = surfaceColor,
                    contentColor = primaryColor,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = if (!isResortPreview && points.size >= 2) 152.dp else 104.dp)
                ) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = stringResource(R.string.map_fit_track))
                }
            }

            // Bottom stack: interactive selection card OR color scale legend + info card
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                selection?.let { sel ->
                    MapSelectionCard(
                        selection = sel,
                        unitSystem = unitSystem,
                        onOpenUrl = { url ->
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
                        },
                        onDismiss = { selection = null }
                    )
                }

                if (selection == null && !isResortPreview && points.size >= 2) {
                    TrackColorLegend(
                        points = if (focusedPoints.size >= 2) focusedPoints else points,
                        colorMode = colorMode,
                        unitSystem = unitSystem,
                        lowColor = primaryColor
                    )
                }

                val canPickSession = onBack == null && onSelectSession != null && sessions.isNotEmpty()
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
                        .let { m -> if (canPickSession) m.clickable { showSessionPicker = true } else m },
                    color = surfaceColor.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = titleLabel,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (canPickSession) {
                                    Icon(
                                        Icons.Rounded.SwapHoriz,
                                        contentDescription = stringResource(R.string.map_switch_day),
                                        tint = primaryColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Text(
                                text = when {
                                    focusResort != null -> "OpenSkiMap · ${focusResort.baseElevationM}–${focusResort.summitElevationM} m"
                                    focusedSegment != null -> stringResource(R.string.map_focused_sub, focusedPoints.size)
                                    showLive -> stringResource(R.string.map_live_sub, points.size)
                                    savedSession != null -> stringResource(
                                        R.string.map_saved_sub,
                                        Formatters.formatDate(savedSession!!.startTimeMs),
                                        points.size,
                                        savedSession!!.runCount
                                    )
                                    mapLayerStyle == MapLayerStyle.OFFLINE -> stringResource(R.string.map_offline_fallback)
                                    else -> stringResource(R.string.map_default_sub)
                                },
                                style = MaterialTheme.typography.bodyMedium.copy(color = mutedColor),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(primaryColor.copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = when {
                                    mapLayerStyle == MapLayerStyle.OFFLINE -> stringResource(R.string.map_badge_offline)
                                    showLive -> stringResource(R.string.map_badge_live)
                                    else -> stringResource(R.string.map_badge_online)
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = primaryColor,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    if (onBack != null) {
        Column(modifier = modifier.fillMaxSize()) {
            Surface(
                color = surfaceColor,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = titleLabel,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        subtitleLabel?.let { sub ->
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.bodySmall.copy(color = mutedColor),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            mapBody(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }
    } else {
        mapBody(modifier.fillMaxSize())
    }
}

@Composable
private fun TrackColorLegend(
    points: List<TrackPoint>,
    colorMode: MapColorMode,
    unitSystem: UnitSystem,
    lowColor: Color
) {
    val (minLabel, maxLabel, gradStart) = remember(points, colorMode, unitSystem, lowColor) {
        when (colorMode) {
            MapColorMode.SPEED -> {
                val maxSpd = points.maxOfOrNull { it.speedMps }?.coerceAtLeast(10f) ?: 10f
                val maxStr = "${Formatters.formatSpeed(maxSpd, unitSystem, 0)} ${Formatters.speedUnit(unitSystem)}"
                Triple("0", maxStr, lowColor)
            }
            MapColorMode.ALTITUDE -> {
                val minAlt = points.minOfOrNull { it.altitudeMslM } ?: 0f
                val maxAlt = points.maxOfOrNull { it.altitudeMslM } ?: 100f
                Triple(
                    Formatters.formatAltitude(minAlt, unitSystem),
                    Formatters.formatAltitude(maxAlt, unitSystem),
                    lowColor
                )
            }
            MapColorMode.SLOPE -> {
                Triple("0°", "38°+", Color(0xFF2ECC71))
            }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val modeTitle = when (colorMode) {
                MapColorMode.SPEED -> stringResource(R.string.map_color_speed)
                MapColorMode.ALTITUDE -> stringResource(R.string.map_color_altitude)
                MapColorMode.SLOPE -> stringResource(R.string.map_color_slope)
            }
            Text(
                text = modeTitle.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold
                )
            )
            Text(minLabel, style = MaterialTheme.typography.labelSmall)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Brush.horizontalGradient(listOf(gradStart, AlpineOrange)))
            )
            Text(maxLabel, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .width(12.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(50))
                    .background(LiftAmber)
            )
            Text(
                stringResource(R.string.map_lift_legend),
                style = MaterialTheme.typography.labelSmall.copy(color = LiftAmber, fontWeight = FontWeight.SemiBold)
            )
        }
    }
}

@Composable
private fun SessionPickerRow(
    title: String,
    subtitle: String,
    badge: String?,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) primaryColor.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) primaryColor else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (badge != null) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = AlpineOrange,
                                fontWeight = FontWeight.Bold
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(AlpineOrange.copy(alpha = 0.16f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isSelected) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = primaryColor)
            }
        }
    }
}

@Composable
private fun MapSelectionCard(
    selection: MapSelection,
    unitSystem: UnitSystem,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, primaryColor.copy(alpha = 0.55f), RoundedCornerShape(20.dp)),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 4.dp
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (selection) {
                is MapSelection.Piste -> {
                    val p = selection.feature
                    val title = p.name.ifBlank { stringResource(R.string.piste_unnamed) }
                    val diffColor = difficultyColor(p.difficulty)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DifficultyBadge(p.difficulty, modifier = Modifier.size(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${stringResource(R.string.map_inspect_piste_type)} · ${localizedPisteDifficulty(p.difficulty)}",
                                style = MaterialTheme.typography.labelSmall.copy(color = diffColor, fontWeight = FontWeight.SemiBold)
                            )
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_dismiss), modifier = Modifier.size(18.dp))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SelectionStat(stringResource(R.string.map_inspect_length), Formatters.formatDistance(selection.lengthM.toFloat(), unitSystem))
                        if (selection.skiedCount > 0) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(SuccessMint.copy(alpha = 0.16f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    stringResource(R.string.map_inspect_skied_count, selection.skiedCount),
                                    style = MaterialTheme.typography.labelSmall.copy(color = SuccessMint, fontWeight = FontWeight.Bold)
                                )
                            }
                        }
                        FilledTonalButton(
                            onClick = {
                                onOpenUrl(
                                    String.format(Locale.US, "https://openskimap.org/#15/%.5f/%.5f", selection.tapLat, selection.tapLon)
                                )
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.map_inspect_open_osm), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                is MapSelection.Lift -> {
                    val l = selection.feature
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = l.name,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    append(localizedLiftType(l.liftType))
                                    if (l.baseElevationM > 0f && l.topElevationM > 0f) {
                                        append(" · ")
                                        append(
                                            stringResource(
                                                R.string.map_inspect_elevation_band,
                                                l.baseElevationM.toInt(),
                                                l.topElevationM.toInt()
                                            )
                                        )
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall.copy(color = LiftAmber, fontWeight = FontWeight.SemiBold)
                            )
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_dismiss), modifier = Modifier.size(18.dp))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SelectionStat(stringResource(R.string.map_inspect_length), Formatters.formatDistance(selection.lengthM.toFloat(), unitSystem))
                        if (selection.riddenCount > 0) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(LiftAmber.copy(alpha = 0.16f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    stringResource(R.string.map_inspect_ridden_count, selection.riddenCount),
                                    style = MaterialTheme.typography.labelSmall.copy(color = LiftAmber, fontWeight = FontWeight.Bold)
                                )
                            }
                        }
                        FilledTonalButton(
                            onClick = {
                                onOpenUrl(
                                    String.format(Locale.US, "https://openskimap.org/#15/%.5f/%.5f", selection.tapLat, selection.tapLon)
                                )
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.map_inspect_open_osm), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                is MapSelection.GpsPoint -> {
                    val pt = selection.point
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!selection.isLift && selection.difficulty != PisteDifficulty.UNKNOWN) {
                            DifficultyBadge(selection.difficulty, modifier = Modifier.size(12.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = selection.pisteName ?: stringResource(R.string.map_inspect_gps_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    selection.isLift -> stringResource(R.string.map_inspect_lift_type)
                                    selection.difficulty != PisteDifficulty.UNKNOWN -> localizedPisteDifficulty(selection.difficulty)
                                    else -> Formatters.formatTime(pt.timestampMs)
                                },
                                style = MaterialTheme.typography.labelSmall.copy(color = mutedColor)
                            )
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_dismiss), modifier = Modifier.size(18.dp))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        SelectionStat(stringResource(R.string.map_inspect_time), Formatters.formatTime(pt.timestampMs))
                        SelectionStat(
                            stringResource(R.string.map_inspect_speed),
                            "${Formatters.formatSpeed(pt.speedMps, unitSystem, 1)} ${Formatters.speedUnit(unitSystem)}",
                            AlpineOrange
                        )
                        SelectionStat(
                            stringResource(R.string.map_inspect_altitude),
                            Formatters.formatAltitude(pt.altitudeMslM, unitSystem),
                            primaryColor
                        )
                        SelectionStat(
                            stringResource(R.string.map_inspect_slope),
                            "${String.format(Locale.US, "%.0f", pt.slopeDeg)}°"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionStat(
    label: String,
    value: String,
    color: Color = MaterialTheme.colorScheme.onSurface
) {
    Column {
        Text(value, style = MaterialTheme.typography.labelLarge.copy(color = color, fontWeight = FontWeight.Bold))
        Text(label, style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
    }
}

@Composable
private fun MapLibreOnlineMapView(
    points: List<TrackPoint>,
    focusedPoints: List<TrackPoint>,
    segments: List<TrackSegment>,
    photos: List<SessionPhoto>,
    focusResort: Resort?,
    resortPack: ResortPack?,
    mapLayerStyle: MapLayerStyle,
    colorMode: MapColorMode,
    is3dEnabled: Boolean,
    selection: MapSelection?,
    onSelectionChange: (MapSelection?) -> Unit,
    onPhotoClick: (SessionPhoto) -> Unit,
    onMapReady: (MapLibreMap) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember {
        val options = MapLibreMapOptions.createFromAttributes(context).textureMode(true)
        MapView(context, options).apply { onCreate(null) }
    }
    var lastAppliedStyle by remember { mutableStateOf<MapLayerStyle?>(null) }
    var lastFittedKey by remember { mutableStateOf<String>("") }
    var clickListenerAttached by remember { mutableStateOf(false) }
    val primaryColor = MaterialTheme.colorScheme.primary

    val curPoints by rememberUpdatedState(points)
    val curFocusedPoints by rememberUpdatedState(focusedPoints)
    val curSegments by rememberUpdatedState(segments)
    val curPhotos by rememberUpdatedState(photos)
    val curPack by rememberUpdatedState(resortPack)
    val curOnSelection by rememberUpdatedState(onSelectionChange)
    val curOnPhotoClick by rememberUpdatedState(onPhotoClick)

    DisposableEffect(lifecycleOwner, mapView) {
        val currentState = lifecycleOwner.lifecycle.currentState
        if (currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStart()
        if (currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    AndroidView(
        factory = { mapView },
        update = { mv ->
            mv.getMapAsync { map ->
                onMapReady(map)
                map.uiSettings.isRotateGesturesEnabled = true
                map.uiSettings.isTiltGesturesEnabled = true
                map.uiSettings.isCompassEnabled = true

                if (!clickListenerAttached) {
                    clickListenerAttached = true
                    map.addOnMapClickListener { latLng ->
                        val zoom = map.cameraPosition.zoom
                        val tolM = (2000.0 / 2.0.pow((zoom - 9.0).coerceAtLeast(0.0))).coerceIn(25.0, 140.0)
                        val lat = latLng.latitude
                        val lon = latLng.longitude

                        // 1. Check Photo Pins first
                        val pinnedPhotos = curPhotos.filter { it.latitude != 0.0 || it.longitude != 0.0 }
                        val nearestPhoto = pinnedPhotos
                            .map { it to GeoMath.haversineMeters(lat, lon, it.latitude, it.longitude) }
                            .minByOrNull { it.second }
                        if (nearestPhoto != null && nearestPhoto.second <= tolM * 1.15) {
                            curOnPhotoClick(nearestPhoto.first)
                            return@addOnMapClickListener true
                        }

                        // 2. Check user GPS track points
                        val track = if (curFocusedPoints.size >= 2) curFocusedPoints else curPoints
                        if (track.isNotEmpty()) {
                            var bestPt: TrackPoint? = null
                            var bestDist = tolM
                            for (pt in track) {
                                val d = GeoMath.haversineMeters(lat, lon, pt.latitude, pt.longitude)
                                if (d < bestDist) {
                                    bestDist = d
                                    bestPt = pt
                                }
                            }
                            if (bestPt != null) {
                                val seg = curSegments.firstOrNull {
                                    bestPt.timestampMs in it.startTimeMs..it.endTimeMs
                                }
                                var pName = seg?.matchedName?.takeIf { !PisteMatcher.isPlaceholderSegmentName(it) }
                                var pDiff = seg?.difficulty ?: PisteDifficulty.UNKNOWN
                                val isLift = seg?.type == SegmentType.LIFT_RIDE || bestPt.state == ActivityState.ON_LIFT
                                if (pName == null && curPack != null) {
                                    val pList = curPack!!.pistes
                                    val lList = curPack!!.lifts
                                    if (isLift) {
                                        pName = lList.minByOrNull { GeoMath.distanceToPolylineMeters(bestPt.latitude, bestPt.longitude, it.geometry) }
                                            ?.takeIf { GeoMath.distanceToPolylineMeters(bestPt.latitude, bestPt.longitude, it.geometry) <= 75.0 }?.name
                                    } else {
                                        val bestP = pList.filter { it.name.isNotBlank() && it.geometry.size >= 2 }
                                            .minByOrNull { GeoMath.distanceToPolylineMeters(bestPt.latitude, bestPt.longitude, it.geometry) }
                                        if (bestP != null && GeoMath.distanceToPolylineMeters(bestPt.latitude, bestPt.longitude, bestP.geometry) <= 75.0) {
                                            pName = bestP.name
                                            if (pDiff == PisteDifficulty.UNKNOWN) pDiff = bestP.difficulty
                                        }
                                    }
                                }
                                curOnSelection(MapSelection.GpsPoint(bestPt, pName, pDiff, isLift))
                                return@addOnMapClickListener true
                            }
                        }

                        // 3. Check OpenSkiMap pistes & lifts
                        val pack = curPack
                        if (pack != null) {
                            val bestPiste = pack.pistes.filter { it.geometry.size >= 2 }
                                .map { it to GeoMath.distanceToPolylineMeters(lat, lon, it.geometry) }
                                .filter { it.second <= tolM }
                                .minWithOrNull(compareBy<Pair<PisteFeature, Double>> { it.second + if (it.first.name.isBlank()) 12.0 else 0.0 })
                            val bestLift = pack.lifts.filter { it.geometry.size >= 2 }
                                .map { it to GeoMath.distanceToPolylineMeters(lat, lon, it.geometry) }
                                .filter { it.second <= tolM }
                                .minByOrNull { it.second }

                            val pickLift = bestLift != null && (bestPiste == null || bestLift.second < bestPiste.second)
                            if (pickLift) {
                                val lift = bestLift!!.first
                                val count = curSegments.count {
                                    it.type == SegmentType.LIFT_RIDE &&
                                        it.matchedName?.equals(lift.name, ignoreCase = true) == true
                                }
                                curOnSelection(
                                    MapSelection.Lift(
                                        feature = lift,
                                        lengthM = PisteMatcher.computePolylineLengthMeters(lift.geometry),
                                        riddenCount = count,
                                        tapLat = lat,
                                        tapLon = lon
                                    )
                                )
                                return@addOnMapClickListener true
                            } else if (bestPiste != null) {
                                val piste = bestPiste.first
                                val key = if (piste.name.isNotBlank()) PisteMatcher.canonicalPisteKey(piste.name) else ""
                                val count = if (key.isEmpty()) 0 else curSegments.count { seg ->
                                    seg.type == SegmentType.SKI_RUN &&
                                        !seg.matchedName.isNullOrBlank() &&
                                        seg.matchedName!!.split(" → ").any {
                                            PisteMatcher.canonicalPisteKey(it.trim()) == key
                                        }
                                }
                                curOnSelection(
                                    MapSelection.Piste(
                                        feature = piste,
                                        lengthM = PisteMatcher.computePolylineLengthMeters(piste.geometry),
                                        skiedCount = count,
                                        tapLat = lat,
                                        tapLon = lon
                                    )
                                )
                                return@addOnMapClickListener true
                            }
                        }

                        curOnSelection(null)
                        false
                    }
                }

                val fitTargetPts = if (focusedPoints.size >= 2) focusedPoints else points
                val newKey = if (focusResort != null) {
                    "resort_${focusResort.id}"
                } else {
                    "${fitTargetPts.firstOrNull()?.timestampMs}_${fitTargetPts.size}_${focusedPoints.size}"
                }

                if (lastAppliedStyle != mapLayerStyle) {
                    lastAppliedStyle = mapLayerStyle
                    val builder = buildStyleBuilder(mapLayerStyle)
                    map.setStyle(builder) { style ->
                        if (mapLayerStyle == MapLayerStyle.VECTOR_PISTES) {
                            addOpenSnowMapOverlay(style)
                        }
                        ensureTrackLayers(style)
                        updateOpenSkiMapLayers(style, resortPack)
                        updateTrackSources(style, points, focusedPoints, colorMode, primaryColor)
                        updatePhotoAndSelectionLayers(style, photos, selection)
                        fitCameraToTrackOrResort(map, fitTargetPts, focusResort, resortPack, is3dEnabled, density, animate = false)
                        lastFittedKey = newKey
                    }
                } else {
                    val style = map.style ?: return@getMapAsync
                    ensureTrackLayers(style)
                    updateOpenSkiMapLayers(style, resortPack)
                    updateTrackSources(style, points, focusedPoints, colorMode, primaryColor)
                    updatePhotoAndSelectionLayers(style, photos, selection)
                    if (newKey != lastFittedKey && (fitTargetPts.size >= 2 || focusResort != null)) {
                        fitCameraToTrackOrResort(map, fitTargetPts, focusResort, resortPack, is3dEnabled, density, animate = true)
                        lastFittedKey = newKey
                    } else if (points.size < 2 && focusResort == null && lastFittedKey.isEmpty() && resortPack != null) {
                        fitCameraToTrackOrResort(map, emptyList(), null, resortPack, is3dEnabled, density, animate = false)
                        lastFittedKey = "pack"
                    }
                }
            }
        },
        modifier = modifier
    )
}

private fun buildStyleBuilder(layerStyle: MapLayerStyle): Style.Builder = when (layerStyle) {
    MapLayerStyle.TOPO_PISTES -> Style.Builder().fromUri(OfflineMapManager.STYLE_ASSET_URI)
    MapLayerStyle.SATELLITE_PISTES -> Style.Builder().fromJson(SATELLITE_PISTES_STYLE_JSON)
    MapLayerStyle.VECTOR_PISTES -> Style.Builder().fromUri("https://tiles.openfreemap.org/styles/liberty")
    MapLayerStyle.OFFLINE -> Style.Builder().fromUri(OfflineMapManager.STYLE_ASSET_URI)
}

private fun addOpenSnowMapOverlay(style: Style) {
    if (style.getSource(SRC_PISTES_OVERLAY) != null) return
    val tileset = TileSet("tileset", "https://tiles.opensnowmap.org/pistes/{z}/{x}/{y}.png").apply {
        minZoom = 6f
        maxZoom = 18f
    }
    style.addSource(RasterSource(SRC_PISTES_OVERLAY, tileset, 256))
    style.addLayer(
        RasterLayer(LAYER_PISTES_OVERLAY, SRC_PISTES_OVERLAY).withProperties(
            PropertyFactory.rasterOpacity(0.9f)
        )
    )
}

private fun ensureTrackLayers(style: Style) {
    if (style.getSource(SRC_OSM_PISTES) == null) {
        style.addSource(GeoJsonSource(SRC_OSM_PISTES))
        style.addLayer(
            LineLayer(LAYER_OSM_PISTES_CASING, SRC_OSM_PISTES).withProperties(
                PropertyFactory.lineColor("#FFFFFF"),
                PropertyFactory.lineWidth(5.5f),
                PropertyFactory.lineOpacity(0.78f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        style.addLayer(
            LineLayer(LAYER_OSM_PISTES, SRC_OSM_PISTES).withProperties(
                PropertyFactory.lineColor(Expression.get("color")),
                PropertyFactory.lineWidth(3.6f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        runCatching {
            style.addLayer(
                SymbolLayer(LAYER_OSM_PISTES_LABELS, SRC_OSM_PISTES)
                    .withProperties(
                        PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
                        PropertyFactory.textField(Expression.get("name")),
                        PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
                        PropertyFactory.textSize(11f),
                        PropertyFactory.textColor("#1A2332"),
                        PropertyFactory.textHaloColor("#FFFFFF"),
                        PropertyFactory.textHaloWidth(1.5f)
                    )
                    .apply { minZoom = 12.5f }
            )
        }
    }
    if (style.getSource(SRC_OSM_LIFTS) == null) {
        style.addSource(GeoJsonSource(SRC_OSM_LIFTS))
        style.addLayer(
            LineLayer(LAYER_OSM_LIFTS, SRC_OSM_LIFTS).withProperties(
                PropertyFactory.lineColor("#475569"),
                PropertyFactory.lineWidth(2.4f),
                PropertyFactory.lineDasharray(arrayOf(2.5f, 1.5f)),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND)
            )
        )
        runCatching {
            style.addLayer(
                SymbolLayer(LAYER_OSM_LIFTS_LABELS, SRC_OSM_LIFTS)
                    .withProperties(
                        PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
                        PropertyFactory.textField(Expression.get("name")),
                        PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
                        PropertyFactory.textSize(10.5f),
                        PropertyFactory.textColor("#334155"),
                        PropertyFactory.textHaloColor("#FFFFFF"),
                        PropertyFactory.textHaloWidth(1.5f)
                    )
                    .apply { minZoom = 13.0f }
            )
        }
    }
    if (style.getSource(SRC_RUNS_DIM) == null) {
        style.addSource(GeoJsonSource(SRC_RUNS_DIM))
        style.addLayer(
            LineLayer(LAYER_RUNS_DIM, SRC_RUNS_DIM).withProperties(
                PropertyFactory.lineColor("#6B7C93"),
                PropertyFactory.lineWidth(3.5f),
                PropertyFactory.lineOpacity(0.45f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getSource(SRC_LIFTS) == null) {
        style.addSource(GeoJsonSource(SRC_LIFTS))
        style.addLayer(
            LineLayer(LAYER_LIFTS, SRC_LIFTS).withProperties(
                PropertyFactory.lineColor("#D9A441"),
                PropertyFactory.lineWidth(3.0f),
                PropertyFactory.lineDasharray(arrayOf(2.0f, 1.5f)),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND)
            )
        )
    }
    if (style.getSource(SRC_RUNS) == null) {
        style.addSource(GeoJsonSource(SRC_RUNS))
        style.addLayer(
            LineLayer(LAYER_RUNS, SRC_RUNS).withProperties(
                PropertyFactory.lineColor(Expression.get("color")),
                PropertyFactory.lineWidth(5.5f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getSource(SRC_OSM_SELECTED) == null) {
        style.addSource(GeoJsonSource(SRC_OSM_SELECTED))
        style.addLayer(
            LineLayer(LAYER_OSM_SELECTED, SRC_OSM_SELECTED).withProperties(
                PropertyFactory.lineColor("#34C77B"),
                PropertyFactory.lineWidth(7.5f),
                PropertyFactory.lineOpacity(0.92f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getSource(SRC_MARKERS) == null) {
        style.addSource(GeoJsonSource(SRC_MARKERS))
        style.addLayer(
            CircleLayer(LAYER_MARKERS, SRC_MARKERS).withProperties(
                PropertyFactory.circleRadius(7.0f),
                PropertyFactory.circleColor(Expression.get("color")),
                PropertyFactory.circleStrokeWidth(2.5f),
                PropertyFactory.circleStrokeColor("#FFFFFF")
            )
        )
    }
    if (style.getSource(SRC_PHOTO_PINS) == null) {
        style.addSource(GeoJsonSource(SRC_PHOTO_PINS))
        style.addLayer(
            CircleLayer(LAYER_PHOTO_PINS, SRC_PHOTO_PINS).withProperties(
                PropertyFactory.circleRadius(8.0f),
                PropertyFactory.circleColor("#E040FB"),
                PropertyFactory.circleStrokeWidth(2.5f),
                PropertyFactory.circleStrokeColor("#FFFFFF")
            )
        )
    }
    if (style.getSource(SRC_INSPECT_PIN) == null) {
        style.addSource(GeoJsonSource(SRC_INSPECT_PIN))
        style.addLayer(
            CircleLayer(LAYER_INSPECT_PIN, SRC_INSPECT_PIN).withProperties(
                PropertyFactory.circleRadius(9.0f),
                PropertyFactory.circleColor("#E5484D"),
                PropertyFactory.circleStrokeWidth(3.0f),
                PropertyFactory.circleStrokeColor("#FFFFFF")
            )
        )
    }
}

private fun updatePhotoAndSelectionLayers(
    style: Style,
    photos: List<SessionPhoto>,
    selection: MapSelection?
) {
    style.getSourceAs<GeoJsonSource>(SRC_PHOTO_PINS)?.let { src ->
        val feats = photos.filter { it.latitude != 0.0 || it.longitude != 0.0 }.map { photo ->
            Feature.fromGeometry(Point.fromLngLat(photo.longitude, photo.latitude)).apply {
                addStringProperty("id", photo.id)
            }
        }
        src.setGeoJson(FeatureCollection.fromFeatures(feats))
    }
    style.getSourceAs<GeoJsonSource>(SRC_OSM_SELECTED)?.let { src ->
        val geom = when (selection) {
            is MapSelection.Piste -> selection.feature.geometry
            is MapSelection.Lift -> selection.feature.geometry
            else -> emptyList()
        }
        val feats = if (geom.size >= 2) {
            listOf(Feature.fromGeometry(LineString.fromLngLats(geom.map { Point.fromLngLat(it.lon, it.lat) })))
        } else emptyList()
        src.setGeoJson(FeatureCollection.fromFeatures(feats))
    }
    style.getSourceAs<GeoJsonSource>(SRC_INSPECT_PIN)?.let { src ->
        val feats = if (selection is MapSelection.GpsPoint) {
            listOf(Feature.fromGeometry(Point.fromLngLat(selection.point.longitude, selection.point.latitude)))
        } else emptyList()
        src.setGeoJson(FeatureCollection.fromFeatures(feats))
    }
}

private fun updateOpenSkiMapLayers(style: Style, pack: ResortPack?) {
    val pistesSrc = style.getSourceAs<GeoJsonSource>(SRC_OSM_PISTES)
    val liftsSrc = style.getSourceAs<GeoJsonSource>(SRC_OSM_LIFTS)
    val hasVectors = pack != null && (pack.pistes.isNotEmpty() || pack.lifts.isNotEmpty())

    if (pistesSrc != null) {
        val features = pack?.pistes?.mapNotNull { piste ->
            if (piste.geometry.size < 2) return@mapNotNull null
            val ls = LineString.fromLngLats(piste.geometry.map { Point.fromLngLat(it.lon, it.lat) })
            Feature.fromGeometry(ls).apply {
                addStringProperty("color", colorToHex(difficultyColor(piste.difficulty)))
                if (piste.name.isNotBlank()) addStringProperty("name", piste.name)
            }
        }.orEmpty()
        pistesSrc.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    if (liftsSrc != null) {
        val features = pack?.lifts?.mapNotNull { lift ->
            if (lift.geometry.size < 2) return@mapNotNull null
            val ls = LineString.fromLngLats(lift.geometry.map { Point.fromLngLat(it.lon, it.lat) })
            Feature.fromGeometry(ls).apply {
                if (lift.name.isNotBlank()) addStringProperty("name", lift.name)
            }
        }.orEmpty()
        liftsSrc.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    // Dim the fallback raster piste tiles whenever crisp OpenSkiMap/OSM vectors are loaded
    val rasterOpacity = if (hasVectors) 0.22f else 0.92f
    (style.getLayer(LAYER_OPENSNOWMAP_RASTER) as? RasterLayer)?.setProperties(
        PropertyFactory.rasterOpacity(rasterOpacity)
    )
    (style.getLayer(LAYER_PISTES_OVERLAY) as? RasterLayer)?.setProperties(
        PropertyFactory.rasterOpacity(rasterOpacity)
    )
}

private fun updateTrackSources(
    style: Style,
    allPoints: List<TrackPoint>,
    focusedPoints: List<TrackPoint>,
    colorMode: MapColorMode,
    lowColor: Color
) {
    val dimSrc = style.getSourceAs<GeoJsonSource>(SRC_RUNS_DIM) ?: return
    val runsSrc = style.getSourceAs<GeoJsonSource>(SRC_RUNS) ?: return
    val liftsSrc = style.getSourceAs<GeoJsonSource>(SRC_LIFTS) ?: return
    val markersSrc = style.getSourceAs<GeoJsonSource>(SRC_MARKERS) ?: return

    if (allPoints.size < 2) {
        dimSrc.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        runsSrc.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        liftsSrc.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        markersSrc.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        return
    }

    val hasFocus = focusedPoints.size >= 2
    val primaryPts = if (hasFocus) focusedPoints else allPoints

    // Dimmed full-day background line when a single run is focused
    if (hasFocus) {
        val stride = (allPoints.size / 250).coerceAtLeast(1)
        val coords = ArrayList<Point>()
        var i = 0
        while (i < allPoints.size) {
            coords.add(Point.fromLngLat(allPoints[i].longitude, allPoints[i].latitude))
            if (i == allPoints.lastIndex) break
            i = (i + stride).coerceAtMost(allPoints.lastIndex)
        }
        dimSrc.setGeoJson(FeatureCollection.fromFeatures(listOf(Feature.fromGeometry(LineString.fromLngLats(coords)))))
    } else {
        dimSrc.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
    }

    val minAlt = primaryPts.minOf { it.altitudeMslM }
    val maxAlt = primaryPts.maxOf { it.altitudeMslM }.coerceAtLeast(minAlt + 1f)
    val maxSpd = primaryPts.maxOf { it.speedMps }.coerceAtLeast(10f)

    val stride = (primaryPts.size / 300).coerceAtLeast(1)
    val runFeatures = ArrayList<Feature>()
    val liftFeatures = ArrayList<Feature>()

    var i = 0
    while (i < primaryPts.lastIndex) {
        val next = (i + stride).coerceAtMost(primaryPts.lastIndex)
        val a = primaryPts[i]
        val b = primaryPts[next]
        val ls = LineString.fromLngLats(
            listOf(
                Point.fromLngLat(a.longitude, a.latitude),
                Point.fromLngLat(b.longitude, b.latitude)
            )
        )
        if (!hasFocus && b.state == ActivityState.ON_LIFT) {
            liftFeatures.add(Feature.fromGeometry(ls))
        } else {
            val c = when (colorMode) {
                MapColorMode.ALTITUDE -> {
                    val t = ((b.altitudeMslM - minAlt) / (maxAlt - minAlt)).coerceIn(0f, 1f)
                    lerp(lowColor, AlpineOrange, t)
                }
                MapColorMode.SLOPE -> {
                    val t = (b.slopeDeg / 38f).coerceIn(0f, 1f)
                    lerp(Color(0xFF2ECC71), AlpineOrange, t)
                }
                MapColorMode.SPEED -> {
                    val t = (b.speedMps / maxSpd).coerceIn(0f, 1f)
                    lerp(lowColor, AlpineOrange, t)
                }
            }
            val feat = Feature.fromGeometry(ls)
            feat.addStringProperty("color", colorToHex(c))
            runFeatures.add(feat)
        }
        i = next
    }

    runsSrc.setGeoJson(FeatureCollection.fromFeatures(runFeatures))
    liftsSrc.setGeoJson(FeatureCollection.fromFeatures(liftFeatures))

    val startPt = Feature.fromGeometry(Point.fromLngLat(primaryPts.first().longitude, primaryPts.first().latitude))
        .apply { addStringProperty("color", "#34C77B") }
    val endPt = Feature.fromGeometry(Point.fromLngLat(primaryPts.last().longitude, primaryPts.last().latitude))
        .apply { addStringProperty("color", "#E5484D") }
    markersSrc.setGeoJson(FeatureCollection.fromFeatures(listOf(startPt, endPt)))
}

private fun computeBoundsCamera(
    minLat: Double,
    maxLat: Double,
    minLon: Double,
    maxLon: Double,
    mapWidthPx: Float,
    mapHeightPx: Float,
    density: Float,
    minZoom: Double = 10.0,
    maxZoom: Double = 16.0
): Triple<Double, Double, Double> {
    val centerLat = ((minLat + maxLat) * 0.5).coerceIn(-85.0, 85.0)
    val centerLon = (minLon + maxLon) * 0.5
    fun mercY(lat: Double): Double = ln(tan(PI / 4.0 + Math.toRadians(lat.coerceIn(-85.0, 85.0)) / 2.0))
    val latFrac = abs(mercY(maxLat) - mercY(minLat)) / (2.0 * PI)
    val lonFrac = abs(maxLon - minLon) / 360.0
    val safeDensity = density.coerceAtLeast(1f)
    val availWdp = (mapWidthPx / safeDensity - 96.0).coerceAtLeast(140.0)
    val availHdp = (mapHeightPx / safeDensity - 260.0).coerceAtLeast(160.0)
    val zLon = if (lonFrac > 1e-7) log2((availWdp / 512.0) / lonFrac) else 15.0
    val zLat = if (latFrac > 1e-7) log2((availHdp / 512.0) / latFrac) else 15.0
    val zoom = minOf(zLon, zLat).coerceIn(minZoom, maxZoom)
    return Triple(centerLat, centerLon, zoom)
}

private fun fitCameraToTrackOrResort(
    map: MapLibreMap,
    points: List<TrackPoint>,
    focusResort: Resort?,
    resortPack: ResortPack?,
    is3dEnabled: Boolean,
    density: Float,
    animate: Boolean
) {
    val mapW = map.width.takeIf { it > 0f } ?: (360f * density)
    val mapH = map.height.takeIf { it > 0f } ?: (640f * density)

    val validPts = points.filter { it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 }
    val (targetLat, targetLon, targetZoom) = when {
        validPts.size >= 2 -> {
            val minLat = validPts.minOf { it.latitude }
            val maxLat = validPts.maxOf { it.latitude }
            val minLon = validPts.minOf { it.longitude }
            val maxLon = validPts.maxOf { it.longitude }
            if (abs(maxLat - minLat) > 0.0004 || abs(maxLon - minLon) > 0.0004) {
                computeBoundsCamera(minLat, maxLat, minLon, maxLon, mapW, mapH, density)
            } else {
                Triple((minLat + maxLat) * 0.5, (minLon + maxLon) * 0.5, 14.8)
            }
        }
        focusResort != null -> {
            val b = focusResort.bbox
            val hasSpan = b.minLat.isFinite() && b.maxLat.isFinite() &&
                b.minLon.isFinite() && b.maxLon.isFinite() &&
                (abs(b.maxLat - b.minLat) > 0.001 || abs(b.maxLon - b.minLon) > 0.001)
            if (hasSpan) {
                computeBoundsCamera(b.minLat, b.maxLat, b.minLon, b.maxLon, mapW, mapH, density, minZoom = 12.0, maxZoom = 14.5)
            } else {
                Triple(focusResort.centroidLat, focusResort.centroidLon, 13.5)
            }
        }
        resortPack != null -> {
            val geo = ArrayList<GeoPoint>()
            resortPack.pistes.forEach { geo.addAll(it.geometry) }
            resortPack.lifts.forEach { geo.addAll(it.geometry) }
            if (geo.size >= 2) {
                computeBoundsCamera(
                    geo.minOf { it.lat },
                    geo.maxOf { it.lat },
                    geo.minOf { it.lon },
                    geo.maxOf { it.lon },
                    mapW,
                    mapH,
                    density
                )
            } else {
                Triple(45.2980, 6.5800, 13.0)
            }
        }
        else -> Triple(45.2980, 6.5800, 13.0)
    }

    val targetPos = CameraPosition.Builder()
        .target(LatLng(targetLat, targetLon))
        .zoom(targetZoom)
        .bearing(0.0)
        .tilt(if (is3dEnabled) 40.0 else 0.0)
        .padding(0.0, 0.0, 0.0, 0.0)
        .build()

    map.cancelTransitions()
    val currentCam = map.cameraPosition
    val currentTarget = currentCam.target
    val distM = if (currentTarget != null) {
        GeoMath.haversineMeters(currentTarget.latitude, currentTarget.longitude, targetLat, targetLon)
    } else {
        Double.POSITIVE_INFINITY
    }

    if (!animate) {
        map.moveCamera(CameraUpdateFactory.newCameraPosition(targetPos))
    } else if (distM > 150_000.0 || currentCam.zoom < 6.0) {
        // Jump across the globe directly above the ski resort first to avoid MapLibre flyTo Mercator drift
        val stagingPos = CameraPosition.Builder(targetPos)
            .zoom(minOf(targetZoom - 2.5, 8.5).coerceAtLeast(3.0))
            .build()
        map.moveCamera(CameraUpdateFactory.newCameraPosition(stagingPos))
        map.easeCamera(CameraUpdateFactory.newCameraPosition(targetPos), 700)
    } else {
        map.easeCamera(CameraUpdateFactory.newCameraPosition(targetPos), 650)
    }
}

private fun colorToHex(color: Color): String {
    val rgb = color.toArgb() and 0xFFFFFF
    return String.format(Locale.US, "#%06X", rgb)
}

private const val SATELLITE_PISTES_STYLE_JSON = """
{
  "version": 8,
  "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
  "sources": {
    "satellite": {
      "type": "raster",
      "tiles": [
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
      ],
      "tileSize": 256,
      "maxzoom": 18,
      "attribution": "Tiles © Esri"
    },
    "opensnowmap": {
      "type": "raster",
      "tiles": [
        "https://tiles.opensnowmap.org/pistes/{z}/{x}/{y}.png"
      ],
      "tileSize": 256,
      "maxzoom": 18,
      "attribution": "© OpenSnowMap.org"
    }
  },
  "layers": [
    {
      "id": "satellite-layer",
      "type": "raster",
      "source": "satellite"
    },
    {
      "id": "opensnowmap-layer",
      "type": "raster",
      "source": "opensnowmap",
      "paint": { "raster-opacity": 0.92 }
    }
  ]
}
"""

@Composable
private fun OfflineVectorTrackCanvas(
    points: List<TrackPoint>,
    focusedPoints: List<TrackPoint>,
    photos: List<SessionPhoto>,
    resortPack: ResortPack?,
    colorMode: MapColorMode,
    modifier: Modifier = Modifier
) {
    val bgColor = MaterialTheme.colorScheme.background
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val lowColor = MaterialTheme.colorScheme.primary
    val markerRing = MaterialTheme.colorScheme.surface

    Canvas(modifier = modifier.background(bgColor)) {
        val gridSpacing = 48.dp.toPx()
        var gx = 0f
        while (gx < size.width) {
            drawLine(gridColor, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
            gx += gridSpacing
        }
        var gy = 0f
        while (gy < size.height) {
            drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
            gy += gridSpacing
        }

        val allGeo = ArrayList<GeoPoint>()
        resortPack?.pistes?.forEach { allGeo.addAll(it.geometry) }
        resortPack?.lifts?.forEach { allGeo.addAll(it.geometry) }
        points.forEach { allGeo.add(GeoPoint(it.latitude, it.longitude)) }
        if (allGeo.size < 2) return@Canvas

        var minLat = Double.POSITIVE_INFINITY
        var maxLat = Double.NEGATIVE_INFINITY
        var minLon = Double.POSITIVE_INFINITY
        var maxLon = Double.NEGATIVE_INFINITY
        for (g in allGeo) {
            if (g.lat < minLat) minLat = g.lat
            if (g.lat > maxLat) maxLat = g.lat
            if (g.lon < minLon) minLon = g.lon
            if (g.lon > maxLon) maxLon = g.lon
        }
        val pad = 56.dp.toPx()
        val latSpan = (maxLat - minLat).coerceAtLeast(0.004)
        val lonSpan = (maxLon - minLon).coerceAtLeast(0.004)
        val drawW = (size.width - pad * 2f).coerceAtLeast(1f)
        val drawH = (size.height - pad * 3.4f).coerceAtLeast(1f)
        val scale = minOf(drawW / lonSpan.toFloat(), drawH / latSpan.toFloat())
        val offsetX = (size.width - lonSpan.toFloat() * scale) / 2f
        val offsetY = (size.height - latSpan.toFloat() * scale) / 2f

        fun toOffset(lat: Double, lon: Double): Offset = Offset(
            x = offsetX + ((lon - minLon).toFloat() * scale),
            y = offsetY + ((maxLat - lat).toFloat() * scale)
        )

        resortPack?.pistes?.forEach { piste ->
            if (piste.geometry.size < 2) return@forEach
            val path = Path()
            piste.geometry.forEachIndexed { i, pt ->
                val o = toOffset(pt.lat, pt.lon)
                if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
            }
            drawPath(
                path = path,
                color = difficultyColor(piste.difficulty).copy(alpha = 0.45f),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        resortPack?.lifts?.forEach { lift ->
            if (lift.geometry.size < 2) return@forEach
            val path = Path()
            lift.geometry.forEachIndexed { i, pt ->
                val o = toOffset(pt.lat, pt.lon)
                if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
            }
            drawPath(
                path = path,
                color = LiftAmber.copy(alpha = 0.65f),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        val hasFocus = focusedPoints.size >= 2
        if (points.size >= 2) {
            val minAlt = points.minOf { it.altitudeMslM }
            val maxAlt = points.maxOf { it.altitudeMslM }.coerceAtLeast(minAlt + 1f)
            val maxSpd = points.maxOf { it.speedMps }.coerceAtLeast(10f)

            for (i in 0 until points.size - 1) {
                val a = points[i]
                val b = points[i + 1]
                val baseColor = when {
                    b.state == ActivityState.ON_LIFT -> LiftAmber.copy(alpha = 0.7f)
                    colorMode == MapColorMode.ALTITUDE -> {
                        val t = ((b.altitudeMslM - minAlt) / (maxAlt - minAlt)).coerceIn(0f, 1f)
                        lerp(lowColor, AlpineOrange, t)
                    }
                    colorMode == MapColorMode.SLOPE -> {
                        val t = (b.slopeDeg / 38f).coerceIn(0f, 1f)
                        lerp(Color(0xFF2ECC71), AlpineOrange, t)
                    }
                    else -> {
                        val t = (b.speedMps / maxSpd).coerceIn(0f, 1f)
                        lerp(lowColor, AlpineOrange, t)
                    }
                }
                val segColor = if (hasFocus) Color(0xFF6B7C93).copy(alpha = 0.35f) else baseColor
                drawLine(
                    color = segColor,
                    start = toOffset(a.latitude, a.longitude),
                    end = toOffset(b.latitude, b.longitude),
                    strokeWidth = if (b.state == ActivityState.ON_LIFT || hasFocus) 2.5.dp.toPx() else 4.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            if (hasFocus) {
                for (i in 0 until focusedPoints.size - 1) {
                    val a = focusedPoints[i]
                    val b = focusedPoints[i + 1]
                    val t = (b.speedMps / maxSpd).coerceIn(0f, 1f)
                    drawLine(
                        color = lerp(lowColor, AlpineOrange, t),
                        start = toOffset(a.latitude, a.longitude),
                        end = toOffset(b.latitude, b.longitude),
                        strokeWidth = 5.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            val endRef = if (hasFocus) focusedPoints.last() else points.last()
            val pos = toOffset(endRef.latitude, endRef.longitude)
            drawCircle(color = AlpineOrange.copy(alpha = 0.3f), radius = 14.dp.toPx(), center = pos)
            drawCircle(color = markerRing, radius = 6.dp.toPx(), center = pos)
            drawCircle(color = AlpineOrange, radius = 4.dp.toPx(), center = pos)
        }

        // Photo pins on offline canvas
        for (photo in photos) {
            if (photo.latitude == 0.0 && photo.longitude == 0.0) continue
            val pPos = toOffset(photo.latitude, photo.longitude)
            drawCircle(color = Color.White, radius = 7.dp.toPx(), center = pPos)
            drawCircle(color = Color(0xFFE040FB), radius = 5.dp.toPx(), center = pPos)
        }
    }
}
