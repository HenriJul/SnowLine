package com.snowline.skitracker.ui.logbook

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownhillSkiing
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.snowline.engine.model.SkiSession
import com.snowline.engine.model.TrackSegment
import com.snowline.skitracker.R
import com.snowline.skitracker.data.ThemeMode
import com.snowline.skitracker.data.UnitSystem
import com.snowline.skitracker.ui.components.DifficultyBreakdownCard
import com.snowline.skitracker.ui.components.MetricCard
import com.snowline.skitracker.ui.theme.AlpineOrange
import com.snowline.skitracker.ui.theme.SnowlineTheme
import com.snowline.skitracker.util.Formatters
import com.snowline.skitracker.util.LocalizedLabels
import com.snowline.skitracker.util.localizedResortDisplayName
import com.snowline.skitracker.util.localizedSnowCondition
import com.snowline.skitracker.util.localizedWeatherTag

@Composable
fun LogbookScreen(
    sessions: List<SkiSession>,
    unitSystem: UnitSystem,
    isImporting: Boolean,
    importError: String?,
    importSuccess: String?,
    onDismissImportError: () -> Unit,
    onDismissImportSuccess: () -> Unit,
    onImportUris: (List<Uri>) -> Unit,
    onOpenSession: (String) -> Unit,
    modifier: Modifier = Modifier,
    importProgress: String? = null,
    allSegments: List<TrackSegment> = emptyList()
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedSeason by remember { mutableStateOf<String?>(null) }

    val availableSeasons = remember(sessions) {
        sessions.map { Formatters.formatSeasonLabel(it.startTimeMs) }.distinct()
    }

    val seasonFilteredSessions = remember(sessions, selectedSeason) {
        if (selectedSeason == null) sessions
        else sessions.filter { Formatters.formatSeasonLabel(it.startTimeMs) == selectedSeason }
    }

    val filteredSessions = remember(seasonFilteredSessions, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) seasonFilteredSessions
        else seasonFilteredSessions.filter { s ->
            val localizedSnow = s.snowCondition?.let { LocalizedLabels.snowCondition(context, it) }
            val localizedWeather = s.weather?.let { LocalizedLabels.weatherTag(context, it) }
            val localizedCountry = s.country?.let { LocalizedLabels.country(context, it) }
            val localizedResort = LocalizedLabels.resortDisplayName(context, s.displayResortTitle)
            s.displayResortTitle.lowercase().contains(q) ||
                localizedResort.lowercase().contains(q) ||
                (s.country?.lowercase()?.contains(q) == true) ||
                (localizedCountry?.lowercase()?.contains(q) == true) ||
                (s.snowCondition?.lowercase()?.contains(q) == true) ||
                (localizedSnow?.lowercase()?.contains(q) == true) ||
                (s.weather?.lowercase()?.contains(q) == true) ||
                (localizedWeather?.lowercase()?.contains(q) == true) ||
                (s.gear?.lowercase()?.contains(q) == true) ||
                (s.notes?.lowercase()?.contains(q) == true) ||
                Formatters.formatDate(s.startTimeMs).lowercase().contains(q)
        }
    }
    val grouped = remember(filteredSessions) {
        filteredSessions.groupBy { Formatters.formatSeasonLabel(it.startTimeMs) }
    }

    val totalVert = remember(seasonFilteredSessions) {
        seasonFilteredSessions.sumOf { it.totalVerticalDropM.toDouble() }.toFloat()
    }
    val totalDist = remember(seasonFilteredSessions) {
        seasonFilteredSessions.sumOf {
            (if (it.descentDistance3dM > 0f) it.descentDistance3dM else it.totalDistance3dM).toDouble()
        }.toFloat()
    }
    val seasonSegments = remember(allSegments, seasonFilteredSessions) {
        val ids = seasonFilteredSessions.map { it.id }.toSet()
        allSegments.filter { it.sessionId in ids }
    }
    val totalRuns = remember(seasonFilteredSessions) {
        seasonFilteredSessions.sumOf { it.runCount }
    }
    val bestSpeed = remember(seasonFilteredSessions) {
        seasonFilteredSessions.maxOfOrNull { it.maxSpeedMps } ?: 0f
    }
    val bestVertDay = remember(seasonFilteredSessions) {
        seasonFilteredSessions.maxOfOrNull { it.totalVerticalDropM } ?: 0f
    }
    val highestAlt = remember(seasonFilteredSessions) {
        seasonFilteredSessions.maxOfOrNull { it.maxAltitudeM } ?: 0f
    }

    val primaryColor = MaterialTheme.colorScheme.primary

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onImportUris(uris)
    }

    fun launchPicker() {
        filePicker.launch(arrayOf("*/*"))
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.logbook_title),
                style = MaterialTheme.typography.headlineMedium
            )
            FilledTonalButton(
                onClick = ::launchPicker,
                enabled = !isImporting
            ) {
                Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.logbook_import))
            }
        }

        AnimatedVisibility(visible = isImporting) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    importProgress ?: stringResource(R.string.logbook_importing),
                    style = MaterialTheme.typography.labelSmall.copy(color = primaryColor)
                )
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        AnimatedVisibility(visible = !importSuccess.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .border(1.dp, primaryColor, RoundedCornerShape(14.dp))
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = importSuccess.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.Medium
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismissImportSuccess) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_dismiss),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = !importError.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = AlpineOrange.copy(alpha = 0.14f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .border(1.dp, AlpineOrange, RoundedCornerShape(14.dp))
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = importError.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismissImportError) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_dismiss))
                    }
                }
            }
        }

        if (sessions.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    Icons.Rounded.DownhillSkiing,
                    contentDescription = null,
                    tint = primaryColor.copy(alpha = 0.8f),
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                Text(stringResource(R.string.logbook_empty_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.logbook_empty_body),
                    style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                )
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(
                    onClick = ::launchPicker,
                    enabled = !isImporting
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.logbook_empty_btn))
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // All-Time / Season Totals (merged from Stats)
                item(key = "stats_overview") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (selectedSeason == null) stringResource(R.string.stats_all_time_totals)
                            else stringResource(R.string.stats_season_header, selectedSeason!!),
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = primaryColor,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        if (availableSeasons.size > 1) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = selectedSeason == null,
                                    onClick = { selectedSeason = null },
                                    label = { Text(stringResource(R.string.stats_all_time)) }
                                )
                                availableSeasons.forEach { season ->
                                    FilterChip(
                                        selected = selectedSeason == season,
                                        onClick = { selectedSeason = season },
                                        label = { Text(season) }
                                    )
                                }
                            }
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            MetricCard(
                                label = stringResource(R.string.metric_total_vertical),
                                value = Formatters.formatVertical(totalVert, unitSystem),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                accent = primaryColor,
                                icon = Icons.Rounded.Height
                            )
                            MetricCard(
                                label = stringResource(R.string.metric_ski_days),
                                value = "${seasonFilteredSessions.size}",
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                subtitle = stringResource(R.string.metric_total_runs_sub, totalRuns),
                                icon = Icons.Rounded.CalendarMonth
                            )
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            MetricCard(
                                label = stringResource(R.string.metric_ski_distance),
                                value = Formatters.formatDistance(totalDist, unitSystem),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                icon = Icons.Rounded.Route
                            )
                            MetricCard(
                                label = stringResource(R.string.metric_max_speed_pb),
                                value = "${Formatters.formatSpeed(bestSpeed, unitSystem, 1)} ${Formatters.speedUnit(unitSystem)}",
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                accent = AlpineOrange,
                                icon = Icons.Rounded.Speed
                            )
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            MetricCard(
                                label = stringResource(R.string.metric_biggest_day),
                                value = Formatters.formatVertical(bestVertDay, unitSystem),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                icon = Icons.Rounded.Landscape
                            )
                            MetricCard(
                                label = stringResource(R.string.metric_highest_peak),
                                value = if (highestAlt > 0f) Formatters.formatAltitude(highestAlt, unitSystem) else "--",
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                icon = Icons.Rounded.Terrain
                            )
                        }
                        DifficultyBreakdownCard(segments = seasonSegments)
                    }
                }

                // Search bar right above the log entries
                item(key = "search_bar") {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(stringResource(R.string.logbook_search_hint)) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_clear_search))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                    )
                }

                if (filteredSessions.isEmpty()) {
                    item(key = "no_match") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(stringResource(R.string.logbook_no_match_title), style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                stringResource(R.string.logbook_no_match_body),
                                style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                            )
                        }
                    }
                } else {
                    grouped.forEach { (season, seasonSessions) ->
                        item(key = "header_$season") {
                            Text(
                                text = stringResource(R.string.logbook_season_header, season),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = primaryColor,
                                    fontWeight = FontWeight.Bold
                                ),
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                            )
                        }
                        items(seasonSessions, key = { it.id }) { session ->
                            SessionCard(
                                session = session,
                                unitSystem = unitSystem,
                                onClick = { onOpenSession(session.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionCard(
    session: SkiSession,
    unitSystem: UnitSystem,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = localizedResortDisplayName(session.displayResortTitle),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = Formatters.formatDate(session.startTimeMs) +
                            if (session.isActive) " · LIVE" else "",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = if (session.isActive) AlpineOrange else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!session.snowCondition.isNullOrBlank() ||
                !session.gear.isNullOrBlank() ||
                !session.weather.isNullOrBlank() ||
                session.rating != null
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    session.rating?.takeIf { it in 1..5 }?.let { r ->
                        MetadataTag("★ $r", AlpineOrange)
                    }
                    session.snowCondition?.takeIf { it.isNotBlank() }?.let { cond ->
                        MetadataTag(localizedSnowCondition(cond), MaterialTheme.colorScheme.primary)
                    }
                    session.weather?.takeIf { it.isNotBlank() }?.let { w ->
                        MetadataTag(localizedWeatherTag(w), MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    session.gear?.takeIf { it.isNotBlank() }?.let { gear ->
                        MetadataTag(gear, MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MiniStat(stringResource(R.string.logbook_stat_vert), Formatters.formatVertical(session.totalVerticalDropM, unitSystem), MaterialTheme.colorScheme.primary)
                MiniStat(stringResource(R.string.logbook_stat_runs), "${session.runCount}")
                MiniStat(
                    stringResource(R.string.logbook_stat_max_spd),
                    "${Formatters.formatSpeed(session.maxSpeedMps, unitSystem, 0)} ${Formatters.speedUnit(unitSystem)}"
                )
                MiniStat(
                    stringResource(R.string.logbook_stat_dist),
                    Formatters.formatDistance(
                        if (session.descentDistance3dM > 0f) session.descentDistance3dM else session.totalDistance3dM,
                        unitSystem
                    )
                )
            }
        }
    }
}

@Composable
private fun MetadataTag(
    text: String,
    tint: androidx.compose.ui.graphics.Color
) {
    Text(
        text = text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.labelSmall.copy(
            color = tint,
            fontWeight = FontWeight.SemiBold
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(tint.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun MiniStat(
    label: String,
    value: String,
    color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Column {
        Text(value, style = MaterialTheme.typography.labelLarge.copy(color = color))
        Text(label, style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0B1219)
@Composable
private fun LogbookPreview() {
    SnowlineTheme(themeMode = ThemeMode.DARK) {
        LogbookScreen(
            sessions = listOf(
                SkiSession(
                    id = "1",
                    startTimeMs = 1_766_908_800_000L,
                    endTimeMs = 1_766_926_800_000L,
                    isActive = false,
                    resortName = "Val Thorens",
                    parentArea = "Les 3 Vallées",
                    totalVerticalDropM = 6420f,
                    totalDistance3dM = 34200f,
                    maxSpeedMps = 22.8f,
                    maxAltitudeM = 3230f,
                    runCount = 11,
                    liftCount = 11,
                    snowCondition = "Powder",
                    gear = "Black Crows"
                )
            ),
            unitSystem = UnitSystem.METRIC,
            isImporting = false,
            importError = null,
            importSuccess = null,
            onDismissImportError = {},
            onDismissImportSuccess = {},
            onImportUris = {},
            onOpenSession = {}
        )
    }
}
