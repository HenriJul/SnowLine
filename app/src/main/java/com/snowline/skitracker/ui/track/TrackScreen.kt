package com.snowline.skitracker.ui.track

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DownhillSkiing
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.ui.res.stringResource
import com.snowline.skitracker.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import com.snowline.skitracker.ui.components.PhotoSourceDialog
import com.snowline.skitracker.util.PhotoStorageHelper
import com.snowline.skitracker.util.localizedResortDisplayName
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.snowline.skitracker.sensors.BatteryOptimizationHelper
import com.snowline.engine.model.ActivityState
import com.snowline.engine.model.SensorHealth
import com.snowline.engine.model.SkiSession
import com.snowline.skitracker.data.ThemeMode
import com.snowline.skitracker.data.UnitSystem
import com.snowline.skitracker.service.LiveTrackingState
import com.snowline.skitracker.ui.components.ActivityStateChip
import com.snowline.skitracker.ui.components.ElevationSparkline
import com.snowline.skitracker.ui.components.StatTile
import com.snowline.skitracker.ui.components.TelemetryBentoCard
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.unit.sp
import com.snowline.skitracker.ui.theme.AlpineOrange
import com.snowline.skitracker.ui.theme.ColdWarningAmber
import com.snowline.skitracker.ui.theme.SnowlineTheme
import com.snowline.skitracker.ui.theme.SuccessMint
import com.snowline.skitracker.util.Formatters
import com.snowline.skitracker.util.localizedPowerProfile
import java.util.Locale

