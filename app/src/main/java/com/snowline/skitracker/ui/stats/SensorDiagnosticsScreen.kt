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
import com.snowline.skitracker.ui.theme.GlacierCyan
import com.snowline.skitracker.ui.theme.MistGray
import com.snowline.skitracker.ui.theme.SuccessMint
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
            DiagRow("Satellites used / visible", "${h.gnssSatellitesUsed} / ${h.gnssSatellitesVisible}")
            DiagRow("Horizontal accuracy", if (h.gnssAccuracyM.isNaN()) "--" else String.format(Locale.US, "±%.1f m", h.gnssAccuracyM))
            DiagRow("WGS84 -> MSL geoid offset", String.format(Locale.US, "%.1f m", h.geoidOffsetM))
            DiagRow("Active GNSS interval", "${h.activeGnssIntervalMs} ms (${liveState.powerProfileName})")
            DiagRow("Rejected multipath spikes", "${h.rejectedFixesCount}")
        }

        DiagCard(stringResource(R.string.diag_card_baro)) {
            DiagRow("Hardware barometer", if (h.hasBarometer) "Available" else "Fallback (GNSS Kalman)", if (h.hasBarometer) SuccessMint else ColdWarningAmber)
            DiagRow("Current pressure", if (h.baroPressureHpa.isNaN()) "--" else String.format(Locale.US, "%.2f hPa", h.baroPressureHpa))
            DiagRow("Adaptive sea-level p₀", String.format(Locale.US, "%.2f hPa", h.seaLevelPressureHpa))
            DiagRow("Fused MSL altitude", if (h.fusedAltitudeM.isNaN()) "--" else String.format(Locale.US, "%.1f m", h.fusedAltitudeM))
        }

        DiagCard(stringResource(R.string.diag_card_imu)) {
            DiagRow("Rotation vector", boolText(h.hasRotationVector), boolColor(h.hasRotationVector))
            DiagRow("Gyroscope", boolText(h.hasGyroscope), boolColor(h.hasGyroscope))
            DiagRow("Significant motion wake", boolText(h.hasSignificantMotion), boolColor(h.hasSignificantMotion))
            DiagRow("Vibration RMS (2s)", String.format(Locale.US, "%.2f m/s²", h.imuVibrationRms))
            DiagRow("Lateral turn G-force", String.format(Locale.US, "%.2f G", h.imuLateralG))
        }

        DiagCard(stringResource(R.string.diag_card_mag)) {
            DiagRow("Compass norm", String.format(Locale.US, "%.1f µT", h.magneticFieldUt))
            DiagRow(
                "Magnetic interference",
                if (h.magneticInterference) "Lift/pole detected" else "Clean",
                if (h.magneticInterference) ColdWarningAmber else SuccessMint
            )
            DiagRow("Battery level", "${h.batteryPercent}%" + if (h.isCharging) " (Charging)" else "")
            DiagRow(
                "Battery temperature",
                String.format(Locale.US, "%.1f °C", h.batteryTempC),
                if (h.batteryTempC <= 2f) ColdWarningAmber else SuccessMint
            )
            DiagRow("Offline ski resort index", "$resortCountIndexed resorts loaded", MaterialTheme.colorScheme.primary)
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

private fun boolText(ok: Boolean) = if (ok) "Available" else "Missing"
private fun boolColor(ok: Boolean) = if (ok) SuccessMint else ColdWarningAmber
