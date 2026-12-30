package com.snowline.skitracker.ui

import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.DownhillSkiing
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.snowline.engine.importer.TrackImportPipeline
import com.snowline.engine.model.Resort
import com.snowline.engine.model.SkiSession
import com.snowline.engine.model.TrackSegment
import com.snowline.skitracker.AppContainer
import com.snowline.skitracker.R
import com.snowline.skitracker.service.TrackingForegroundService
import com.snowline.skitracker.service.TrackingStateBus
import com.snowline.skitracker.ui.logbook.LogbookScreen
import com.snowline.skitracker.ui.logbook.SessionDetailScreen
import com.snowline.skitracker.ui.map.MapScreen
import com.snowline.skitracker.ui.resorts.ResortDetailScreen
import com.snowline.skitracker.ui.resorts.ResortExplorerScreen
import com.snowline.skitracker.ui.settings.SettingsScreen
import com.snowline.skitracker.ui.stats.SensorDiagnosticsScreen
import com.snowline.skitracker.ui.theme.AlpineOrange
import com.snowline.skitracker.ui.track.TrackScreen
import com.snowline.skitracker.util.AppLocaleHelper
import com.snowline.skitracker.util.Formatters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

private sealed class Tab(val route: String, @param:StringRes val labelRes: Int, val icon: ImageVector) {
    data object Map : Tab("map", R.string.nav_map, Icons.Rounded.Map)
    data object Log : Tab("log", R.string.nav_logbook, Icons.Rounded.Book)
    data object Track : Tab("track", R.string.nav_track, Icons.Rounded.DownhillSkiing)
    data object Resorts : Tab("resorts", R.string.nav_resorts, Icons.Rounded.Terrain)
    data object Settings : Tab("settings", R.string.nav_settings, Icons.Rounded.Settings)
}

private val TOP_TABS = listOf(Tab.Map, Tab.Log, Tab.Track, Tab.Resorts, Tab.Settings)
private val CENTER_BUTTON_OVERHANG = 16.dp

