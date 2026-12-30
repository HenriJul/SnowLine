package com.snowline.skitracker.ui.logbook

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DownhillSkiing
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.ContentScale
import androidx.core.net.toUri
import com.snowline.engine.model.PisteDifficulty
import com.snowline.engine.model.Resort
import com.snowline.engine.model.ResortPack
import com.snowline.engine.resort.PisteMatcher
import com.snowline.skitracker.data.ResortOnlineBundle
import com.snowline.skitracker.data.ResortOnlineRepository
import com.snowline.skitracker.data.ResortRepository
import com.snowline.skitracker.ui.components.CachedNetworkImage
import com.snowline.skitracker.ui.components.DifficultyBreakdownCard
import com.snowline.skitracker.ui.components.FullScreenPhotoViewerDialog
import com.snowline.skitracker.ui.components.LocalPhotoImage
import com.snowline.skitracker.ui.components.PhotoSourceDialog
import com.snowline.skitracker.ui.components.ResortVectorMapPreview
import com.snowline.skitracker.ui.components.TimeBreakdownCard
import com.snowline.skitracker.ui.components.ZoomableImageDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.snowline.engine.export.GpxExporter
import com.snowline.engine.export.KmlExporter
import com.snowline.engine.importer.TrackImportPipeline
import com.snowline.engine.model.SegmentType
import com.snowline.engine.model.SessionPhoto
import com.snowline.engine.model.SkiSession
import com.snowline.engine.model.TrackPoint
import com.snowline.engine.model.TrackSegment
import com.snowline.skitracker.R
import com.snowline.skitracker.data.SessionRepository
import com.snowline.skitracker.data.UnitSystem
import com.snowline.skitracker.service.TrackingStateBus
import com.snowline.skitracker.ui.components.DifficultyBadge
import com.snowline.skitracker.ui.components.StatTile
import com.snowline.skitracker.ui.components.TelemetryBentoCard
import com.snowline.skitracker.ui.theme.AlpineOrange
import com.snowline.skitracker.ui.theme.LiftAmber
import com.snowline.skitracker.util.Formatters
import com.snowline.skitracker.util.PhotoStorageHelper
import com.snowline.skitracker.util.SessionShareCardGenerator
import com.snowline.skitracker.util.localizedActivityType
import com.snowline.skitracker.util.localizedResortDisplayName
import com.snowline.skitracker.util.localizedSnowCondition
import com.snowline.skitracker.util.localizedWeatherTag
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SessionDetailScreen(
    sessionId: String,
    sessionRepository: SessionRepository,
    resortRepository: ResortRepository,
    resortOnlineRepository: ResortOnlineRepository,
    unitSystem: UnitSystem,
    onBack: () -> Unit,
    onViewOnMap: (sessionId: String, focusSegmentId: String?) -> Unit,
    onOpenResort: (Resort) -> Unit,
    modifier: Modifier = Modifier,
    onResumeSession: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val appLang = LocalConfiguration.current.locales[0]?.language ?: Locale.getDefault().language
    val scope = rememberCoroutineScope()
    val liveState by TrackingStateBus.state.collectAsState()

    var session by remember { mutableStateOf<SkiSession?>(null) }
    var segments by remember { mutableStateOf<List<TrackSegment>>(emptyList()) }
    var dbPoints by remember { mutableStateOf<List<TrackPoint>>(emptyList()) }
    var photos by remember { mutableStateOf<List<SessionPhoto>>(emptyList()) }
    var matchedResort by remember { mutableStateOf<Resort?>(null) }
    var resortBundle by remember { mutableStateOf<ResortOnlineBundle?>(null) }
    var resortPack by remember { mutableStateOf<ResortPack?>(null) }
    var isMatchingPistes by remember { mutableStateOf(false) }
    var allResorts by remember { mutableStateOf<List<Resort>>(emptyList()) }
    var zoomMapUrl by remember { mutableStateOf<String?>(null) }
    var scrubIdx by remember { mutableIntStateOf(-1) }
    var showSpeedOverlay by remember(sessionId) { mutableStateOf(false) }
    var focusedSegment by remember { mutableStateOf<TrackSegment?>(null) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showTrimDialog by remember { mutableStateOf(false) }
    var showPhotoSourceDialog by remember { mutableStateOf(false) }
    var viewingPhoto by remember { mutableStateOf<SessionPhoto?>(null) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    var isSharingCard by remember { mutableStateOf(false) }

    fun attachPhoto(uriString: String) {
        val currentSession = session ?: return
        scope.launch {
            val anchorPt = focusedSegment?.let { seg ->
                dbPoints.filter { it.timestampMs in seg.startTimeMs..seg.endTimeMs }.let { list ->
                    if (list.isNotEmpty()) list[list.size / 2] else null
                }
            } ?: dbPoints.let { list -> if (list.isNotEmpty()) list[list.size / 2] else null }

            val photo = SessionPhoto(
                id = UUID.randomUUID().toString(),
                sessionId = currentSession.id,
                timestampMs = anchorPt?.timestampMs ?: System.currentTimeMillis(),
                uri = uriString,
                latitude = anchorPt?.latitude ?: matchedResort?.centroidLat ?: 0.0,
                longitude = anchorPt?.longitude ?: matchedResort?.centroidLon ?: 0.0,
                altitudeM = anchorPt?.altitudeMslM ?: matchedResort?.baseElevationM?.toFloat() ?: 0f,
                runNumber = focusedSegment?.index ?: currentSession.runCount.coerceAtLeast(1)
            )
            sessionRepository.insertPhoto(photo)
            photos = sessionRepository.getPhotos(currentSession.id)
        }
    }

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val persisted = withContext(Dispatchers.IO) {
                    PhotoStorageHelper.copyGalleryUriToInternal(context, uri)
                }
                attachPhoto(persisted ?: uri.toString())
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingCameraFile
        pendingCameraFile = null
        if (success && file != null && file.exists() && file.length() > 0L) {
            attachPhoto(android.net.Uri.fromFile(file).toString())
        } else {
            file?.delete()
        }
    }

    if (showPhotoSourceDialog) {
        PhotoSourceDialog(
            onTakePhoto = {
                val (file, contentUri) = PhotoStorageHelper.createCameraPhotoTarget(context)
                pendingCameraFile = file
                runCatching { cameraLauncher.launch(contentUri) }
            },
            onPickGallery = {
                galleryPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onDismiss = { showPhotoSourceDialog = false }
        )
    }

    viewingPhoto?.let { photo ->
        FullScreenPhotoViewerDialog(
            photo = photo,
            unitSystem = unitSystem,
            onDismiss = { viewingPhoto = null },
            onDelete = {
                viewingPhoto = null
                scope.launch {
                    sessionRepository.deletePhoto(photo.id)
                    PhotoStorageHelper.deleteInternalPhotoIfOwned(context, photo.uri)
                    photos = sessionRepository.getPhotos(sessionId)
                }
            },
            onShowOnMap = {
                viewingPhoto = null
                onViewOnMap(sessionId, null)
            }
        )
    }

    suspend fun runOpenSkiMapMatching(
        currentSegments: List<TrackSegment>,
        currentPoints: List<TrackPoint>,
        targetResort: Resort?,
        forceRefreshPack: Boolean
    ) {
        if (currentSegments.isEmpty() || currentPoints.size < 2) return
        isMatchingPistes = true
        try {
            val pack = resortRepository.getOrFetchResortPack(
                resort = targetResort,
                trackPoints = currentPoints,
                onlineRepository = resortOnlineRepository,
                forceRefresh = forceRefreshPack
            ) ?: return
            resortPack = pack
            val updated = withContext(Dispatchers.Default) {
                currentSegments.mapNotNull { seg ->
                    if (seg.type != SegmentType.SKI_RUN && seg.type != SegmentType.LIFT_RIDE) return@mapNotNull null
                    val shouldMatch = forceRefreshPack ||
                        PisteMatcher.isPlaceholderSegmentName(seg.matchedName) ||
                        (seg.type == SegmentType.SKI_RUN && seg.difficulty == PisteDifficulty.UNKNOWN) ||
                        (seg.type == SegmentType.LIFT_RIDE && seg.liftType == null)
                    if (!shouldMatch) return@mapNotNull null
                    val segPts = currentPoints.filter { it.timestampMs in seg.startTimeMs..seg.endTimeMs }
                    if (segPts.size < 2) return@mapNotNull null
                    val m = PisteMatcher.matchSegment(seg.type, segPts, pack)
                    if (m.matchedName == null &&
                        (seg.type != SegmentType.SKI_RUN || m.difficulty == PisteDifficulty.UNKNOWN) &&
                        (seg.type != SegmentType.LIFT_RIDE || m.liftType == null)
                    ) return@mapNotNull null
                    val next = seg.copy(
                        matchedName = m.matchedName ?: seg.matchedName,
                        difficulty = if (m.difficulty != PisteDifficulty.UNKNOWN) m.difficulty else seg.difficulty,
                        liftType = m.liftType ?: seg.liftType
                    )
                    if (next != seg) next else null
                }
            }
            if (updated.isNotEmpty()) {
                sessionRepository.upsertSegmentsBatch(updated)
                val byId = updated.associateBy { it.id }
                segments = currentSegments.map { byId[it.id] ?: it }
            }
        } finally {
            isMatchingPistes = false
        }
    }

    LaunchedEffect(sessionId, appLang) {
        val loadedSession = sessionRepository.getSessionById(sessionId)
        session = loadedSession
        val loadedSegs = sessionRepository.getSegments(sessionId)
        segments = loadedSegs
        val loadedPts = sessionRepository.getTrackPoints(sessionId)
        dbPoints = loadedPts
        photos = sessionRepository.getPhotos(sessionId)

        val idx = resortRepository.ensureLoaded()
        allResorts = resortRepository.getAllResorts()
        val foundResort = loadedSession?.resortId?.let { idx.getById(it) }
            ?: if (loadedPts.isNotEmpty()) {
                val mid = loadedPts[loadedPts.size / 2]
                idx.findResort(mid.latitude, mid.longitude).resort
            } else null
        matchedResort = foundResort
        if (foundResort != null) {
            resortPack = resortRepository.getResortPack(foundResort.id)
            resortBundle = resortOnlineRepository.fetchResortBundle(foundResort, appLang)
        }
        val needsAutoMatch = loadedSegs.any { seg ->
            (seg.type == SegmentType.SKI_RUN || seg.type == SegmentType.LIFT_RIDE) && (
                PisteMatcher.isPlaceholderSegmentName(seg.matchedName) ||
                    (seg.type == SegmentType.SKI_RUN && seg.difficulty == PisteDifficulty.UNKNOWN) ||
                    (seg.type == SegmentType.LIFT_RIDE && seg.liftType == null)
                )
        }
        if (needsAutoMatch && loadedPts.size >= 2) {
            runOpenSkiMapMatching(loadedSegs, loadedPts, foundResort, forceRefreshPack = false)
        } else if (foundResort != null || loadedPts.size >= 2) {
            val fetched = resortRepository.getOrFetchResortPack(foundResort, loadedPts, resortOnlineRepository)
            if (fetched != null) resortPack = fetched
        }
    }

    zoomMapUrl?.let { mapUrl ->
        ZoomableImageDialog(
            url = mapUrl,
            title = stringResource(
                R.string.resort_official_map_dialog_title,
                matchedResort?.name ?: stringResource(R.string.resort_generic_name)
            ),
            onDismiss = { zoomMapUrl = null }
        )
    }

    val current = session
    // Fall back to live in-memory points if viewing an active session before its first DB flush
    val points = remember(dbPoints, liveState.liveTrackPoints, current?.isActive, sessionId) {
        val isMatchingLive = current?.isActive == true && liveState.currentSession?.id == sessionId
        if (dbPoints.size < 2 && isMatchingLive && liveState.liveTrackPoints.size >= 2) {
            liveState.liveTrackPoints
        } else {
            dbPoints
        }
    }

    val cleanPoints = remember(points, focusedSegment) {
        val base = focusedSegment?.let { seg ->
            points.filter { it.timestampMs in seg.startTimeMs..seg.endTimeMs }
        }?.takeIf { it.size >= 2 } ?: points
        val valid = base.filter { it.altitudeMslM.isFinite() && it.speedMps.isFinite() }
        downsamplePreservingPeaks(valid, maxBuckets = 240)
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.detail_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.detail_delete_body,
                        session?.displayResortTitle?.let { localizedResortDisplayName(it) } ?: ""
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        scope.launch {
                            sessionRepository.deleteSession(sessionId)
                            onBack()
                        }
                    }
                ) {
                    Text(stringResource(R.string.action_delete), color = AlpineOrange, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showEditDialog && current != null) {
        EditSessionDialog(
            session = current,
            allResorts = allResorts,
            onDismiss = { showEditDialog = false },
            onSave = { resortId, resortName, parentArea, country, snow, gear, notes, activityType, weather, rating ->
                showEditDialog = false
                scope.launch {
                    sessionRepository.updateSessionMetadata(
                        sessionId = current.id,
                        resortId = resortId,
                        resortName = resortName,
                        parentArea = parentArea,
                        country = country,
                        snowCondition = snow,
                        gear = gear,
                        notes = notes,
                        activityType = activityType,
                        weather = weather,
                        rating = rating
                    )
                    session = sessionRepository.getSessionById(current.id)
                    val newResort = resortId?.let { id -> allResorts.firstOrNull { it.id == id } }
                    if (newResort != null && newResort.id != matchedResort?.id) {
                        matchedResort = newResort
                        resortBundle = resortOnlineRepository.fetchResortBundle(newResort, appLang)
                    }
                }
            }
        )
    }

    if (showTrimDialog && current != null && points.size >= 4) {
        TrimTrackDialog(
            points = points,
            segments = segments,
            onDismiss = { showTrimDialog = false },
            onApplyTrim = { cutoffMs ->
                showTrimDialog = false
                scope.launch {
                    val trimmed = points.filter { it.timestampMs <= cutoffMs }
                    if (trimmed.size < 2) return@launch
                    val pack = current.resortId?.let { resortRepository.getResortPack(it) }
                    val (recomputed, newSegments) = TrackImportPipeline.recomputeSession(current, trimmed, pack)
                    sessionRepository.replaceSessionTrackAndSegments(recomputed, newSegments, trimmed)
                    session = recomputed
                    segments = newSegments
                    dbPoints = trimmed
                    focusedSegment = null
                    scrubIdx = -1
                }
            }
        )
    }

    val skiDistanceM = remember(current?.descentDistance3dM, segments) {
        val stored = current?.descentDistance3dM ?: 0f
        if (stored > 0f) stored
        else segments.filter { it.type == SegmentType.SKI_RUN }
            .sumOf { it.distance3dM.toDouble() }.toFloat()
    }
    val liftDistanceM = remember(current?.ascentDistance3dM, segments) {
        val stored = current?.ascentDistance3dM ?: 0f
        if (stored > 0f) stored
        else segments.filter { it.type == SegmentType.LIFT_RIDE }
            .sumOf { it.distance3dM.toDouble() }.toFloat()
    }

    fun shareSummaryCard() {
        val s = session ?: return
        if (isSharingCard) return
        isSharingCard = true
        scope.launch {
            runCatching {
                val file = SessionShareCardGenerator.generate(
                    context = context,
                    session = s,
                    points = points,
                    unitSystem = unitSystem,
                    overrideSkiDistanceM = skiDistanceM.takeIf { it > 0f }
                )
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.share_card_chooser)))
            }
            isSharingCard = false
        }
    }

    fun exportFile(extension: String, mimeType: String) {
        val s = session ?: return
        scope.launch {
            val content = withContext(Dispatchers.Default) {
                if (extension == "gpx") GpxExporter.export(s, points)
                else KmlExporter.export(s, segments, points)
            }
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, "snowline_${s.id.take(8)}.$extension")
            withContext(Dispatchers.IO) { file.writeText(content) }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.export_chooser, extension.uppercase())))
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
            }
            Column(
                Modifier
                    .weight(1f)
                    .clickable(enabled = matchedResort != null) {
                        matchedResort?.let(onOpenResort)
                    }
            ) {
                Text(
                    current?.displayResortTitle?.let { localizedResortDisplayName(it) }
                        ?: stringResource(R.string.detail_loading),
                    style = MaterialTheme.typography.titleLarge
                )
                current?.let {
                    Text(
                        Formatters.formatDate(it.startTimeMs) +
                            if (it.isActive) " · LIVE" else "",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = if (it.isActive) AlpineOrange else mutedColor
                        )
                    )
                }
            }
            IconButton(
                onClick = { showEditDialog = true },
                enabled = current != null
            ) {
                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.detail_cd_edit), tint = mutedColor)
            }
            if (points.size >= 4 && current?.isActive == false) {
                IconButton(onClick = { showTrimDialog = true }) {
                    Icon(Icons.Rounded.ContentCut, contentDescription = stringResource(R.string.detail_cd_trim), tint = mutedColor)
                }
            }
            IconButton(
                onClick = { showDeleteDialog = true }
            ) {
                Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.detail_cd_delete), tint = mutedColor)
            }
        }

        // Session Metadata Card (Activity / Weather / Rating / Snow / Gear / Notes)
        if (current != null && (
                !current.snowCondition.isNullOrBlank() ||
                    !current.gear.isNullOrBlank() ||
                    !current.notes.isNullOrBlank() ||
                    !current.activityType.isNullOrBlank() ||
                    !current.weather.isNullOrBlank() ||
                    current.rating != null
                )
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                    .clickable { showEditDialog = true }
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        current.rating?.takeIf { it in 1..5 }?.let { r ->
                            Text(
                                text = "★ $r/5",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = AlpineOrange,
                                    fontWeight = FontWeight.Bold
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(AlpineOrange.copy(alpha = 0.14f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        current.activityType?.takeIf { it.isNotBlank() }?.let { act ->
                            Text(
                                text = localizedActivityType(act),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = primaryColor,
                                    fontWeight = FontWeight.Bold
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(primaryColor.copy(alpha = 0.14f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        current.snowCondition?.takeIf { it.isNotBlank() }?.let { cond ->
                            Text(
                                text = localizedSnowCondition(cond),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = primaryColor,
                                    fontWeight = FontWeight.Bold
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(primaryColor.copy(alpha = 0.14f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        current.weather?.takeIf { it.isNotBlank() }?.let { w ->
                            Text(
                                text = localizedWeatherTag(w),
                                style = MaterialTheme.typography.labelSmall.copy(color = mutedColor),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        current.gear?.takeIf { it.isNotBlank() }?.let { gear ->
                            Text(
                                text = gear,
                                style = MaterialTheme.typography.labelSmall.copy(color = mutedColor),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    current.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                        Text(
                            text = notes,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }

        if (current != null) {
            if (!current.isActive && !liveState.isTracking && onResumeSession != null && Formatters.isSameLocalDay(current.startTimeMs)) {
                FilledTonalButton(
                    onClick = { onResumeSession(current.id) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.detail_resume_today))
                }
            }

            val vertUnit = Formatters.altitudeUnit(unitSystem)
            val distTile = if (skiDistanceM > 0f) {
                val subtitle = when {
                    liftDistanceM > 0f && current.totalDistance3dM > 0f -> stringResource(
                        R.string.detail_dist_lift_total_sub,
                        Formatters.formatDistance(liftDistanceM, unitSystem),
                        Formatters.formatDistance(current.totalDistance3dM, unitSystem)
                    )
                    current.totalDistance3dM > skiDistanceM + 10f -> stringResource(
                        R.string.detail_dist_total_sub,
                        Formatters.formatDistance(current.totalDistance3dM, unitSystem)
                    )
                    else -> null
                }
                val dv = if (unitSystem == UnitSystem.METRIC) {
                    if (skiDistanceM >= 1000f) String.format(Locale.US, "%.2f", skiDistanceM / 1000f)
                    else String.format(Locale.US, "%.0f", skiDistanceM)
                } else {
                    String.format(Locale.US, "%.2f", skiDistanceM * 0.000621371f)
                }
                val du = if (unitSystem == UnitSystem.METRIC) {
                    if (skiDistanceM >= 1000f) "km" else "m"
                } else "mi"
                StatTile(
                    label = stringResource(R.string.metric_ski_distance),
                    value = dv,
                    unit = du,
                    subtitle = subtitle
                )
            } else {
                val td = current.totalDistance3dM
                val dv = if (unitSystem == UnitSystem.METRIC) {
                    if (td >= 1000f) String.format(Locale.US, "%.2f", td / 1000f)
                    else String.format(Locale.US, "%.0f", td)
                } else {
                    String.format(Locale.US, "%.2f", td * 0.000621371f)
                }
                val du = if (unitSystem == UnitSystem.METRIC) {
                    if (td >= 1000f) "km" else "m"
                } else "mi"
                StatTile(
                    label = stringResource(R.string.metric_distance_3d),
                    value = dv,
                    unit = du
                )
            }

            TelemetryBentoCard(
                firstRowLarge = true,
                rows = listOf(
                    listOf(
                        StatTile(
                            label = stringResource(R.string.metric_vertical_drop),
                            value = String.format(Locale.US, "%,.0f", Formatters.altitudeValue(current.totalVerticalDropM, unitSystem)),
                            unit = vertUnit,
                            accent = primaryColor
                        ),
                        StatTile(
                            label = stringResource(R.string.metric_max_speed),
                            value = Formatters.formatSpeed(current.maxSpeedMps, unitSystem),
                            unit = Formatters.speedUnit(unitSystem),
                            accent = AlpineOrange
                        )
                    ),
                    listOf(
                        distTile,
                        StatTile(
                            label = stringResource(R.string.metric_runs_lifts),
                            value = "${current.runCount} / ${current.liftCount}",
                            subtitle = stringResource(
                                R.string.metric_max_slope_sub,
                                String.format(Locale.US, "%.0f", current.maxSlopeDeg)
                            )
                        )
                    )
                )
            )

            // Time Breakdown on Mountain (Skiing / Lifts / Breaks)
            val fallbackSkiSec = remember(segments) {
                segments.filter { it.type == SegmentType.SKI_RUN }.sumOf { it.durationSec }
            }
            val fallbackLiftSec = remember(segments) {
                segments.filter { it.type == SegmentType.LIFT_RIDE }.sumOf { it.durationSec }
            }
            val skiSec = if (current.skiingDurationSec > 0L) current.skiingDurationSec else fallbackSkiSec
            val liftSec = if (current.liftDurationSec > 0L) current.liftDurationSec else fallbackLiftSec
            if (current.totalDurationSec > 0L || skiSec > 0L || liftSec > 0L) {
                TimeBreakdownCard(
                    skiingSec = skiSec,
                    liftSec = liftSec,
                    pausedSec = current.pausedDurationSec,
                    totalSec = current.totalDurationSec
                )
            }

            // Slope Difficulty Breakdown
            DifficultyBreakdownCard(segments = segments)

            // Synchronized interactive elevation chart (speed overlay toggleable)
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(if (showSpeedOverlay) R.string.detail_elev_speed_title else R.string.detail_elev_title),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = mutedColor,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LegendItem(stringResource(R.string.detail_legend_elev), primaryColor)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (showSpeedOverlay) AlpineOrange.copy(alpha = 0.16f)
                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                    )
                                    .clickable { showSpeedOverlay = !showSpeedOverlay }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (showSpeedOverlay) AlpineOrange else mutedColor.copy(alpha = 0.6f))
                                )
                                Text(
                                    text = stringResource(R.string.detail_legend_speed),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = if (showSpeedOverlay) AlpineOrange else mutedColor,
                                        fontWeight = if (showSpeedOverlay) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                )
                            }
                        }
                    }

                    if (focusedSegment != null) {
                        val fs = focusedSegment!!
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = true,
                                onClick = {
                                    focusedSegment = null
                                    scrubIdx = -1
                                },
                                label = {
                                    Text(
                                        stringResource(
                                            R.string.detail_showing_segment,
                                            fs.matchedName ?: if (fs.type == SegmentType.SKI_RUN) {
                                                stringResource(R.string.detail_run_label, fs.index)
                                            } else {
                                                stringResource(R.string.detail_lift_label, fs.index)
                                            }
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }

                    val activeIdx = if (scrubIdx in cleanPoints.indices) scrubIdx else -1
                    val activePt = if (activeIdx >= 0) cleanPoints[activeIdx] else null
                    if (activePt != null) {
                        Text(
                            "${Formatters.formatTime(activePt.timestampMs)}  ·  ${
                                Formatters.formatAltitude(activePt.altitudeMslM, unitSystem)
                            }  ·  ${Formatters.formatSpeed(activePt.speedMps, unitSystem, 1)} ${
                                Formatters.speedUnit(unitSystem)
                            }  ·  ${String.format(Locale.US, "%.0f", activePt.slopeDeg)}°",
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = primaryColor,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                    } else if (cleanPoints.size >= 2) {
                        Text(
                            stringResource(R.string.detail_chart_hint),
                            style = MaterialTheme.typography.labelSmall.copy(color = mutedColor)
                        )
                    }

                    if (cleanPoints.size < 2) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.detail_chart_empty),
                                style = MaterialTheme.typography.bodyMedium.copy(color = mutedColor)
                            )
                        }
                    } else {
                        SynchronizedElevationSpeedChart(
                            points = cleanPoints,
                            unitSystem = unitSystem,
                            selectedIndex = activeIdx,
                            showSpeed = showSpeedOverlay,
                            onScrubIndex = { scrubIdx = it }
                        )
                    }
                }
            }

            // Official Ski Resort Map card (when resort is matched)
            val resort = matchedResort
            if (resort != null) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                stringResource(R.string.detail_official_map_title),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = primaryColor,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                            Text(
                                stringResource(R.string.detail_info_snow_prices),
                                style = MaterialTheme.typography.labelSmall.copy(color = mutedColor),
                                modifier = Modifier.clickable { onOpenResort(resort) }
                            )
                        }
                        val pack = resortPack
                        val mapImg = resortBundle?.officialMapImageUrl
                        if (pack != null && (pack.pistes.isNotEmpty() || pack.lifts.isNotEmpty())) {
                            ResortVectorMapPreview(
                                pack = pack,
                                trackPoints = points,
                                onClick = { onViewOnMap(sessionId, null) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(190.dp)
                            )
                        } else if (!mapImg.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(185.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { zoomMapUrl = mapImg }
                            ) {
                                CachedNetworkImage(
                                    url = mapImg,
                                    contentDescription = stringResource(R.string.resort_official_map_dialog_title, resort.name),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(8.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.Black.copy(alpha = 0.65f))
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Rounded.ZoomIn, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                    Text(stringResource(R.string.detail_zoom), style = MaterialTheme.typography.labelSmall.copy(color = Color.White))
                                }
                            }
                        }
                        val openSkiUrl = resortBundle?.openSkiMapUrl
                            ?: String.format(Locale.US, "https://openskimap.org/#13/%.4f/%.4f", resort.centroidLat, resort.centroidLon)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = {
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, openSkiUrl.toUri())) }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("OpenSkiMap")
                            }
                            FilledTonalButton(
                                onClick = { onOpenResort(resort) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.detail_resort_details))
                            }
                        }
                    }
                }
            }

            // View on Map + Share Card + Export actions
            FilledTonalButton(
                onClick = { onViewOnMap(sessionId, focusedSegment?.id) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Map, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (focusedSegment != null) stringResource(R.string.detail_zoom_focused_map)
                    else stringResource(R.string.detail_view_track_map)
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = ::shareSummaryCard,
                    enabled = !isSharingCard,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Image, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (isSharingCard) "…" else stringResource(R.string.detail_share_card), maxLines = 1)
                }
                FilledTonalButton(
                    onClick = { exportFile("gpx", "application/gpx+xml") },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Share, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("GPX", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = { exportFile("kml", "application/vnd.google-earth.kml+xml") },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Share, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("KML", maxLines = 1)
                }
            }

            // Photo Gallery Card (Take Photo / Choose from Gallery / View / Delete / Show on Map)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.photo_gallery_header, photos.size),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = primaryColor,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        FilledTonalButton(onClick = { showPhotoSourceDialog = true }) {
                            Icon(Icons.Rounded.CameraAlt, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.photo_add_title))
                        }
                    }
                    if (photos.isEmpty()) {
                        Text(
                            stringResource(R.string.photo_gallery_empty),
                            style = MaterialTheme.typography.bodySmall.copy(color = mutedColor)
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            photos.forEach { photo ->
                                Box(
                                    modifier = Modifier
                                        .size(104.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                                        .clickable { viewingPhoto = photo }
                                ) {
                                    LocalPhotoImage(
                                        uriString = photo.uri,
                                        contentDescription = stringResource(
                                            R.string.photo_viewer_run_sub,
                                            photo.runNumber,
                                            Formatters.formatTime(photo.timestampMs),
                                            Formatters.formatAltitude(photo.altitudeM, unitSystem)
                                        ),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(5.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color.Black.copy(alpha = 0.6f))
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = Formatters.formatTime(photo.timestampMs),
                                            style = MaterialTheme.typography.labelSmall.copy(color = Color.White)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // OpenSkiMap Pistes & Lifts Taken summary card
            if (segments.isNotEmpty() && points.size >= 2) {
                val pisteCounts = remember(segments) {
                    val map = LinkedHashMap<String, Pair<PisteDifficulty, Int>>()
                    segments.filter { it.type == SegmentType.SKI_RUN }.forEach { seg ->
                        val raw = seg.matchedName ?: return@forEach
                        if (PisteMatcher.isPlaceholderSegmentName(raw)) return@forEach
                        raw.split(" → ").map { it.trim() }.filter { it.isNotEmpty() }.forEach { part ->
                            val prev = map[part]
                            val diff = if (prev != null && prev.first != PisteDifficulty.UNKNOWN) prev.first else seg.difficulty
                            map[part] = diff to ((prev?.second ?: 0) + 1)
                        }
                    }
                    map.entries.sortedByDescending { it.value.second }
                }
                val liftCounts = remember(segments) {
                    val map = LinkedHashMap<String, Int>()
                    segments.filter { it.type == SegmentType.LIFT_RIDE }.forEach { seg ->
                        val raw = seg.matchedName ?: return@forEach
                        if (PisteMatcher.isPlaceholderSegmentName(raw)) return@forEach
                        map[raw] = (map[raw] ?: 0) + 1
                    }
                    map.entries.sortedByDescending { it.value }
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                stringResource(R.string.detail_pistes_taken_header),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = primaryColor,
                                    fontWeight = FontWeight.Bold
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        runOpenSkiMapMatching(segments, points, matchedResort, forceRefreshPack = true)
                                    }
                                },
                                enabled = !isMatchingPistes
                            ) {
                                if (isMatchingPistes) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.detail_pistes_rematch), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }

                        if (isMatchingPistes && pisteCounts.isEmpty() && liftCounts.isEmpty()) {
                            Text(
                                stringResource(R.string.detail_pistes_matching),
                                style = MaterialTheme.typography.bodySmall.copy(color = mutedColor)
                            )
                        } else if (pisteCounts.isEmpty() && liftCounts.isEmpty()) {
                            Text(
                                stringResource(R.string.detail_pistes_none_yet),
                                style = MaterialTheme.typography.bodySmall.copy(color = mutedColor)
                            )
                            FilledTonalButton(
                                onClick = {
                                    scope.launch {
                                        runOpenSkiMapMatching(segments, points, matchedResort, forceRefreshPack = true)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.detail_pistes_match_btn))
                            }
                        } else {
                            if (pisteCounts.isNotEmpty()) {
                                Text(
                                    stringResource(R.string.detail_pistes_taken_pistes),
                                    style = MaterialTheme.typography.labelSmall.copy(color = mutedColor)
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    pisteCounts.forEach { (name, pair) ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                                                .padding(horizontal = 9.dp, vertical = 4.dp)
                                        ) {
                                            DifficultyBadge(pair.first, modifier = Modifier.size(9.dp))
                                            Text(
                                                text = if (pair.second > 1) "$name ×${pair.second}" else name,
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium)
                                            )
                                        }
                                    }
                                }
                            }
                            if (liftCounts.isNotEmpty()) {
                                Text(
                                    stringResource(R.string.detail_pistes_taken_lifts),
                                    style = MaterialTheme.typography.labelSmall.copy(color = mutedColor)
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    liftCounts.forEach { (name, count) ->
                                        Text(
                                            text = if (count > 1) "$name ×$count" else name,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                color = LiftAmber,
                                                fontWeight = FontWeight.Medium
                                            ),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(LiftAmber.copy(alpha = 0.14f))
                                                .padding(horizontal = 9.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Text(
                stringResource(R.string.detail_runs_header, segments.size),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = mutedColor,
                    fontWeight = FontWeight.Bold
                )
            )
            if (segments.isEmpty()) {
                Text(
                    stringResource(R.string.detail_runs_empty),
                    style = MaterialTheme.typography.bodyMedium.copy(color = mutedColor)
                )
            } else {
                segments.forEach { seg ->
                    val isSelected = focusedSegment?.id == seg.id
                    SegmentRow(
                        seg = seg,
                        unitSystem = unitSystem,
                        isSelected = isSelected,
                        onClick = {
                            focusedSegment = if (isSelected) null else seg
                            scrubIdx = -1
                        },
                        onZoomOnMap = { onViewOnMap(sessionId, seg.id) }
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun LegendItem(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
        )
    }
}

@Composable
private fun SynchronizedElevationSpeedChart(
    points: List<TrackPoint>,
    unitSystem: UnitSystem,
    selectedIndex: Int,
    showSpeed: Boolean,
    onScrubIndex: (Int) -> Unit
) {
    val elevColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val indicatorColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    val minAlt = remember(points) { points.minOf { it.altitudeMslM } }
    val maxAltRaw = remember(points) { points.maxOf { it.altitudeMslM } }
    val altSpan = remember(minAlt, maxAltRaw) { (maxAltRaw - minAlt).coerceAtLeast(10f) }
    val maxSpd = remember(points) { points.maxOf { it.speedMps }.coerceAtLeast(5f) }
    val midAlt = minAlt + altSpan * 0.5f

    Row(modifier = Modifier.fillMaxWidth()) {
        // Left Y-axis: Elevation labels
        Column(
            modifier = Modifier
                .height(156.dp)
                .padding(end = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.End
        ) {
            Text(
                String.format(Locale.US, "%,.0f", Formatters.altitudeValue(minAlt + altSpan, unitSystem)),
                style = MaterialTheme.typography.labelSmall.copy(color = elevColor)
            )
            Text(
                String.format(Locale.US, "%,.0f", Formatters.altitudeValue(midAlt, unitSystem)),
                style = MaterialTheme.typography.labelSmall.copy(color = labelColor)
            )
            Text(
                String.format(Locale.US, "%,.0f%s", Formatters.altitudeValue(minAlt, unitSystem), Formatters.altitudeUnit(unitSystem)),
                style = MaterialTheme.typography.labelSmall.copy(color = labelColor)
            )
        }

        // Main interactive chart canvas
        Column(modifier = Modifier.weight(1f)) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(156.dp)
                    .pointerInput(points) {
                        if (points.size < 2) return@pointerInput
                        detectTapGestures { offset ->
                            val ratio = (offset.x / size.width).coerceIn(0f, 1f)
                            onScrubIndex((ratio * (points.size - 1)).toInt())
                        }
                    }
                    .pointerInput(points) {
                        if (points.size < 2) return@pointerInput
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            val ratio = (change.position.x / size.width).coerceIn(0f, 1f)
                            onScrubIndex((ratio * (points.size - 1)).toInt())
                        }
                    }
            ) {
                val padTop = 8.dp.toPx()
                val padBottom = 8.dp.toPx()
                val plotH = (size.height - padTop - padBottom).coerceAtLeast(1f)
                val stepX = size.width / (points.size - 1).coerceAtLeast(1)

                // Horizontal reference grid lines
                val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                listOf(0f, 0.5f, 1f).forEach { frac ->
                    val y = padTop + plotH * frac
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dash
                    )
                }

                val altPath = Path()
                val fillPath = Path()
                val spdPath = Path()
                points.forEachIndexed { i, p ->
                    val x = i * stepX
                    val altNorm = ((p.altitudeMslM - minAlt) / altSpan).coerceIn(0f, 1f)
                    val spdNorm = (p.speedMps / maxSpd).coerceIn(0f, 1f)
                    val yAlt = padTop + plotH * (1f - altNorm)
                    val ySpd = padTop + plotH * (1f - spdNorm * 0.88f)
                    if (i == 0) {
                        altPath.moveTo(x, yAlt)
                        fillPath.moveTo(x, size.height - padBottom)
                        fillPath.lineTo(x, yAlt)
                        spdPath.moveTo(x, ySpd)
                    } else {
                        altPath.lineTo(x, yAlt)
                        fillPath.lineTo(x, yAlt)
                        spdPath.lineTo(x, ySpd)
                    }
                }
                fillPath.lineTo(size.width, size.height - padBottom)
                fillPath.close()

                drawPath(
                    fillPath,
                    brush = Brush.verticalGradient(
                        listOf(elevColor.copy(alpha = 0.24f), elevColor.copy(alpha = 0.02f))
                    )
                )
                drawPath(
                    altPath,
                    color = elevColor,
                    style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                if (showSpeed) {
                    drawPath(
                        spdPath,
                        color = AlpineOrange,
                        style = Stroke(2.0.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                if (selectedIndex in points.indices) {
                    val p = points[selectedIndex]
                    val sx = selectedIndex * stepX
                    val altNorm = ((p.altitudeMslM - minAlt) / altSpan).coerceIn(0f, 1f)
                    val spdNorm = (p.speedMps / maxSpd).coerceIn(0f, 1f)
                    val syAlt = padTop + plotH * (1f - altNorm)
                    val sySpd = padTop + plotH * (1f - spdNorm * 0.88f)
                    drawLine(
                        color = indicatorColor,
                        start = Offset(sx, 0f),
                        end = Offset(sx, size.height),
                        strokeWidth = 1.5.dp.toPx()
                    )
                    drawCircle(color = elevColor, radius = 5.dp.toPx(), center = Offset(sx, syAlt))
                    if (showSpeed) {
                        drawCircle(color = AlpineOrange, radius = 5.dp.toPx(), center = Offset(sx, sySpd))
                    }
                }
            }

            // Bottom X-axis: Start & End timestamps
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    Formatters.formatTime(points.first().timestampMs),
                    style = MaterialTheme.typography.labelSmall.copy(color = labelColor)
                )
                Text(
                    Formatters.formatTime(points.last().timestampMs),
                    style = MaterialTheme.typography.labelSmall.copy(color = labelColor)
                )
            }
        }

        // Right Y-axis: Max speed label (only shown when speed overlay is enabled)
        if (showSpeed) {
            Column(
                modifier = Modifier
                    .height(156.dp)
                    .padding(start = 6.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    "${Formatters.formatSpeed(maxSpd, unitSystem, 0)}",
                    style = MaterialTheme.typography.labelSmall.copy(color = AlpineOrange)
                )
                Text(
                    Formatters.speedUnit(unitSystem),
                    style = MaterialTheme.typography.labelSmall.copy(color = labelColor)
                )
                Text(
                    "0",
                    style = MaterialTheme.typography.labelSmall.copy(color = labelColor)
                )
            }
        }
    }
}

/** Downsamples large tracks into at most [maxBuckets] samples while preserving peak speeds. */
private fun downsamplePreservingPeaks(points: List<TrackPoint>, maxBuckets: Int): List<TrackPoint> {
    if (points.size <= maxBuckets) return points
    val out = ArrayList<TrackPoint>(maxBuckets + 1)
    val bucketSize = points.size.toDouble() / maxBuckets.toDouble()
    var i = 0
    while (i < maxBuckets) {
        val start = (i * bucketSize).toInt().coerceIn(0, points.lastIndex)
        val end = (((i + 1) * bucketSize).toInt()).coerceIn(start + 1, points.size)
        var peak = points[start]
        for (j in (start + 1) until end) {
            if (points[j].speedMps > peak.speedMps) peak = points[j]
        }
        out.add(peak)
        i++
    }
    if (out.last() !== points.last()) out.add(points.last())
    return out
}

@Composable
private fun SegmentRow(
    seg: TrackSegment,
    unitSystem: UnitSystem,
    isSelected: Boolean,
    onClick: () -> Unit,
    onZoomOnMap: () -> Unit
) {
    val isRun = seg.type == SegmentType.SKI_RUN
    val icon = if (isRun) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward
    val accent = if (isRun) AlpineOrange else LiftAmber
    val primaryColor = MaterialTheme.colorScheme.primary
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) primaryColor.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) primaryColor else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                }
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isRun) DifficultyBadge(seg.difficulty)
                        Text(
                            text = seg.matchedName ?: if (isRun) {
                                stringResource(R.string.detail_run_label, seg.index)
                            } else {
                                stringResource(R.string.detail_lift_label, seg.index)
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium)
                        )
                    }
                    Text(
                        text = "${Formatters.formatTime(seg.startTimeMs)} · ${Formatters.formatDuration(seg.durationSec)} · ${
                            Formatters.formatDistance(seg.distance3dM, unitSystem)
                        }" + if (isRun && seg.maxSlopeDeg > 0f) {
                            stringResource(R.string.detail_segment_max_slope, String.format(Locale.US, "%.0f", seg.maxSlopeDeg))
                        } else "",
                        style = MaterialTheme.typography.bodyMedium.copy(color = mutedColor)
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    val vert = if (isRun) seg.verticalDropM else seg.verticalGainM
                    Text(
                        text = (if (isRun) "-" else "+") + Formatters.formatVertical(vert, unitSystem),
                        style = MaterialTheme.typography.labelLarge.copy(color = accent)
                    )
                    if (isRun) {
                        Text(
                            text = "${Formatters.formatSpeed(seg.maxSpeedMps, unitSystem, 0)} ${Formatters.speedUnit(unitSystem)}",
                            style = MaterialTheme.typography.labelSmall.copy(color = mutedColor)
                        )
                    }
                }
            }
            if (isSelected) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    FilledTonalButton(onClick = onZoomOnMap) {
                        Icon(Icons.Rounded.Map, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.detail_zoom_on_map))
                    }
                }
            }
        }
    }
}

