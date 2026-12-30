package com.snowline.skitracker.ui.resorts

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.runtime.collectAsState
import com.snowline.skitracker.data.OfflineMapManager
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.snowline.engine.model.Resort
import com.snowline.engine.model.ResortCompletion
import com.snowline.engine.model.ResortPack
import com.snowline.engine.model.SkiSession
import com.snowline.engine.model.TrackSegment
import com.snowline.engine.resort.PisteMatcher
import com.snowline.skitracker.R
import com.snowline.skitracker.data.OpenSkiMapDetails
import com.snowline.skitracker.data.ResortOnlineBundle
import com.snowline.skitracker.data.ResortOnlineRepository
import com.snowline.skitracker.data.ResortRepository
import com.snowline.skitracker.data.UnitSystem
import com.snowline.skitracker.ui.components.CachedNetworkImage
import com.snowline.skitracker.ui.components.DifficultyBadge
import com.snowline.skitracker.ui.components.MetricCard
import com.snowline.skitracker.ui.components.ResortVectorMapPreview
import com.snowline.skitracker.ui.components.ZoomableImageDialog
import com.snowline.skitracker.ui.theme.AlpineOrange
import com.snowline.skitracker.ui.theme.ColdWarningAmber
import com.snowline.skitracker.ui.theme.PisteBlack
import com.snowline.skitracker.ui.theme.PisteBlue
import com.snowline.skitracker.ui.theme.PisteGreen
import com.snowline.skitracker.ui.theme.PisteRed
import com.snowline.skitracker.ui.theme.SuccessMint
import com.snowline.skitracker.util.Formatters
import com.snowline.skitracker.util.localizedCountry
import com.snowline.skitracker.util.localizedDayPassPrice
import com.snowline.skitracker.util.localizedResortStatus
import com.snowline.skitracker.util.localizedSnowQuality
import com.snowline.skitracker.util.localizedWeatherCondition
import com.snowline.skitracker.util.localizedWeatherSource
import java.util.Locale

