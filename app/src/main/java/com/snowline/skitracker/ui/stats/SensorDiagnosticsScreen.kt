package com.snowline.skitracker.ui.stats

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.snowline.skitracker.R
import com.snowline.skitracker.service.LiveTrackingState
import com.snowline.skitracker.ui.theme.ColdWarningAmber
import com.snowline.skitracker.ui.theme.SuccessMint
import com.snowline.skitracker.util.localizedPowerProfile
import java.util.Locale

@Composable
fun SensorDiagnosticsScreen(
    liveState: LiveTrackingState,
    resortCountIndexed: Int,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val h = liveState.sensorHealth

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
            }
            Text(stringResource(R.string.diag_title), style = MaterialTheme.typography.titleLarge)
        }

        DiagCard(stringResource(R.string.diag_card_gnss)) {
            DiagRow(stringResource(R.string.diag_satellites), "${h.gnssSatellitesUsed} / ${h.gnssSatellitesVisible}")
            DiagRow(stringResource(R.string.diag_horizontal_accuracy), if (h.gnssAccuracyM.isNaN()) "--" else String.format(Locale.US, "±%.1f m", h.gnssAccuracyM))
            DiagRow(stringResource(R.string.diag_geoid_offset), String.format(Locale.US, "%.1f m", h.geoidOffsetM))
            DiagRow(stringResource(R.string.diag_gnss_interval), "${h.activeGnssIntervalMs} ms (${localizedPowerProfile(liveState.powerProfileName)})")
            DiagRow(stringResource(R.string.diag_rejected_fixes), "${h.rejectedFixesCount}")
        }

        DiagCard(stringResource(R.string.diag_card_baro)) {
            DiagRow(
                stringResource(R.string.diag_hw_baro),
                stringResource(if (h.hasBarometer) R.string.diag_available else R.string.diag_baro_fallback),
                if (h.hasBarometer) SuccessMint else ColdWarningAmber
            )
            DiagRow(stringResource(R.string.diag_pressure), if (h.baroPressureHpa.isNaN()) "--" else String.format(Locale.US, "%.2f hPa", h.baroPressureHpa))
            DiagRow(stringResource(R.string.diag_sea_level_p0), String.format(Locale.US, "%.2f hPa", h.seaLevelPressureHpa))
            DiagRow(stringResource(R.string.diag_fused_alt), if (h.fusedAltitudeM.isNaN()) "--" else String.format(Locale.US, "%.1f m", h.fusedAltitudeM))
        }

        DiagCard(stringResource(R.string.diag_card_imu)) {
            DiagRow(stringResource(R.string.diag_rot_vector), boolText(h.hasRotationVector), boolColor(h.hasRotationVector))
            DiagRow(stringResource(R.string.diag_gyroscope), boolText(h.hasGyroscope), boolColor(h.hasGyroscope))
            DiagRow(stringResource(R.string.diag_sig_motion), boolText(h.hasSignificantMotion), boolColor(h.hasSignificantMotion))
            DiagRow(stringResource(R.string.diag_vibration), String.format(Locale.US, "%.2f m/s²", h.imuVibrationRms))
            DiagRow(stringResource(R.string.diag_lateral_g), String.format(Locale.US, "%.2f G", h.imuLateralG))
        }

        DiagCard(stringResource(R.string.diag_card_mag)) {
            DiagRow(stringResource(R.string.diag_compass_norm), String.format(Locale.US, "%.1f µT", h.magneticFieldUt))
            DiagRow(
                stringResource(R.string.diag_mag_interference),
                stringResource(if (h.magneticInterference) R.string.diag_mag_lift_detected else R.string.diag_mag_clean),
                if (h.magneticInterference) ColdWarningAmber else SuccessMint
            )
            DiagRow(
                stringResource(R.string.diag_battery_level),
                "${h.batteryPercent}%" + if (h.isCharging) stringResource(R.string.diag_charging_suffix) else ""
            )
            DiagRow(
                stringResource(R.string.diag_battery_temp),
                String.format(Locale.US, "%.1f °C", h.batteryTempC),
                if (h.batteryTempC <= 2f) ColdWarningAmber else SuccessMint
            )
            DiagRow(
                stringResource(R.string.diag_resort_index),
                stringResource(R.string.diag_resorts_loaded, resortCountIndexed),
                MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun DiagCard(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                title.uppercase(),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            )
            content()
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
        Text(value, style = MaterialTheme.typography.labelLarge.copy(color = valueColor))
    }
}

@Composable
private fun boolText(ok: Boolean) = stringResource(if (ok) R.string.diag_available else R.string.diag_missing)
private fun boolColor(ok: Boolean) = if (ok) SuccessMint else ColdWarningAmber