@Composable
fun TrackScreen(
    liveState: LiveTrackingState,
    unitSystem: UnitSystem,
    onStartTracking: () -> Unit,
    onTogglePause: () -> Unit,
    onStopTracking: () -> Unit,
    onAddPhotoUri: (String) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenResorts: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onAcknowledgeFall: () -> Unit,
    orphanedSession: SkiSession? = null,
    onResumeOrphaned: (String) -> Unit = {},
    onFinalizeOrphaned: (String) -> Unit = {},
    todayFinishedSession: SkiSession? = null,
    onResumeTodaySession: (String) -> Unit = {},
    onResumeFromDrive: () -> Unit = {},
    onStopAndTrimDrive: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var menuExpanded by remember { mutableStateOf(false) }
    var showPhotoDialog by remember { mutableStateOf(false) }
    var pendingCameraFile by remember { mutableStateOf<java.io.File?>(null) }
    var showPhotoSavedBanner by remember { mutableStateOf(false) }
    // Lift / post-run hierarchy: Vertical Drop first (not live speed while skiing)
    var heroMode by remember { mutableIntStateOf(0) } // 0=Vert Drop, 1=Max Speed, 2=Altitude, 3=Distance
    var isBatteryUnrestricted by remember {
        mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context))
    }

    LaunchedEffect(liveState.lastPhotoFeedbackMs) {
        if (liveState.lastPhotoFeedbackMs > 0L) {
            showPhotoSavedBanner = true
            delay(2500L)
            showPhotoSavedBanner = false
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isBatteryUnrestricted = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            onStartTracking()
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val persisted = withContext(Dispatchers.IO) {
                    PhotoStorageHelper.copyGalleryUriToInternal(context, uri)
                }
                onAddPhotoUri(persisted ?: uri.toString())
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingCameraFile
        pendingCameraFile = null
        if (success && file != null && file.exists() && file.length() > 0L) {
            onAddPhotoUri(android.net.Uri.fromFile(file).toString())
        } else {
            file?.delete()
        }
    }

    if (showPhotoDialog) {
        PhotoSourceDialog(
            onTakePhoto = {
                val (file, contentUri) = PhotoStorageHelper.createCameraPhotoTarget(context)
                pendingCameraFile = file
                runCatching { cameraLauncher.launch(contentUri) }
            },
            onPickGallery = {
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onDismiss = { showPhotoDialog = false }
        )
    }

    fun requestPermissionsAndStart() {
        val needed = mutableListOf<String>()
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasNotif = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasNotif) needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isEmpty()) onStartTracking() else permissionLauncher.launch(needed.toTypedArray())
    }

    val session = liveState.currentSession
    val resortLabel = when {
        liveState.currentResortMatch != null -> localizedResortDisplayName(liveState.currentResortMatch.displayName)
        session != null -> localizedResortDisplayName(session.displayResortTitle)
        else -> stringResource(R.string.track_auto_detecting)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top Header: Resort Pill + Battery Pill + Menu
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
                    .clickable(onClick = onOpenResorts)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.LocationOn,
                    contentDescription = stringResource(R.string.track_cd_resort),
                    tint = primaryColor,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = resortLabel,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (liveState.isColdBatteryWarning) ColdWarningAmber.copy(alpha = 0.16f)
                        else MaterialTheme.colorScheme.surface
                    )
                    .border(
                        1.dp,
                        if (liveState.isColdBatteryWarning) ColdWarningAmber
                        else MaterialTheme.colorScheme.outlineVariant,
                        RoundedCornerShape(50)
                    )
                    .clickable(onClick = onOpenDiagnostics)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = if (liveState.isColdBatteryWarning) Icons.Rounded.BatteryAlert
                    else Icons.Rounded.BatteryStd,
                    contentDescription = stringResource(R.string.track_cd_battery),
                    tint = if (liveState.isColdBatteryWarning) ColdWarningAmber else SuccessMint,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "${liveState.sensorHealth.batteryPercent}%",
                    style = MaterialTheme.typography.labelMedium
                )
            }

            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.action_more_options))
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                        text = { Text(stringResource(R.string.action_settings)) },
                        onClick = {
                            menuExpanded = false
                            onOpenSettings()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.track_menu_diagnostics)) },
                        onClick = {
                            menuExpanded = false
                            onOpenDiagnostics()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.track_menu_resorts)) },
                        onClick = {
                            menuExpanded = false
                            onOpenResorts()
                        }
                    )
                }
            }
        }

        // Battery Optimization Warning Banner
        AnimatedVisibility(visible = !isBatteryUnrestricted) {
            Surface(
                color = ColdWarningAmber.copy(alpha = 0.16f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ColdWarningAmber, RoundedCornerShape(16.dp))
                    .clickable { BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(context) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BatteryAlert,
                        contentDescription = stringResource(R.string.track_battery_warning_title),
                        tint = ColdWarningAmber,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.track_battery_warning_title),
                            style = MaterialTheme.typography.labelLarge.copy(
                                color = ColdWarningAmber,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        Text(
                            stringResource(R.string.track_battery_warning_body),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    TextButton(
                        onClick = { BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(context) }
                    ) {
                        Text(stringResource(R.string.track_battery_fix), color = ColdWarningAmber, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Fall Alert Banner (opt-in safety feature)
        AnimatedVisibility(visible = liveState.sensorHealth.fallAlertTriggered) {
            Surface(
                color = AlpineOrange.copy(alpha = 0.18f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, AlpineOrange, RoundedCornerShape(16.dp))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.track_fall_title),
                            style = MaterialTheme.typography.titleMedium.copy(color = AlpineOrange)
                        )
                        Text(
                            stringResource(R.string.track_fall_body),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    TextButton(onClick = onAcknowledgeFall) {
                        Text(stringResource(R.string.track_fall_ok), color = AlpineOrange, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Unfinished Ski Day Recovery Banner (after crash or reboot)
        AnimatedVisibility(visible = !liveState.isTracking && orphanedSession != null) {
            orphanedSession?.let { orphan ->
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, primaryColor, RoundedCornerShape(16.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Restore,
                                contentDescription = null,
                                tint = primaryColor
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.track_orphan_title),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    "${localizedResortDisplayName(orphan.displayResortTitle)} · ${Formatters.formatDate(orphan.startTimeMs)}",
                                    style = MaterialTheme.typography.bodyMedium.copy(color = mutedColor)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onResumeOrphaned(orphan.id) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.track_orphan_resume))
                            }
                            FilledTonalButton(
                                onClick = { onFinalizeOrphaned(orphan.id) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.track_orphan_finalize))
                            }
                        }
                    }
                }
            }
        }

        // Same-Day Resume Finished Ski Day Banner
        AnimatedVisibility(visible = !liveState.isTracking && orphanedSession == null && todayFinishedSession != null) {
            todayFinishedSession?.let { today ->
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, primaryColor.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Restore,
                            contentDescription = null,
                            tint = primaryColor
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.track_resume_today_title),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                "${localizedResortDisplayName(today.displayResortTitle)} · ${Formatters.formatVertical(today.totalVerticalDropM, unitSystem)}",
                                style = MaterialTheme.typography.bodySmall.copy(color = mutedColor)
                            )
                        }
                        FilledTonalButton(onClick = { onResumeTodaySession(today.id) }) {
                            Text(stringResource(R.string.track_resume_today_btn))
                        }
                    }
                }
            }
        }

        // Photo Saved Confirmation Banner
        AnimatedVisibility(visible = showPhotoSavedBanner) {
            Surface(
                color = SuccessMint.copy(alpha = 0.16f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SuccessMint.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = null, tint = SuccessMint, modifier = Modifier.size(18.dp))
                    Text(
                        stringResource(R.string.photo_added_banner),
                        style = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.onSurface)
                    )
                }
            }
        }

        // Drive-Home Auto-Pause Banner
        AnimatedVisibility(visible = liveState.isDrivePaused) {
            Surface(
                color = AlpineOrange.copy(alpha = 0.16f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, AlpineOrange, RoundedCornerShape(16.dp))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DirectionsCar,
                            contentDescription = null,
                            tint = AlpineOrange
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.track_drive_title),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    color = AlpineOrange,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                            Text(
                                stringResource(R.string.track_drive_body),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onResumeFromDrive,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.track_drive_resume))
                        }
                        Button(
                            onClick = onStopAndTrimDrive,
                            colors = ButtonDefaults.buttonColors(containerColor = AlpineOrange),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.track_drive_trim))
                        }
                    }
                }
            }
        }

        // Activity State + GNSS Readiness row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            ActivityStateChip(
                state = liveState.activityState,
                isPaused = liveState.isPaused,
                runNumber = (session?.runCount ?: 0) + if (liveState.activityState == ActivityState.SKIING) 1 else 0
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surface)
                    .clickable(onClick = onOpenDiagnostics)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Icon(
                    imageVector = if (liveState.sensorHealth.hasBarometer) Icons.Rounded.Sensors else Icons.Rounded.GpsFixed,
                    contentDescription = stringResource(R.string.track_cd_sensors),
                    tint = if (liveState.sensorHealth.gnssSatellitesUsed >= 4) SuccessMint else primaryColor,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = buildString {
                        if (liveState.sensorHealth.gnssSatellitesUsed > 0) {
                            append(stringResource(R.string.track_sat_count, liveState.sensorHealth.gnssSatellitesUsed))
                        } else {
                            append(stringResource(R.string.track_gps_ready))
                        }
                        if (liveState.sensorHealth.hasBarometer) append(" · BARO")
                    },
                    style = MaterialTheme.typography.labelSmall.copy(color = mutedColor)
                )
            }
        }

        // Hero Day Summary Card (Vertical Drop first — tap to cycle post-run stats)
        val (heroValue, heroUnit, heroLabel, heroSub) = when (heroMode) {
            1 -> HeroDisplay(
                value = Formatters.formatSpeed(session?.maxSpeedMps ?: 0f, unitSystem, 1),
                unit = Formatters.speedUnit(unitSystem),
                label = stringResource(R.string.track_hero_speed_label),
                subtitle = stringResource(
                    R.string.track_hero_speed_sub,
                    Formatters.formatSpeed(session?.avgDownhillSpeedMps ?: 0f, unitSystem, 1),
                    Formatters.speedUnit(unitSystem)
                )
            )
            2 -> HeroDisplay(
                value = if (liveState.currentAltitudeM.isNaN()) "--"
                else String.format(Locale.US, "%,.0f", Formatters.altitudeValue(liveState.currentAltitudeM, unitSystem)),
                unit = Formatters.altitudeUnit(unitSystem) + " " + stringResource(R.string.unit_msl_suffix),
                label = stringResource(R.string.track_hero_alt_label),
                subtitle = stringResource(
                    R.string.track_hero_alt_sub,
                    String.format(Locale.US, "%.0f", liveState.currentSlopeDeg),
                    Formatters.formatAltitude(session?.maxAltitudeM ?: 0f, unitSystem)
                )
            )
            3 -> HeroDisplay(
                value = if (unitSystem == UnitSystem.METRIC) {
                    String.format(Locale.US, "%.1f", (session?.totalDistance3dM ?: 0f) / 1000f)
                } else {
                    String.format(Locale.US, "%.1f", (session?.totalDistance3dM ?: 0f) * 0.000621371f)
                },
                unit = if (unitSystem == UnitSystem.METRIC) "km" else "mi",
                label = stringResource(R.string.track_hero_dist_label),
                subtitle = stringResource(
                    R.string.track_hero_dist_sub,
                    Formatters.formatDuration(session?.skiingDurationSec ?: 0L),
                    Formatters.formatDuration(session?.liftDurationSec ?: 0L)
                )
            )
            else -> HeroDisplay(
                value = String.format(Locale.US, "%,.0f", Formatters.altitudeValue(session?.totalVerticalDropM ?: 0f, unitSystem)),
                unit = Formatters.altitudeUnit(unitSystem),
                label = stringResource(R.string.track_hero_vertical_label),
                subtitle = stringResource(
                    R.string.track_hero_vertical_sub,
                    session?.runCount ?: 0,
                    session?.liftCount ?: 0,
                    Formatters.formatSpeed(liveState.currentSpeedMps, unitSystem, 0),
                    Formatters.speedUnit(unitSystem)
                )
            )
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { heroMode = (heroMode + 1) % 4 },
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = heroLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = mutedColor,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp
                        )
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        repeat(4) { idx ->
                            Box(
                                modifier = Modifier
                                    .size(width = if (idx == heroMode) 16.dp else 5.dp, height = 5.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (idx == heroMode) {
                                            if (heroMode == 1) AlpineOrange else primaryColor
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        }
                                    )
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = heroValue,
                        style = MaterialTheme.typography.displayLarge.copy(
                            color = if (heroMode == 1) AlpineOrange else primaryColor,
                            fontSize = 56.sp,
                            lineHeight = 58.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-2.0).sp,
                            fontFeatureSettings = "tnum"
                        )
                    )
                    Text(
                        text = heroUnit,
                        style = MaterialTheme.typography.titleMedium.copy(
                            color = mutedColor,
                            fontWeight = FontWeight.Medium
                        ),
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f), thickness = 0.5.dp)
                Text(
                    text = heroSub,
                    style = MaterialTheme.typography.bodyMedium.copy(color = mutedColor),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Unified editorial 2×3 telemetry grid
        val distValueStr = if (unitSystem == UnitSystem.METRIC) {
            val d = session?.totalDistance3dM ?: 0f
            if (d >= 1000f) String.format(Locale.US, "%.2f", d / 1000f)
            else String.format(Locale.US, "%.0f", d)
        } else {
            String.format(Locale.US, "%.2f", (session?.totalDistance3dM ?: 0f) * 0.000621371f)
        }
        val distUnitStr = if (unitSystem == UnitSystem.METRIC) {
            if ((session?.totalDistance3dM ?: 0f) >= 1000f) "km" else "m"
        } else "mi"

        TelemetryBentoCard(
            rows = listOf(
                listOf(
                    StatTile(
                        label = stringResource(R.string.metric_max_speed),
                        value = Formatters.formatSpeed(session?.maxSpeedMps ?: 0f, unitSystem, 1),
                        unit = Formatters.speedUnit(unitSystem),
                        subtitle = stringResource(
                            R.string.metric_avg_speed_sub,
                            Formatters.formatSpeed(session?.avgDownhillSpeedMps ?: 0f, unitSystem, 1),
                            Formatters.speedUnit(unitSystem)
                        ),
                        accent = AlpineOrange
                    ),
                    StatTile(
                        label = stringResource(R.string.metric_runs_lifts),
                        value = "${session?.runCount ?: 0} / ${session?.liftCount ?: 0}",
                        subtitle = if ((session?.jumpCount ?: 0) > 0) {
                            stringResource(R.string.metric_jumps_sub, session?.jumpCount ?: 0)
                        } else {
                            stringResource(R.string.metric_auto_detected)
                        }
                    )
                ),
                listOf(
                    StatTile(
                        label = stringResource(R.string.metric_distance_3d),
                        value = distValueStr,
                        unit = distUnitStr
                    ),
                    StatTile(
                        label = stringResource(R.string.metric_altitude_msl),
                        value = if (liveState.currentAltitudeM.isNaN()) "--"
                        else String.format(Locale.US, "%,.0f", Formatters.altitudeValue(liveState.currentAltitudeM, unitSystem)),
                        unit = if (liveState.currentAltitudeM.isNaN()) null else Formatters.altitudeUnit(unitSystem),
                        subtitle = if (liveState.sensorHealth.hasBarometer) {
                            stringResource(R.string.metric_baro_fused)
                        } else {
                            stringResource(R.string.metric_gnss_kalman)
                        }
                    )
                ),
                listOf(
                    StatTile(
                        label = stringResource(R.string.metric_ski_time),
                        value = Formatters.formatDuration(session?.skiingDurationSec ?: 0L),
                        subtitle = localizedPowerProfile(liveState.powerProfileName)
                    ),
                    StatTile(
                        label = stringResource(R.string.metric_max_slope),
                        value = "${String.format(Locale.US, "%.0f", session?.maxSlopeDeg ?: 0f)}°",
                        subtitle = stringResource(
                            R.string.metric_peak_turn_sub,
                            String.format(Locale.US, "%.1f", session?.peakTurnG ?: 1f)
                        )
                    )
                )
            )
        )

        // Live Elevation Sparkline
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        stringResource(R.string.track_elevation_profile),
                        style = MaterialTheme.typography.labelSmall.copy(color = mutedColor)
                    )
                    Text(
                        stringResource(R.string.track_batt_temp, "${liveState.sensorHealth.batteryTempC}"),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = if (liveState.isColdBatteryWarning) ColdWarningAmber else mutedColor
                        )
                    )
                }
                ElevationSparkline(points = liveState.recentElevationPoints)
            }
        }

        Spacer(Modifier.height(4.dp))

        // Glove-friendly 64dp Action Bar
        if (!liveState.isTracking) {
            Button(
                onClick = { requestPermissionsAndStart() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
                shape = RoundedCornerShape(20.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AlpineOrange,
                    contentColor = Color.White
                )
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.track_btn_start), style = MaterialTheme.typography.labelLarge)
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = { showPhotoDialog = true },
                    modifier = Modifier
                        .weight(1f)
                        .height(64.dp),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = stringResource(R.string.track_btn_photo))
                        Text(stringResource(R.string.track_btn_photo), style = MaterialTheme.typography.labelSmall)
                    }
                }
                Button(
                    onClick = onTogglePause,
                    modifier = Modifier
                        .weight(1.6f)
                        .height(64.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (liveState.isPaused) primaryColor else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (liveState.isPaused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Icon(
                        if (liveState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = null,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (liveState.isPaused) stringResource(R.string.track_btn_resume)
                        else stringResource(R.string.track_btn_pause)
                    )
                }
                Button(
                    onClick = onStopTracking,
                    modifier = Modifier
                        .weight(1f)
                        .height(64.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AlpineOrange,
                        contentColor = Color.White
                    )
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.Stop, contentDescription = stringResource(R.string.track_btn_end))
                        Text(stringResource(R.string.track_btn_end), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

private data class HeroDisplay(
    val value: String,
    val unit: String,
    val label: String,
    val subtitle: String
)

private fun previewLiveState() = LiveTrackingState(
    isTracking = true,
    activityState = ActivityState.SKIING,
    currentSpeedMps = 16.2f,
    currentAltitudeM = 2640f,
    currentSlopeDeg = 24f,
    currentSession = SkiSession(
        id = "p1",
        startTimeMs = 0L,
        endTimeMs = 7200_000L,
        isActive = true,
        resortName = "Val Thorens",
        parentArea = "Les 3 Vallées",
        totalVerticalDropM = 4820f,
        totalDistance3dM = 28400f,
        maxSpeedMps = 21.1f,
        avgDownhillSpeedMps = 12.8f,
        runCount = 7,
        liftCount = 8,
        skiingDurationSec = 4120L,
        maxSlopeDeg = 32f,
        peakTurnG = 1.9f
    ),
    recentElevationPoints = listOf(2300f, 2450f, 2600f, 2850f, 2700f, 2500f, 2320f, 2640f),
    sensorHealth = SensorHealth(hasBarometer = true, gnssSatellitesUsed = 14, batteryPercent = 82)
)

@Preview(showBackground = true, backgroundColor = 0xFF0B1219)
@Composable
private fun TrackScreenDarkPreview() {
    SnowlineTheme(themeMode = ThemeMode.DARK) {
        TrackScreen(
            liveState = previewLiveState(),
            unitSystem = UnitSystem.METRIC,
            onStartTracking = {},
            onTogglePause = {},
            onStopTracking = {},
            onAddPhotoUri = {},
            onOpenDiagnostics = {},
            onAcknowledgeFall = {}
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFF3F7FA)
@Composable
private fun TrackScreenLightPreview() {
    SnowlineTheme(themeMode = ThemeMode.LIGHT) {
        TrackScreen(
            liveState = previewLiveState(),
            unitSystem = UnitSystem.METRIC,
            onStartTracking = {},
            onTogglePause = {},
            onStopTracking = {},
            onAddPhotoUri = {},
            onOpenDiagnostics = {},
            onAcknowledgeFall = {}
        )
    }
}