@Composable
fun SnowlineAppRoot(
    container: AppContainer,
    pendingImportUri: StateFlow<Uri?> = remember { MutableStateFlow(null) },
    onConsumeImportUri: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val liveState by TrackingStateBus.state.collectAsState()
    val sessions by container.sessionRepository.sessions.collectAsState()
    val prefs by container.preferencesStore.state.collectAsState()
    val incomingUri by pendingImportUri.collectAsState()
    var resortCount by remember { mutableStateOf(0) }
    var allSegments by remember { mutableStateOf<List<TrackSegment>>(emptyList()) }
    var selectedMapSessionId by remember { mutableStateOf<String?>(null) }
    var selectedResort by remember { mutableStateOf<Resort?>(null) }
    var orphanedSession by remember { mutableStateOf<SkiSession?>(null) }
    var isImporting by remember { mutableStateOf(false) }
    var importProgress by remember { mutableStateOf<String?>(null) }
    var isExportingBackup by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }
    var importSuccess by remember { mutableStateOf<String?>(null) }

    fun navigateToTab(tab: Tab) {
        if (tab == Tab.Map && currentRoute != Tab.Map.route && liveState.isTracking) {
            selectedMapSessionId = null
        }
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun handleImport(uris: List<Uri>) {
        if (isImporting || uris.isEmpty()) return
        isImporting = true
        importProgress = if (uris.size > 1) {
            context.getString(R.string.logbook_importing_multi, 1, uris.size)
        } else {
            null
        }
        importError = null
        importSuccess = null
        scope.launch {
            val allImported = ArrayList<com.snowline.engine.importer.ImportedSessionResult>()
            var totalSkipped = 0
            var totalBookmarks = 0
            var failedCount = 0
            var firstErrorMessage: String? = null

            uris.forEachIndexed { idx, uri ->
                if (uris.size > 1) {
                    importProgress = context.getString(R.string.logbook_importing_multi, idx + 1, uris.size)
                }
                val result = container.trackImportManager.importFromUri(uri)
                result
                    .onSuccess { summary ->
                        allImported.addAll(summary.imported)
                        totalSkipped += summary.skippedDuplicates
                        totalBookmarks += summary.restoredBookmarks
                    }
                    .onFailure { err ->
                        failedCount++
                        if (firstErrorMessage == null) {
                            firstErrorMessage = err.message ?: context.getString(R.string.import_error_default)
                        }
                    }
            }

            isImporting = false
            importProgress = null

            val newest = allImported.maxByOrNull { it.session.startTimeMs }
            if (newest != null) {
                selectedMapSessionId = newest.session.id
            }

            if (uris.size == 1 && allImported.size == 1 && totalSkipped == 0 && totalBookmarks == 0 && failedCount == 0) {
                navController.navigate("session/${allImported.first().session.id}")
                return@launch
            }

            when {
                allImported.isEmpty() && totalSkipped > 0 -> {
                    importSuccess = buildString {
                        append(context.getString(R.string.import_all_duplicates, totalSkipped))
                        if (totalBookmarks > 0) append(context.getString(R.string.import_bookmarks_restored, totalBookmarks))
                    }
                }
                allImported.isNotEmpty() -> {
                    val resorts = allImported.map { it.session.resortName }.distinct().size
                    importSuccess = buildString {
                        append(context.getString(R.string.import_summary, allImported.size, resorts))
                        if (totalSkipped > 0) append(context.getString(R.string.import_duplicates_skipped, totalSkipped))
                        if (totalBookmarks > 0) append(context.getString(R.string.import_bookmarks_restored, totalBookmarks))
                    }
                }
                totalBookmarks > 0 -> {
                    importSuccess = context.getString(R.string.import_bookmarks_only, totalBookmarks)
                }
            }

            if (failedCount > 0) {
                val msg = firstErrorMessage ?: context.getString(R.string.import_error_default)
                importError = when {
                    uris.size == 1 -> msg
                    allImported.isEmpty() && totalSkipped == 0 && totalBookmarks == 0 ->
                        context.getString(R.string.import_error_multi, failedCount, msg)
                    else ->
                        context.getString(R.string.import_partial_failed, failedCount, msg)
                }
            }

            navController.navigate(Tab.Log.route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
            }
        }
    }

    fun exportFullBackup() {
        if (isExportingBackup) return
        isExportingBackup = true
        scope.launch {
            runCatching {
                val file = container.backupManager.exportFullBackupZip()
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(
                    Intent.createChooser(shareIntent, context.getString(R.string.export_backup_chooser))
                )
            }
            isExportingBackup = false
        }
    }

    LaunchedEffect(Unit) {
        container.sessionRepository.refreshSessions()
        resortCount = container.resortRepository.ensureLoaded().size
        container.offlineMapManager.refreshRegions()
        if (!liveState.isTracking) {
            val active = container.sessionRepository.getActiveSessions()
            for (orphan in active) {
                val pts = container.sessionRepository.getTrackPoints(orphan.id)
                if (pts.size < 2 && orphan.resortName == "Detecting...") {
                    container.sessionRepository.deleteSession(orphan.id)
                } else {
                    orphanedSession = orphan
                    break
                }
            }
        }
    }

    LaunchedEffect(sessions) {
        allSegments = container.sessionRepository.getAllSegments()
    }

    val todayFinishedSession = remember(sessions, liveState.isTracking) {
        if (liveState.isTracking) null
        else sessions.firstOrNull { !it.isActive && Formatters.isSameLocalDay(it.startTimeMs) }
    }

    LaunchedEffect(liveState.isTracking) {
        if (liveState.isTracking) orphanedSession = null
    }

    LaunchedEffect(incomingUri) {
        val uri = incomingUri ?: return@LaunchedEffect
        onConsumeImportUri()
        handleImport(listOf(uri))
    }

    val showBottomBar = TOP_TABS.any { it.route == currentRoute }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showBottomBar) {
                SnowlineBottomBar(
                    currentRoute = currentRoute,
                    isTracking = liveState.isTracking,
                    onSelectTab = ::navigateToTab
                )
            }
        }
    ) { innerPadding ->
        val navModifier = if (showBottomBar) {
            Modifier.padding(
                top = innerPadding.calculateTopPadding(),
                bottom = (innerPadding.calculateBottomPadding() - CENTER_BUTTON_OVERHANG).coerceAtLeast(0.dp)
            )
        } else {
            Modifier.padding(innerPadding)
        }

        NavHost(
            navController = navController,
            startDestination = Tab.Track.route,
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
            modifier = navModifier
        ) {
            composable(Tab.Map.route) {
                MapScreen(
                    liveState = liveState,
                    sessions = sessions,
                    selectedSessionId = selectedMapSessionId,
                    sessionRepository = container.sessionRepository,
                    resortRepository = container.resortRepository,
                    mapLayerStyle = prefs.mapLayerStyle,
                    colorMode = prefs.mapColorMode,
                    is3dEnabled = prefs.map3dPitchEnabled,
                    onMapLayerStyleChange = { style ->
                        container.preferencesStore.update { it.copy(mapLayerStyle = style) }
                    },
                    onColorModeChange = { mode ->
                        container.preferencesStore.update { it.copy(mapColorMode = mode) }
                    },
                    onToggle3d = {
                        container.preferencesStore.update { it.copy(map3dPitchEnabled = !it.map3dPitchEnabled) }
                    },
                    unitSystem = prefs.unitSystem,
                    offlineMapManager = container.offlineMapManager,
                    onlineRepository = container.resortOnlineRepository,
                    onSelectSession = { id -> selectedMapSessionId = id }
                )
            }
            composable(Tab.Log.route) {
                LogbookScreen(
                    sessions = sessions,
                    unitSystem = prefs.unitSystem,
                    isImporting = isImporting,
                    importError = importError,
                    importSuccess = importSuccess,
                    onDismissImportError = { importError = null },
                    onDismissImportSuccess = { importSuccess = null },
                    onImportUris = ::handleImport,
                    onOpenSession = { id -> navController.navigate("session/$id") },
                    importProgress = importProgress,
                    allSegments = allSegments
                )
            }
            composable(Tab.Track.route) {
                TrackScreen(
                    liveState = liveState,
                    unitSystem = prefs.unitSystem,
                    onStartTracking = {
                        selectedMapSessionId = null
                        orphanedSession = null
                        TrackingForegroundService.sendAction(context, TrackingForegroundService.ACTION_START)
                    },
                    onTogglePause = {
                        TrackingForegroundService.sendAction(context, TrackingForegroundService.ACTION_PAUSE_TOGGLE)
                    },
                    onStopTracking = {
                        TrackingForegroundService.sendAction(context, TrackingForegroundService.ACTION_STOP)
                    },
                    onAddPhotoUri = { uri ->
                        TrackingForegroundService.sendAction(
                            context,
                            TrackingForegroundService.ACTION_ADD_PHOTO,
                            photoUri = uri
                        )
                    },
                    onOpenDiagnostics = { navController.navigate("diagnostics") },
                    onOpenResorts = { navigateToTab(Tab.Resorts) },
                    onOpenSettings = { navigateToTab(Tab.Settings) },
                    onAcknowledgeFall = {
                        TrackingForegroundService.sendAction(context, TrackingForegroundService.ACTION_ACK_FALL)
                    },
                    orphanedSession = orphanedSession,
                    onResumeOrphaned = { sid ->
                        orphanedSession = null
                        selectedMapSessionId = null
                        TrackingForegroundService.sendAction(
                            context,
                            TrackingForegroundService.ACTION_RESUME_SESSION,
                            sessionId = sid
                        )
                    },
                    onFinalizeOrphaned = { sid ->
                        orphanedSession = null
                        scope.launch {
                            val base = container.sessionRepository.getSessionById(sid) ?: return@launch
                            val pts = container.sessionRepository.getTrackPoints(sid)
                            val pack = base.resortId?.let { container.resortRepository.getResortPack(it) }
                            val (recomputed, segments) = TrackImportPipeline.recomputeSession(base, pts, pack)
                            container.sessionRepository.replaceSessionTrackAndSegments(recomputed, segments, pts)
                        }
                    },
                    todayFinishedSession = todayFinishedSession,
                    onResumeTodaySession = { sid ->
                        selectedMapSessionId = null
                        TrackingForegroundService.sendAction(
                            context,
                            TrackingForegroundService.ACTION_RESUME_SESSION,
                            sessionId = sid
                        )
                    },
                    onResumeFromDrive = {
                        TrackingForegroundService.sendAction(
                            context,
                            TrackingForegroundService.ACTION_RESUME_FROM_DRIVE
                        )
                    },
                    onStopAndTrimDrive = {
                        TrackingForegroundService.sendAction(
                            context,
                            TrackingForegroundService.ACTION_STOP_AND_TRIM_DRIVE
                        )
                    }
                )
            }
            composable(Tab.Resorts.route) {
                ResortExplorerScreen(
                    sessions = sessions,
                    bookmarkedIds = prefs.bookmarkedResortIds,
                    customBookmarkedResorts = prefs.customBookmarkedResorts,
                    resortRepository = container.resortRepository,
                    onlineRepository = container.resortOnlineRepository,
                    unitSystem = prefs.unitSystem,
                    onToggleBookmark = { resort -> container.preferencesStore.toggleBookmark(resort) },
                    onSelectResort = { resort ->
                        selectedResort = resort
                        navController.navigate("resort_detail")
                    },
                    onBack = null,
                    allSegments = allSegments
                )
            }
            composable(Tab.Settings.route) {
                SettingsScreen(
                    prefs = prefs,
                    sessionCount = sessions.size,
                    isExportingBackup = isExportingBackup,
                    onUpdatePrefs = { transform -> container.preferencesStore.update(transform) },
                    onLanguageChange = { lang ->
                        container.preferencesStore.update { it.copy(appLanguage = lang) }
                        AppLocaleHelper.applyLanguage(context, lang)
                    },
                    onOpenDiagnostics = { navController.navigate("diagnostics") },
                    onExportFullBackup = ::exportFullBackup,
                    onBack = null
                )
            }
            composable("resort_detail") {
                val resort = selectedResort ?: return@composable
                ResortDetailScreen(
                    resort = resort,
                    sessions = sessions,
                    isBookmarked = resort.id in prefs.bookmarkedResortIds,
                    resortRepository = container.resortRepository,
                    onlineRepository = container.resortOnlineRepository,
                    offlineMapManager = container.offlineMapManager,
                    unitSystem = prefs.unitSystem,
                    onToggleBookmark = { container.preferencesStore.toggleBookmark(resort) },
                    onViewOnMap = { r ->
                        selectedResort = r
                        navController.navigate("resort_map")
                    },
                    onBack = { navController.popBackStack() },
                    allSegments = allSegments
                )
            }
            composable("resort_map") {
                val resort = selectedResort ?: return@composable
                MapScreen(
                    liveState = liveState,
                    sessions = sessions,
                    selectedSessionId = null,
                    sessionRepository = container.sessionRepository,
                    resortRepository = container.resortRepository,
                    mapLayerStyle = prefs.mapLayerStyle,
                    colorMode = prefs.mapColorMode,
                    is3dEnabled = prefs.map3dPitchEnabled,
                    onMapLayerStyleChange = { style ->
                        container.preferencesStore.update { it.copy(mapLayerStyle = style) }
                    },
                    onColorModeChange = { mode ->
                        container.preferencesStore.update { it.copy(mapColorMode = mode) }
                    },
                    onToggle3d = {
                        container.preferencesStore.update { it.copy(map3dPitchEnabled = !it.map3dPitchEnabled) }
                    },
                    unitSystem = prefs.unitSystem,
                    focusResort = resort,
                    offlineMapManager = container.offlineMapManager,
                    onlineRepository = container.resortOnlineRepository,
                    onBack = { navController.popBackStack() }
                )
            }
            composable("session/{sessionId}") { entry ->
                val sessionId = entry.arguments?.getString("sessionId") ?: return@composable
                SessionDetailScreen(
                    sessionId = sessionId,
                    sessionRepository = container.sessionRepository,
                    resortRepository = container.resortRepository,
                    resortOnlineRepository = container.resortOnlineRepository,
                    unitSystem = prefs.unitSystem,
                    onBack = { navController.popBackStack() },
                    onViewOnMap = { id, segmentId ->
                        val route = if (segmentId != null) {
                            "session/$id/map?segmentId=${Uri.encode(segmentId)}"
                        } else {
                            "session/$id/map"
                        }
                        navController.navigate(route)
                    },
                    onOpenResort = { resort ->
                        selectedResort = resort
                        navController.navigate("resort_detail")
                    },
                    onResumeSession = { sid ->
                        selectedMapSessionId = null
                        TrackingForegroundService.sendAction(
                            context,
                            TrackingForegroundService.ACTION_RESUME_SESSION,
                            sessionId = sid
                        )
                        navigateToTab(Tab.Track)
                    }
                )
            }
            composable(
                route = "session/{sessionId}/map?segmentId={segmentId}",
                arguments = listOf(
                    navArgument("sessionId") { type = NavType.StringType },
                    navArgument("segmentId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { entry ->
                val sessionId = entry.arguments?.getString("sessionId") ?: return@composable
                val segmentId = entry.arguments?.getString("segmentId")
                MapScreen(
                    liveState = liveState,
                    sessions = sessions,
                    selectedSessionId = sessionId,
                    sessionRepository = container.sessionRepository,
                    resortRepository = container.resortRepository,
                    mapLayerStyle = prefs.mapLayerStyle,
                    colorMode = prefs.mapColorMode,
                    is3dEnabled = prefs.map3dPitchEnabled,
                    onMapLayerStyleChange = { style ->
                        container.preferencesStore.update { it.copy(mapLayerStyle = style) }
                    },
                    onColorModeChange = { mode ->
                        container.preferencesStore.update { it.copy(mapColorMode = mode) }
                    },
                    onToggle3d = {
                        container.preferencesStore.update { it.copy(map3dPitchEnabled = !it.map3dPitchEnabled) }
                    },
                    unitSystem = prefs.unitSystem,
                    focusSegmentId = segmentId,
                    offlineMapManager = container.offlineMapManager,
                    onlineRepository = container.resortOnlineRepository,
                    onBack = { navController.popBackStack() }
                )
            }
            composable("diagnostics") {
                SensorDiagnosticsScreen(
                    liveState = liveState,
                    resortCountIndexed = resortCount,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}

@Composable
private fun SnowlineBottomBar(
    currentRoute: String?,
    isTracking: Boolean,
    onSelectTab: (Tab) -> Unit
) {
    val barColor = MaterialTheme.colorScheme.surface
    val trackSelected = currentRoute == Tab.Track.route
    val trackLabel = stringResource(Tab.Track.labelRes)
    val trackBg = when {
        isTracking -> AlpineOrange
        trackSelected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.88f)
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            color = barColor,
            tonalElevation = 2.dp,
            shadowElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = CENTER_BUTTON_OVERHANG)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    thickness = 0.5.dp
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .height(64.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BottomBarTabItem(
                        tab = Tab.Map,
                        selected = currentRoute == Tab.Map.route,
                        onClick = { onSelectTab(Tab.Map) },
                        modifier = Modifier.weight(1f)
                    )
                    BottomBarTabItem(
                        tab = Tab.Log,
                        selected = currentRoute == Tab.Log.route,
                        onClick = { onSelectTab(Tab.Log) },
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.weight(1.15f))
                    BottomBarTabItem(
                        tab = Tab.Resorts,
                        selected = currentRoute == Tab.Resorts.route,
                        onClick = { onSelectTab(Tab.Resorts) },
                        modifier = Modifier.weight(1f)
                    )
                    BottomBarTabItem(
                        tab = Tab.Settings,
                        selected = currentRoute == Tab.Settings.route,
                        onClick = { onSelectTab(Tab.Settings) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Elevated central round Track button
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(66.dp)
                .shadow(elevation = if (trackSelected) 10.dp else 6.dp, shape = CircleShape)
                .clip(CircleShape)
                .background(barColor)
                .padding(5.dp)
                .clip(CircleShape)
                .background(trackBg)
                .then(
                    if (trackSelected) {
                        Modifier.border(
                            width = 2.dp,
                            color = Color.White.copy(alpha = 0.55f),
                            shape = CircleShape
                        )
                    } else Modifier
                )
                .semantics {
                    contentDescription = trackLabel
                    selected = trackSelected
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = true, color = Color.White),
                    role = Role.Tab,
                    onClick = { onSelectTab(Tab.Track) }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Tab.Track.icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

@Composable
private fun BottomBarTabItem(
    tab: Tab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tint = if (selected) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = 32.dp),
                role = Role.Tab,
                onClick = onClick
            )
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = tab.icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = stringResource(tab.labelRes),
            style = MaterialTheme.typography.labelSmall.copy(
                color = tint,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            ),
            maxLines = 1,
            softWrap = false
        )
    }
}
