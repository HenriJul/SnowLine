package com.snowline.skitracker.ui.resorts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.snowline.engine.model.GeoPoint
import com.snowline.engine.model.Resort
import com.snowline.engine.model.ResortCompletion
import com.snowline.engine.model.SkiSession
import com.snowline.engine.model.TrackSegment
import com.snowline.engine.resort.PisteMatcher
import com.snowline.engine.util.GeoMath
import com.snowline.skitracker.R
import com.snowline.skitracker.data.MountainWeather
import com.snowline.skitracker.data.ResortOnlineRepository
import com.snowline.skitracker.data.ResortRepository
import com.snowline.skitracker.data.UnitSystem
import com.snowline.skitracker.ui.theme.AlpineOrange
import com.snowline.skitracker.ui.theme.ColdWarningAmber
import com.snowline.skitracker.ui.theme.SuccessMint
import com.snowline.skitracker.util.Formatters
import com.snowline.skitracker.util.LocalizedLabels
import com.snowline.skitracker.util.localizedCountry
import com.snowline.skitracker.util.localizedDayPassPrice
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Locale

/**
 * Expanded Resort Passport & global Resort Explorer.
 * Filters your visited resorts, browses all 131 indexed offline resorts, and searches
 * 4,000+ ski areas worldwide live via OpenSkiMap.
 */