private val SNOW_CONDITIONS = listOf("Powder", "Groomed", "Packed", "Icy", "Spring", "Variable")
private val ACTIVITY_TYPES = listOf("Skiing", "Snowboarding", "Touring")
private val WEATHER_TYPES = listOf("Sunny", "Partly Cloudy", "Cloudy", "Snowing", "Foggy")

@Composable
private fun EditSessionDialog(
    session: SkiSession,
    allResorts: List<Resort>,
    onDismiss: () -> Unit,
    onSave: (
        resortId: String?,
        resortName: String,
        parentArea: String?,
        country: String?,
        snowCondition: String?,
        gear: String?,
        notes: String?,
        activityType: String?,
        weather: String?,
        rating: Int?
    ) -> Unit
) {
    var resortName by remember { mutableStateOf(session.resortName) }
    var pickedResort by remember {
        mutableStateOf(session.resortId?.let { id -> allResorts.firstOrNull { it.id == id } })
    }
    var snowCondition by remember { mutableStateOf(session.snowCondition.orEmpty()) }
    var activityType by remember { mutableStateOf(session.activityType.orEmpty()) }
    var weather by remember { mutableStateOf(session.weather.orEmpty()) }
    var rating by remember { mutableStateOf(session.rating ?: 0) }
    var gear by remember { mutableStateOf(session.gear.orEmpty()) }
    var notes by remember { mutableStateOf(session.notes.orEmpty()) }

    val suggestions = remember(resortName, allResorts) {
        val q = resortName.trim().lowercase()
        if (q.length < 2) emptyList()
        else allResorts.filter { it.name.lowercase().contains(q) }.take(4)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.detail_edit_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = resortName,
                    onValueChange = {
                        resortName = it
                        pickedResort = null
                    },
                    label = { Text(stringResource(R.string.detail_edit_resort)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (suggestions.isNotEmpty() && pickedResort == null) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        suggestions.forEach { r ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    resortName = r.name
                                    pickedResort = r
                                },
                                label = { Text(r.name, maxLines = 1) }
                            )
                        }
                    }
                }
                Text(stringResource(R.string.detail_edit_snow), style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SNOW_CONDITIONS.forEach { cond ->
                        FilterChip(
                            selected = snowCondition == cond,
                            onClick = { snowCondition = if (snowCondition == cond) "" else cond },
                            label = { Text(localizedSnowCondition(cond)) }
                        )
                    }
                }
                Text(stringResource(R.string.detail_edit_activity), style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ACTIVITY_TYPES.forEach { act ->
                        FilterChip(
                            selected = activityType == act,
                            onClick = { activityType = if (activityType == act) "" else act },
                            label = { Text(localizedActivityType(act)) }
                        )
                    }
                }
                Text(stringResource(R.string.detail_edit_weather), style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WEATHER_TYPES.forEach { w ->
                        FilterChip(
                            selected = weather == w,
                            onClick = { weather = if (weather == w) "" else w },
                            label = { Text(localizedWeatherTag(w)) }
                        )
                    }
                }
                Text(stringResource(R.string.detail_edit_rating), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (star in 1..5) {
                        IconButton(
                            onClick = { rating = if (rating == star) 0 else star },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = if (star <= rating) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = "$star",
                                tint = if (star <= rating) AlpineOrange else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = gear,
                    onValueChange = { gear = it },
                    label = { Text(stringResource(R.string.detail_edit_gear)) },
                    placeholder = { Text(stringResource(R.string.detail_edit_gear_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text(stringResource(R.string.detail_edit_notes)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val cleanName = resortName.trim().ifBlank { session.resortName }
                    val r = pickedResort
                    onSave(
                        r?.id ?: if (cleanName == session.resortName) session.resortId else null,
                        cleanName,
                        r?.parentArea ?: if (cleanName == session.resortName) session.parentArea else null,
                        r?.country ?: if (cleanName == session.resortName) session.country else null,
                        snowCondition.trim().ifBlank { null },
                        gear.trim().ifBlank { null },
                        notes.trim().ifBlank { null },
                        activityType.trim().ifBlank { null },
                        weather.trim().ifBlank { null },
                        rating.takeIf { it in 1..5 }
                    )
                }
            ) {
                Text(stringResource(R.string.action_save), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun TrimTrackDialog(
    points: List<TrackPoint>,
    segments: List<TrackSegment>,
    onDismiss: () -> Unit,
    onApplyTrim: (cutoffTimestampMs: Long) -> Unit
) {
    val startMs = points.first().timestampMs
    val endMs = points.last().timestampMs
    val lastRunEndMs = segments.lastOrNull { it.type == SegmentType.SKI_RUN }?.endTimeMs
    var fraction by remember {
        mutableStateOf(
            if (lastRunEndMs != null && endMs > startMs) {
                ((lastRunEndMs - startMs).toFloat() / (endMs - startMs).toFloat()).coerceIn(0.1f, 1f)
            } else 1f
        )
    }

    val cutoffMs = startMs + ((endMs - startMs) * fraction).toLong()
    val keptCount = points.count { it.timestampMs <= cutoffMs }
    val keptSec = ((cutoffMs - startMs) / 1000L).coerceAtLeast(0L)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.detail_trim_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.detail_trim_body),
                    style = MaterialTheme.typography.bodyMedium
                )
                if (lastRunEndMs != null && lastRunEndMs < endMs - 30_000L) {
                    FilledTonalButton(
                        onClick = {
                            fraction = ((lastRunEndMs - startMs).toFloat() / (endMs - startMs).toFloat()).coerceIn(0.05f, 1f)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.detail_trim_snap, Formatters.formatTime(lastRunEndMs)))
                    }
                }
                Text(
                    stringResource(
                        R.string.detail_trim_summary,
                        Formatters.formatTime(cutoffMs),
                        Formatters.formatDuration(keptSec),
                        keptCount
                    ),
                    style = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.primary)
                )
                Slider(
                    value = fraction,
                    onValueChange = { fraction = it.coerceIn(0.05f, 1f) }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onApplyTrim(cutoffMs) },
                enabled = keptCount >= 2 && cutoffMs < endMs
            ) {
                Text(stringResource(R.string.detail_trim_confirm), color = AlpineOrange, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
