package com.snowline.skitracker.ui.settings

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.snowline.skitracker.BuildConfig
import com.snowline.skitracker.R
import com.snowline.skitracker.data.AppLanguage
import com.snowline.skitracker.data.AppPreferences
import com.snowline.skitracker.data.ThemeMode
import com.snowline.skitracker.data.UnitSystem
import com.snowline.skitracker.sensors.BatteryOptimizationHelper
import com.snowline.skitracker.ui.theme.ColdWarningAmber
import com.snowline.skitracker.ui.theme.SnowlineTheme
import com.snowline.skitracker.ui.theme.SuccessMint

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    prefs: AppPreferences,
    sessionCount: Int,
    isExportingBackup: Boolean,
    onUpdatePrefs: ((AppPreferences) -> AppPreferences) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onExportFullBackup: () -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isBatteryUnrestricted by remember {
        mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context))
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

    Column(modifier = modifier.fillMaxSize()) {
        if (onBack != null) {
            // Material 3 Top Bar (when pushed as sub-route)
            Surface(
                color = MaterialTheme.colorScheme.surface,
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
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        } else {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Section 1: Language & Appearance
            SectionHeader(stringResource(R.string.settings_section_language_appearance))
            SettingsCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(stringResource(R.string.settings_language_title), style = MaterialTheme.typography.bodyLarge)
                }
                Text(
                    stringResource(R.string.settings_language_subtitle),
                    style = MaterialTheme.typography.bodyMedium.copy(color = mutedColor)
                )
                Spacer(Modifier.height(10.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    AppLanguage.entries.forEachIndexed { index, lang ->
                        val label = if (lang == AppLanguage.SYSTEM) {
                            stringResource(R.string.settings_language_system)
                        } else {
                            lang.nativeLabel
                        }
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = AppLanguage.entries.size
                            ),
                            onClick = { onLanguageChange(lang) },
                            selected = prefs.appLanguage == lang,
                            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Spacer(Modifier.height(12.dp))

                Text(stringResource(R.string.settings_appearance_title), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.settings_appearance_subtitle),
                    style = MaterialTheme.typography.bodyMedium.copy(color = mutedColor)
                )
                Spacer(Modifier.height(10.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    ThemeMode.entries.forEachIndexed { index, mode ->
                        val label = when (mode) {
                            ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
                            ThemeMode.LIGHT -> stringResource(R.string.theme_light)
                            ThemeMode.DARK -> stringResource(R.string.theme_dark)
                        }
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = ThemeMode.entries.size
                            ),
                            onClick = { onUpdatePrefs { it.copy(themeMode = mode) } },
                            selected = prefs.themeMode == mode,
                            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                SettingToggleRow(
                    title = stringResource(R.string.settings_dynamic_color_title),
                    subtitle = stringResource(R.string.settings_dynamic_color_subtitle),
                    checked = prefs.dynamicColorEnabled,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(dynamicColorEnabled = v) } }
                )
            }

            // Section 2: Units & Tracking
            SectionHeader(stringResource(R.string.settings_section_units_tracking))
            SettingsCard {
                SettingToggleRow(
                    title = stringResource(R.string.settings_imperial_title),
                    subtitle = stringResource(R.string.settings_imperial_subtitle),
                    checked = prefs.unitSystem == UnitSystem.IMPERIAL,
                    onCheckedChange = { imp ->
                        onUpdatePrefs {
                            it.copy(unitSystem = if (imp) UnitSystem.IMPERIAL else UnitSystem.METRIC)
                        }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(context) }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_battery_title), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (isBatteryUnrestricted) stringResource(R.string.settings_battery_unrestricted)
                            else stringResource(R.string.settings_battery_optimized),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = if (isBatteryUnrestricted) SuccessMint else ColdWarningAmber
                            )
                        )
                    }
                    Text(
                        if (isBatteryUnrestricted) stringResource(R.string.action_ok)
                        else stringResource(R.string.action_fix),
                        style = MaterialTheme.typography.labelLarge.copy(
                            color = if (isBatteryUnrestricted) SuccessMint else ColdWarningAmber,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                SettingToggleRow(
                    title = stringResource(R.string.settings_drive_protection_title),
                    subtitle = stringResource(R.string.settings_drive_protection_subtitle),
                    checked = prefs.driveProtectionEnabled,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(driveProtectionEnabled = v) } }
                )
                SettingToggleRow(
                    title = stringResource(R.string.settings_cold_eco_title),
                    subtitle = stringResource(R.string.settings_cold_eco_subtitle),
                    checked = prefs.coldEcoModeEnabled,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(coldEcoModeEnabled = v) } }
                )
                SettingToggleRow(
                    title = stringResource(R.string.settings_volume_shortcut_title),
                    subtitle = stringResource(R.string.settings_volume_shortcut_subtitle),
                    checked = prefs.volumeButtonShortcut,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(volumeButtonShortcut = v) } }
                )
                SettingToggleRow(
                    title = stringResource(R.string.settings_fall_alert_title),
                    subtitle = stringResource(R.string.settings_fall_alert_subtitle),
                    checked = prefs.fallDetectionEnabled,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(fallDetectionEnabled = v) } }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenDiagnostics)
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Rounded.Sensors, contentDescription = null, tint = primaryColor)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_diagnostics_title), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.settings_diagnostics_subtitle),
                            style = MaterialTheme.typography.bodyMedium.copy(color = mutedColor)
                        )
                    }
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = mutedColor)
                }
            }

            // Section 3: Data & Backup
            SectionHeader(stringResource(R.string.settings_section_backup))
            SettingsCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.settings_backup_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(
                            R.string.settings_backup_desc,
                            sessionCount,
                            prefs.bookmarkedResortIds.size
                        ),
                        style = MaterialTheme.typography.bodyMedium.copy(color = mutedColor)
                    )
                    if (isExportingBackup) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    FilledTonalButton(
                        onClick = onExportFullBackup,
                        enabled = sessionCount > 0 && !isExportingBackup,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Archive, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (isExportingBackup) stringResource(R.string.settings_backup_building)
                            else stringResource(R.string.settings_backup_export)
                        )
                    }
                }
            }

            // Section 4: About
            SectionHeader(stringResource(R.string.settings_section_about))
            SettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.settings_about_tagline),
                            style = MaterialTheme.typography.bodySmall.copy(color = mutedColor)
                        )
                    }
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelLarge.copy(color = primaryColor)
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium.copy(
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold
        ),
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            content()
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0B1219)
@Composable
private fun SettingsDarkPreview() {
    SnowlineTheme(themeMode = ThemeMode.DARK) {
        SettingsScreen(
            prefs = AppPreferences(),
            sessionCount = 6,
            isExportingBackup = false,
            onUpdatePrefs = {},
            onLanguageChange = {},
            onOpenDiagnostics = {},
            onExportFullBackup = {},
            onBack = {}
        )
    }
}