@Composable
fun ResortExplorerScreen(
    sessions: List<SkiSession>,
    bookmarkedIds: Set<String>,
    customBookmarkedResorts: List<Resort>,
    resortRepository: ResortRepository,
    onlineRepository: ResortOnlineRepository,
    unitSystem: UnitSystem,
    onToggleBookmark: (Resort) -> Unit,
    onSelectResort: (Resort) -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    allSegments: List<TrackSegment> = emptyList()
) {
    val context = LocalContext.current
    val appLang = LocalConfiguration.current.locales[0]?.language ?: Locale.getDefault().language
    var query by remember { mutableStateOf("") }
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Saved, 1=Nearby, 2=Passport, 3=Offline, 4=Online
    var allResorts by remember { mutableStateOf<List<Resort>>(emptyList()) }
    var onlineHits by remember { mutableStateOf<List<Resort>>(emptyList()) }
    var searchingOnline by remember { mutableStateOf(false) }
    var weatherMap by remember { mutableStateOf<Map<String, MountainWeather>>(emptyMap()) }
    var completionMap by remember { mutableStateOf<Map<String, ResortCompletion>>(emptyMap()) }
    var userLocation by remember { mutableStateOf<GeoPoint?>(null) }

    val visitedStats = remember(sessions) {
        sessions.filter { !it.resortId.isNullOrBlank() }
            .groupBy { it.resortId!! }
            .mapValues { (_, list) ->
                VisitSummary(
                    days = list.size,
                    totalVertM = list.sumOf { it.totalVerticalDropM.toDouble() }.toFloat(),
                    totalRuns = list.sumOf { it.runCount }
                )
            }
    }

    LaunchedEffect(Unit) {
        allResorts = resortRepository.getAllResorts().sortedBy { it.name }
        userLocation = readLastKnownLocation(context)
        selectedTab = when {
            bookmarkedIds.isNotEmpty() -> 0
            visitedStats.isNotEmpty() -> 2
            else -> 3
        }
    }

    LaunchedEffect(sessions, allSegments, visitedStats.keys) {
        if (allSegments.isEmpty() || visitedStats.isEmpty()) return@LaunchedEffect
        val segsBySession = allSegments.groupBy { it.sessionId }
        val result = HashMap<String, ResortCompletion>()
        for (resortId in visitedStats.keys) {
            val pack = resortRepository.getResortPack(resortId) ?: continue
            val rSegs = sessions.filter { it.resortId == resortId }
                .flatMap { segsBySession[it.id].orEmpty() }
            if (rSegs.isNotEmpty() && pack.pistes.isNotEmpty()) {
                val c = PisteMatcher.computeResortCompletion(pack, rSegs)
                if (c.totalPistes > 0) result[resortId] = c
            }
        }
        completionMap = result
    }

    // Fetch live snow/weather for bookmarked resorts in parallel (bounded concurrency)
    val combinedKnown = remember(allResorts, customBookmarkedResorts) {
        (allResorts + customBookmarkedResorts).distinctBy { it.id }.sortedBy { it.name }
    }
    LaunchedEffect(selectedTab, bookmarkedIds, combinedKnown) {
        if (selectedTab != 0 || bookmarkedIds.isEmpty()) return@LaunchedEffect
        val targets = combinedKnown.filter { it.id in bookmarkedIds && it.id !in weatherMap }
        if (targets.isEmpty()) return@LaunchedEffect
        val sem = Semaphore(6)
        val fetched = coroutineScope {
            targets.map { r ->
                async {
                    sem.withPermit {
                        onlineRepository.fetchWeatherOnly(r)?.let { w -> r.id to w }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        if (fetched.isNotEmpty()) {
            weatherMap = weatherMap + fetched.toMap()
        }
    }

    // Debounced live OpenSkiMap global search when typing
    LaunchedEffect(query, selectedTab, appLang) {
        val q = query.trim()
        if (q.length < 2) {
            onlineHits = emptyList()
            searchingOnline = false
            return@LaunchedEffect
        }
        delay(380L)
        searchingOnline = true
        onlineHits = onlineRepository.searchGlobalResorts(q, appLang)
        searchingOnline = false
    }

    val filteredLocal = remember(combinedKnown, allResorts, query, selectedTab, visitedStats, bookmarkedIds, userLocation, appLang) {
        val q = query.trim().lowercase()
        val base = when (selectedTab) {
            0 -> combinedKnown.filter { it.id in bookmarkedIds }
            1 -> {
                val loc = userLocation
                if (loc == null) emptyList()
                else allResorts.sortedBy { GeoMath.haversineMeters(loc.lat, loc.lon, it.centroidLat, it.centroidLon) }
            }
            2 -> combinedKnown.filter { visitedStats.containsKey(it.id) }
            else -> allResorts
        }
        if (q.isEmpty()) base else base.filter {
            it.name.lowercase().contains(q) ||
                it.country.lowercase().contains(q) ||
                LocalizedLabels.country(context, it.country).lowercase().contains(q) ||
                it.region.lowercase().contains(q) ||
                (it.parentArea?.lowercase()?.contains(q) == true)
        }
    }

    val displayed = when (selectedTab) {
        4 -> onlineHits
        else -> filteredLocal
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(modifier = modifier.fillMaxSize()) {
        if (onBack != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.resorts_title), style = MaterialTheme.typography.titleLarge)
                    Text(
                        stringResource(R.string.resorts_summary, bookmarkedIds.size, visitedStats.size, allResorts.size),
                        style = MaterialTheme.typography.labelSmall.copy(color = mutedColor)
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(stringResource(R.string.resorts_title), style = MaterialTheme.typography.headlineMedium)
                Text(
                    stringResource(R.string.resorts_summary, bookmarkedIds.size, visitedStats.size, allResorts.size),
                    style = MaterialTheme.typography.labelSmall.copy(color = mutedColor)
                )
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                if (it.trim().length >= 2 && selectedTab in listOf(0, 2) && filteredLocal.isEmpty()) {
                    selectedTab = 4
                }
            },
            placeholder = { Text(stringResource(R.string.resorts_search_hint)) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_clear_search))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                leadingIcon = { Icon(Icons.Rounded.Bookmark, null, Modifier.size(16.dp)) },
                label = { Text(stringResource(R.string.resorts_tab_saved, bookmarkedIds.size)) }
            )
            FilterChip(
                selected = selectedTab == 1,
                onClick = {
                    if (userLocation == null) userLocation = readLastKnownLocation(context)
                    selectedTab = 1
                },
                leadingIcon = { Icon(Icons.Rounded.NearMe, null, Modifier.size(16.dp)) },
                label = { Text(stringResource(R.string.resorts_tab_nearby)) }
            )
            FilterChip(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                label = { Text(stringResource(R.string.resorts_tab_passport, visitedStats.size)) }
            )
            FilterChip(
                selected = selectedTab == 3,
                onClick = { selectedTab = 3 },
                label = { Text(stringResource(R.string.resorts_tab_offline, allResorts.size)) }
            )
            FilterChip(
                selected = selectedTab == 4,
                onClick = { selectedTab = 4 },
                leadingIcon = { Icon(Icons.Rounded.Public, null, Modifier.size(16.dp)) },
                label = { Text(stringResource(R.string.resorts_tab_online)) }
            )
        }

        if (searchingOnline) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )
        }

        if (displayed.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    when {
                        selectedTab == 4 && query.trim().length < 2 -> stringResource(R.string.resorts_empty_online_hint)
                        selectedTab == 4 && searchingOnline -> stringResource(R.string.resorts_searching_online)
                        selectedTab == 1 && userLocation == null -> stringResource(R.string.resorts_empty_nearby)
                        selectedTab == 0 -> stringResource(R.string.resorts_empty_saved)
                        selectedTab == 2 -> stringResource(R.string.resorts_empty_passport)
                        else -> stringResource(R.string.resorts_empty_local, query)
                    },
                    style = MaterialTheme.typography.titleMedium
                )
                if (selectedTab != 4 && query.trim().length >= 2) {
                    Spacer(Modifier.height(8.dp))
                    FilterChip(
                        selected = false,
                        onClick = { selectedTab = 4 },
                        leadingIcon = { Icon(Icons.Rounded.Public, null, Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.resorts_search_online_btn, query)) }
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(displayed, key = { it.id }) { resort ->
                    val visit = visitedStats[resort.id]
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                            .clickable { onSelectResort(resort) }
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            resort.name,
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (visit != null) {
                                            Icon(
                                                Icons.Rounded.CheckCircle,
                                                contentDescription = stringResource(R.string.resorts_visited_cd),
                                                tint = SuccessMint,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    val countryText = localizedCountry(resort.country)
                                    Text(
                                        buildString {
                                            if (!resort.parentArea.isNullOrBlank()) append("${resort.parentArea} · ")
                                            if (resort.region.isNotBlank()) append("${resort.region}, ")
                                            append(countryText)
                                        },
                                        style = MaterialTheme.typography.bodyMedium.copy(color = mutedColor),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { onToggleBookmark(resort) },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    val saved = resort.id in bookmarkedIds
                                    Icon(
                                        imageVector = if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                        contentDescription = stringResource(
                                            if (saved) R.string.resort_bookmark_remove else R.string.resort_bookmark_add
                                        ),
                                        tint = if (saved) AlpineOrange else mutedColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = mutedColor)
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (resort.summitElevationM > 0) {
                                    InfoChip("${resort.baseElevationM}–${resort.summitElevationM} m")
                                }
                                resort.slopesKm?.let { InfoChip(stringResource(R.string.resorts_slopes_km, it)) }
                                userLocation?.let { loc ->
                                    val km = GeoMath.haversineMeters(loc.lat, loc.lon, resort.centroidLat, resort.centroidLon) / 1000.0
                                    if (km < 5000.0) {
                                        InfoChip(
                                            if (km < 10.0) String.format(Locale.US, "%.1f km", km)
                                            else String.format(Locale.US, "%.0f km", km)
                                        )
                                    }
                                }
                                resort.dayPassPrice?.let {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(AlpineOrange.copy(alpha = 0.12f))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            localizedDayPassPrice(it),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                color = AlpineOrange,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        )
                                    }
                                }
                            }

                            // At-a-glance live snow conditions on Saved tab
                            if (selectedTab == 0) {
                                val w = weatherMap[resort.id]
                                if (w != null) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                if (w.isWindHoldRisk) ColdWarningAmber.copy(alpha = 0.14f)
                                                else primaryColor.copy(alpha = 0.08f)
                                            )
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (w.isWindHoldRisk) Icons.Rounded.Warning else Icons.Rounded.AcUnit,
                                            contentDescription = null,
                                            tint = if (w.isWindHoldRisk) ColdWarningAmber else primaryColor,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.resorts_saved_weather_line,
                                                w.summitTempC,
                                                w.freshSnow72hCm,
                                                stringResource(
                                                    if (w.isWindHoldRisk) R.string.resorts_wind_hold
                                                    else R.string.resorts_wind_ok
                                                )
                                            ),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                color = if (w.isWindHoldRisk) ColdWarningAmber else MaterialTheme.colorScheme.onSurface,
                                                fontWeight = FontWeight.Medium
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            if (visit != null) {
                                val comp = completionMap[resort.id]
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        stringResource(
                                            R.string.resorts_passport_line,
                                            visit.days,
                                            visit.totalRuns,
                                            Formatters.formatVertical(visit.totalVertM, unitSystem)
                                        ),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = primaryColor,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (comp != null && comp.totalPistes > 0) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(SuccessMint.copy(alpha = 0.14f))
                                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    R.string.passport_card_badge,
                                                    comp.skiedPistes,
                                                    comp.totalPistes
                                                ),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    color = SuccessMint,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoChip(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
        )
    }
}

private data class VisitSummary(
    val days: Int,
    val totalVertM: Float,
    val totalRuns: Int
)

private fun readLastKnownLocation(context: Context): GeoPoint? {
    val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    if (!hasFine && !hasCoarse) return null
    return runCatching {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        val best = providers.mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            .maxByOrNull { it.time }
        if (best != null) {
            GeoPoint(best.latitude, best.longitude)
        } else {
            val task = LocationServices.getFusedLocationProviderClient(context).lastLocation
            if (task.isComplete && task.isSuccessful && task.result != null) {
                GeoPoint(task.result.latitude, task.result.longitude)
            } else null
        }
    }.getOrNull()
}