/**
 * Rich online-connected Resort Detail view showing live Open-Meteo summit snow/weather,
 * OpenSkiMap run/lift difficulty statistics, reference + live lift-pass prices,
 * official trail map viewer (with pinch-to-zoom), Wikipedia summary, and your Passport stats.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResortDetailScreen(
    resort: Resort,
    sessions: List<SkiSession>,
    isBookmarked: Boolean,
    resortRepository: ResortRepository,
    onlineRepository: ResortOnlineRepository,
    offlineMapManager: OfflineMapManager,
    unitSystem: UnitSystem,
    onToggleBookmark: () -> Unit,
    onViewOnMap: (Resort) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    allSegments: List<TrackSegment> = emptyList()
) {
    val context = LocalContext.current
    val appLang = LocalConfiguration.current.locales[0]?.language ?: Locale.getDefault().language
    var bundle by remember(resort.id, appLang) { mutableStateOf<ResortOnlineBundle?>(null) }
    var vectorPack by remember(resort.id) { mutableStateOf<ResortPack?>(null) }
    var loading by remember(resort.id, appLang) { mutableStateOf(true) }
    var zoomMapUrl by remember { mutableStateOf<String?>(null) }
    val offlineRegions by offlineMapManager.regions.collectAsState()
    val offlineState = offlineRegions[resort.id]

    val matchingSessions = remember(sessions, resort.id) {
        sessions.filter { it.resortId == resort.id }
    }
    val resortSegments = remember(allSegments, matchingSessions) {
        val ids = matchingSessions.map { it.id }.toSet()
        allSegments.filter { it.sessionId in ids }
    }
    val resortCompletion: ResortCompletion? = remember(vectorPack, resortSegments) {
        val pack = vectorPack ?: return@remember null
        if (resortSegments.isEmpty() || (pack.pistes.isEmpty() && pack.lifts.isEmpty())) null
        else PisteMatcher.computeResortCompletion(pack, resortSegments)
    }

    LaunchedEffect(resort.id, appLang) {
        offlineMapManager.refreshRegions()
        loading = true
        vectorPack = resortRepository.getResortPack(resort.id)
        bundle = onlineRepository.fetchResortBundle(resort, appLang)
        loading = false
        val fetchedPack = resortRepository.getOrFetchResortPack(resort, emptyList(), onlineRepository)
        if (fetchedPack != null) {
            vectorPack = fetchedPack
        }
    }

    fun openUrl(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        }
    }

    zoomMapUrl?.let { mapUrl ->
        ZoomableImageDialog(
            url = mapUrl,
            title = stringResource(R.string.resort_official_map_dialog_title, resort.name),
            onDismiss = { zoomMapUrl = null }
        )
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
            Column(Modifier.weight(1f)) {
                Text(resort.name, style = MaterialTheme.typography.titleLarge)
                val countryLabel = localizedCountry(resort.country)
                Text(
                    buildString {
                        if (!resort.parentArea.isNullOrBlank()) append("${resort.parentArea} · ")
                        if (resort.region.isNotBlank()) append("${resort.region}, ")
                        append(countryLabel)
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(color = mutedColor)
                )
            }
            IconButton(onClick = onToggleBookmark) {
                Icon(
                    imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    contentDescription = if (isBookmarked) stringResource(R.string.resort_bookmark_remove) else stringResource(R.string.resort_bookmark_add),
                    tint = if (isBookmarked) AlpineOrange else mutedColor
                )
            }
        }

        if (loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        // Wikipedia hero photo
        bundle?.heroImageUrl?.let { heroUrl ->
            CachedNetworkImage(
                url = heroUrl,
                contentDescription = resort.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
                    .clip(RoundedCornerShape(20.dp))
            )
        }

        // Elevation & Vertical overview
        if (resort.summitElevationM > 0) {
            val vertM = (resort.summitElevationM - resort.baseElevationM).coerceAtLeast(0)
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricCard(
                    label = stringResource(R.string.resort_summit_base),
                    value = "${resort.summitElevationM} m",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    subtitle = stringResource(R.string.resort_base_sub, resort.baseElevationM),
                    accent = primaryColor
                )
                MetricCard(
                    label = stringResource(R.string.metric_vertical_drop),
                    value = Formatters.formatVertical(vertM.toFloat(), unitSystem),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    subtitle = localizedResortStatus(bundle?.openSkiMap?.status)
                )
            }
        }

        // View Pistes on Map + Offline Map Tiles card
        FilledTonalButton(
            onClick = { onViewOnMap(resort) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.Map, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.resort_view_pistes_map))
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (offlineState?.isComplete == true) Icons.Rounded.CloudDone else Icons.Rounded.CloudDownload,
                            contentDescription = null,
                            tint = if (offlineState?.isComplete == true) SuccessMint else primaryColor
                        )
                        Column {
                            Text(stringResource(R.string.resort_offline_title), style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = when {
                                    offlineState?.isComplete == true -> {
                                        val mb = offlineState.sizeBytes / (1024f * 1024f)
                                        stringResource(R.string.resort_offline_cached, mb)
                                    }
                                    offlineState?.isDownloading == true -> {
                                        val pct = (offlineState.progress * 100).toInt()
                                        val mb = offlineState.sizeBytes / (1024f * 1024f)
                                        stringResource(R.string.resort_offline_downloading, pct, mb)
                                    }
                                    offlineState?.error != null -> stringResource(R.string.resort_error_prefix, offlineState.error)
                                    else -> stringResource(R.string.resort_offline_hint)
                                },
                                style = MaterialTheme.typography.bodySmall.copy(color = mutedColor)
                            )
                        }
                    }
                    if (offlineState?.isComplete == true) {
                        IconButton(onClick = { offlineMapManager.deleteResortRegion(resort.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.resort_offline_delete), tint = mutedColor)
                        }
                    }
                }
                if (offlineState?.isDownloading == true) {
                    LinearProgressIndicator(
                        progress = { offlineState.progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else if (offlineState?.isComplete != true) {
                    FilledTonalButton(
                        onClick = { offlineMapManager.downloadResort(resort) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.CloudDownload, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.resort_offline_download_btn))
                    }
                }
            }
        }

        // User's Passport stats & Piste Collector at this resort
        if (matchingSessions.isNotEmpty()) {
            val totalVert = matchingSessions.sumOf { it.totalVerticalDropM.toDouble() }.toFloat()
            val totalRuns = matchingSessions.sumOf { it.runCount }
            val maxSpd = matchingSessions.maxOf { it.maxSpeedMps }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, primaryColor.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.resort_passport_here),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = primaryColor,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Text(
                        stringResource(
                            R.string.resort_passport_stats_line,
                            matchingSessions.size,
                            totalRuns,
                            Formatters.formatVertical(totalVert, unitSystem),
                            Formatters.formatSpeed(maxSpd, unitSystem, 1),
                            Formatters.speedUnit(unitSystem)
                        ),
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
                    )

                    if (resortCompletion != null && (resortCompletion.totalPistes > 0 || resortCompletion.totalLifts > 0)) {
                        Text(
                            stringResource(R.string.passport_completion_header),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = SuccessMint,
                                fontWeight = FontWeight.Bold
                            ),
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        if (resortCompletion.totalPistes > 0) {
                            val pct = ((resortCompletion.skiedPistes * 100f) / resortCompletion.totalPistes).toInt().coerceIn(0, 100)
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    stringResource(
                                        R.string.passport_pistes_progress,
                                        resortCompletion.skiedPistes,
                                        resortCompletion.totalPistes,
                                        pct
                                    ),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium)
                                )
                                LinearProgressIndicator(
                                    progress = { resortCompletion.skiedPistes.toFloat() / resortCompletion.totalPistes.toFloat() },
                                    color = SuccessMint,
                                    trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(50))
                                )
                            }
                        }
                        if (resortCompletion.totalLifts > 0) {
                            val pct = ((resortCompletion.riddenLifts * 100f) / resortCompletion.totalLifts).toInt().coerceIn(0, 100)
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    stringResource(
                                        R.string.passport_lifts_progress,
                                        resortCompletion.riddenLifts,
                                        resortCompletion.totalLifts,
                                        pct
                                    ),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium)
                                )
                                LinearProgressIndicator(
                                    progress = { resortCompletion.riddenLifts.toFloat() / resortCompletion.totalLifts.toFloat() },
                                    color = primaryColor,
                                    trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(50))
                                )
                            }
                        }
                        if (resortCompletion.collectedPisteNames.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(top = 2.dp)
                            ) {
                                resortCompletion.collectedPisteNames.take(18).forEach { (name, diff) ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        DifficultyBadge(diff, modifier = Modifier.size(8.dp))
                                        Text(name, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Live Blended Alpine Weather (MET Norway + Open-Meteo Dual-Elevation)
        bundle?.weather?.let { w ->
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.AcUnit, null, tint = primaryColor, modifier = Modifier.size(18.dp))
                            Text(
                                stringResource(R.string.resort_weather_header),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = primaryColor,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                        Text(
                            "${localizedWeatherCondition(w.condition)} · ${localizedWeatherSource(w.source)}",
                            style = MaterialTheme.typography.labelSmall.copy(color = mutedColor)
                        )
                    }

                    // Base vs Summit Temperatures + Wind Chill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Text(
                                stringResource(R.string.resort_weather_summit, resort.summitElevationM),
                                style = MaterialTheme.typography.labelSmall.copy(color = mutedColor)
                            )
                            Text(
                                String.format(Locale.US, "%.1f°C", w.summitTempC),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                stringResource(R.string.resort_weather_feels_like, w.summitFeelsLikeC),
                                style = MaterialTheme.typography.labelSmall.copy(color = mutedColor)
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Text(
                                stringResource(R.string.resort_weather_base, resort.baseElevationM),
                                style = MaterialTheme.typography.labelSmall.copy(color = mutedColor)
                            )
                            Text(
                                String.format(Locale.US, "%.1f°C", w.baseTempC),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                stringResource(R.string.resort_weather_feels_like, w.baseFeelsLikeC),
                                style = MaterialTheme.typography.labelSmall.copy(color = mutedColor)
                            )
                        }
                    }

                    // Wind, Freezing Level & Fresh Snow strip
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        WeatherStat(
                            label = if (w.isWindHoldRisk) stringResource(R.string.resort_weather_wind_hold) else stringResource(R.string.resort_weather_wind_gusts),
                            value = String.format(Locale.US, "%.0f / %.0f km/h", w.windKmh, w.windGustsKmh),
                            valueColor = if (w.isWindHoldRisk) ColdWarningAmber else MaterialTheme.colorScheme.onSurface
                        )
                        WeatherStat(
                            label = stringResource(R.string.resort_weather_freeze_level),
                            value = w.freezingLevelM?.let { "$it m" } ?: "--"
                        )
                        WeatherStat(
                            label = stringResource(R.string.resort_weather_snow_72h),
                            value = String.format(Locale.US, "+%.0f cm", w.freshSnow72hCm),
                            valueColor = if (w.freshSnow72hCm > 0f) primaryColor else MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(
                                R.string.resort_weather_snow_line,
                                localizedSnowQuality(w.snowQuality),
                                w.snowDepthCm
                            ),
                            style = MaterialTheme.typography.labelSmall.copy(color = mutedColor),
                            modifier = Modifier.weight(1f)
                        )
                        w.seaLevelPressureHpa?.let { p ->
                            Text(
                                String.format(Locale.US, "%.0f hPa", p),
                                style = MaterialTheme.typography.labelSmall.copy(color = mutedColor)
                            )
                        }
                    }

                    if (w.forecast.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            w.forecast.forEach { d ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        Formatters.formatForecastDate(d.date),
                                        style = MaterialTheme.typography.labelSmall.copy(color = mutedColor)
                                    )
                                    Text(
                                        "${String.format(Locale.US, "%.0f", d.tempMinC)}°/${String.format(Locale.US, "%.0f", d.tempMaxC)}°",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium)
                                    )
                                    if (d.snowfallCm > 0f) {
                                        Text(
                                            "+${String.format(Locale.US, "%.0f", d.snowfallCm)}cm",
                                            style = MaterialTheme.typography.labelSmall.copy(color = primaryColor)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    bundle?.skiresortSnowReportUrl?.let { url ->
                        FilledTonalButton(
                            onClick = { openUrl(url) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.resort_btn_snow_report))
                        }
                    }
                }
            }
        }

        // Lift Pass Prices & Online Links
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.ConfirmationNumber, null, tint = AlpineOrange, modifier = Modifier.size(18.dp))
                    Text(
                        stringResource(R.string.resort_prices_header),
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = AlpineOrange,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
                Text(
                    resort.dayPassPrice?.let { localizedDayPassPrice(it) }
                        ?: stringResource(R.string.resort_prices_fallback),
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    stringResource(R.string.resort_prices_disclaimer),
                    style = MaterialTheme.typography.bodyMedium.copy(color = mutedColor)
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    bundle?.skiresortPricesUrl?.let { url ->
                        FilledTonalButton(
                            onClick = { openUrl(url) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.resort_btn_live_prices))
                        }
                    }
                    val web = bundle?.openSkiMap?.officialWebsite ?: resort.websiteUrl
                    if (!web.isNullOrBlank()) {
                        FilledTonalButton(
                            onClick = { openUrl(web) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.resort_btn_website))
                        }
                    }
                }
            }
        }

        // OpenSkiMap Run & Lift Breakdown
        val osm = bundle?.openSkiMap
        if (osm != null && (osm.totalRunKm > 0f || osm.totalLifts > 0)) {
            OpenSkiMapStatsCard(osm)
        } else if (resort.slopesKm != null || resort.liftsCount != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                resort.slopesKm?.let {
                    MetricCard(label = stringResource(R.string.resort_metric_slopes), value = "$it km", modifier = Modifier.weight(1f))
                }
                resort.liftsCount?.let {
                    MetricCard(label = stringResource(R.string.resort_metric_lifts), value = "$it", modifier = Modifier.weight(1f))
                }
            }
        }

        // Official Ski Resort Map
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.Map, null, tint = primaryColor, modifier = Modifier.size(18.dp))
                    Text(
                        stringResource(R.string.resort_map_header),
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = primaryColor,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }

                val pack = vectorPack
                val mapImg = bundle?.officialMapImageUrl
                if (pack != null && (pack.pistes.isNotEmpty() || pack.lifts.isNotEmpty())) {
                    ResortVectorMapPreview(
                        pack = pack,
                        onClick = { onViewOnMap(resort) },
                        skiedPisteKeys = resortCompletion?.skiedPisteKeys.orEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                    )
                } else if (!mapImg.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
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
                            Text(stringResource(R.string.resort_tap_to_zoom), style = MaterialTheme.typography.labelSmall.copy(color = Color.White))
                        }
                    }
                }

                val openSkiUrl = bundle?.openSkiMapUrl
                    ?: String.format(Locale.US, "https://openskimap.org/#13/%.4f/%.4f", resort.centroidLat, resort.centroidLon)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { openUrl(openSkiUrl) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("OpenSkiMap")
                    }
                    FilledTonalButton(
                        onClick = { onViewOnMap(resort) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.vector_map_open_interactive))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    bundle?.skiresortMapUrl?.let { url ->
                        FilledTonalButton(
                            onClick = { openUrl(url) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.resort_btn_trail_map))
                        }
                    }
                    bundle?.officialMapPageUrl?.let { url ->
                        if (url != bundle?.skiresortMapUrl) {
                            FilledTonalButton(
                                onClick = { openUrl(url) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("SkiMap.org")
                            }
                        }
                    }
                }
            }
        }

        // About (Wikipedia)
        bundle?.wikiSummary?.let { summary ->
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.resort_about_header),
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = primaryColor,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Text(summary, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun WeatherStat(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Column {
        Text(value, style = MaterialTheme.typography.titleMedium.copy(color = valueColor, fontWeight = FontWeight.Bold))
        Text(label, style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
    }
}

@Composable
private fun OpenSkiMapStatsCard(osm: OpenSkiMapDetails) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    stringResource(R.string.resort_osm_header),
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                )
                Text(
                    stringResource(R.string.resort_osm_totals, osm.totalRunKm, osm.totalLifts),
                    style = MaterialTheme.typography.labelMedium.copy(color = SuccessMint)
                )
            }

            // Proportional difficulty bar
            val total = osm.totalRunKm.coerceAtLeast(0.1f)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(50))
            ) {
                if (osm.green.lengthKm > 0f) {
                    Box(Modifier.weight(osm.green.lengthKm / total).fillMaxSize().background(PisteGreen))
                }
                if (osm.blue.lengthKm > 0f) {
                    Box(Modifier.weight(osm.blue.lengthKm / total).fillMaxSize().background(PisteBlue))
                }
                if (osm.red.lengthKm > 0f) {
                    Box(Modifier.weight(osm.red.lengthKm / total).fillMaxSize().background(PisteRed))
                }
                if (osm.black.lengthKm > 0f) {
                    Box(Modifier.weight(osm.black.lengthKm / total).fillMaxSize().background(PisteBlack))
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                DiffCount(stringResource(R.string.piste_green), osm.green.count, osm.green.lengthKm, PisteGreen)
                DiffCount(stringResource(R.string.piste_blue), osm.blue.count, osm.blue.lengthKm, PisteBlue)
                DiffCount(stringResource(R.string.piste_red), osm.red.count, osm.red.lengthKm, PisteRed)
                DiffCount(stringResource(R.string.piste_black), osm.black.count, osm.black.lengthKm, PisteBlack)
            }
        }
    }
}

@Composable
private fun DiffCount(label: String, count: Int, km: Float, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$count", style = MaterialTheme.typography.titleMedium.copy(color = color, fontWeight = FontWeight.Bold))
        Text(
            "$label · ${String.format(Locale.US, "%.0f", km)}km",
            style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
        )
    }
}
