package com.snowline.skitracker.util

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.snowline.engine.model.LiftType
import com.snowline.engine.model.PisteDifficulty
import com.snowline.skitracker.R
import com.snowline.skitracker.data.SnowQuality
import com.snowline.skitracker.data.WeatherCondition
import com.snowline.skitracker.data.WeatherSource
import java.util.Locale

/**
 * Maps canonical engine/API enums and stored English metadata strings to localized
 * Android string resources so stored SQLite/backup values remain language-independent.
 */
object LocalizedLabels {

    fun weatherCondition(context: Context, condition: WeatherCondition): String = context.getString(
        when (condition) {
            WeatherCondition.CLEAR -> R.string.weather_cond_clear
            WeatherCondition.PARTLY_CLOUDY -> R.string.weather_cond_partly_cloudy
            WeatherCondition.OVERCAST -> R.string.weather_cond_overcast
            WeatherCondition.FOG -> R.string.weather_cond_fog
            WeatherCondition.DRIZZLE -> R.string.weather_cond_drizzle
            WeatherCondition.RAIN -> R.string.weather_cond_rain
            WeatherCondition.SNOWING -> R.string.weather_cond_snowing
            WeatherCondition.SHOWERS -> R.string.weather_cond_showers
            WeatherCondition.SNOW_SHOWERS -> R.string.weather_cond_snow_showers
            WeatherCondition.THUNDERSTORM -> R.string.weather_cond_thunderstorm
            WeatherCondition.VARIABLE -> R.string.weather_cond_variable
        }
    )

    fun snowQuality(context: Context, quality: SnowQuality): String = context.getString(
        when (quality) {
            SnowQuality.COLD_DRY -> R.string.snow_quality_cold_dry
            SnowQuality.FIRM_SUMMIT_SOFT_BASE -> R.string.snow_quality_firm_soft
            SnowQuality.WARM_SPRING -> R.string.snow_quality_warm_spring
            SnowQuality.PACKED_WINTER -> R.string.snow_quality_packed_winter
        }
    )

    fun weatherSource(context: Context, source: WeatherSource): String = context.getString(
        when (source) {
            WeatherSource.BLENDED -> R.string.weather_source_blended
            WeatherSource.MET_NORWAY -> R.string.weather_source_met_no
            WeatherSource.OPEN_METEO -> R.string.weather_source_open_meteo
        }
    )

    fun resortStatus(context: Context, status: String?): String? {
        val raw = status?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when (raw.lowercase(Locale.US)) {
            "operating" -> context.getString(R.string.resort_status_operating)
            "closed" -> context.getString(R.string.resort_status_closed)
            "disused" -> context.getString(R.string.resort_status_disused)
            "planned" -> context.getString(R.string.resort_status_planned)
            else -> raw.replaceFirstChar { it.uppercase() }
        }
    }

    fun country(context: Context, country: String): String {
        val key = country.trim().lowercase(Locale.US)
        val resId = when (key) {
            "andorra" -> R.string.country_andorra
            "argentina" -> R.string.country_argentina
            "australia" -> R.string.country_australia
            "austria" -> R.string.country_austria
            "canada" -> R.string.country_canada
            "chile" -> R.string.country_chile
            "china" -> R.string.country_china
            "finland" -> R.string.country_finland
            "france" -> R.string.country_france
            "germany" -> R.string.country_germany
            "italy" -> R.string.country_italy
            "japan" -> R.string.country_japan
            "new zealand" -> R.string.country_new_zealand
            "norway" -> R.string.country_norway
            "spain" -> R.string.country_spain
            "sweden" -> R.string.country_sweden
            "switzerland" -> R.string.country_switzerland
            "usa", "united states" -> R.string.country_usa
            "global" -> R.string.country_global
            else -> return country
        }
        return context.getString(resId)
    }

    fun dayPassPrice(context: Context, raw: String): String =
        raw
            .replace("/ day", context.getString(R.string.price_per_day))
            .replace("(est.)", context.getString(R.string.price_est_parens))
            .replace(Regex("\\best\\."), context.getString(R.string.price_est_word))

    fun snowCondition(context: Context, raw: String): String {
        val resId = when (raw.trim().lowercase(Locale.US)) {
            "powder" -> R.string.snow_powder
            "groomed" -> R.string.snow_groomed
            "packed" -> R.string.snow_packed
            "icy" -> R.string.snow_icy
            "spring" -> R.string.snow_spring
            "variable" -> R.string.snow_variable
            "wet" -> R.string.snow_wet
            "hard pack", "hardpack" -> R.string.snow_hard_pack
            else -> return raw
        }
        return context.getString(resId)
    }

    fun activityType(context: Context, raw: String): String {
        val resId = when (raw.trim().lowercase(Locale.US)) {
            "skiing" -> R.string.activity_skiing
            "snowboarding" -> R.string.activity_snowboarding
            "touring" -> R.string.activity_touring
            "cross country", "cross-country" -> R.string.activity_cross_country
            "snowshoeing" -> R.string.activity_snowshoeing
            else -> return raw
        }
        return context.getString(resId)
    }

    fun weatherTag(context: Context, raw: String): String {
        val resId = when (raw.trim().lowercase(Locale.US)) {
            "sunny" -> R.string.weather_sunny
            "partly cloudy" -> R.string.weather_partly_cloudy
            "cloudy" -> R.string.weather_cloudy
            "snowing" -> R.string.weather_snowing
            "foggy" -> R.string.weather_foggy
            "rainy" -> R.string.weather_rainy
            "windy" -> R.string.weather_windy
            else -> return raw
        }
        return context.getString(resId)
    }

    fun resortDisplayName(context: Context, raw: String): String {
        val trimmed = raw.trim()
        return when {
            trimmed.equals("Backcountry", ignoreCase = true) ->
                context.getString(R.string.resort_backcountry)
            trimmed.startsWith("Backcountry (near ", ignoreCase = true) && trimmed.endsWith(")") -> {
                val near = trimmed.substringAfter("near ", "").removeSuffix(")").trim()
                if (near.isNotEmpty()) context.getString(R.string.resort_backcountry_near, near)
                else context.getString(R.string.resort_backcountry)
            }
            trimmed.equals("Detecting...", ignoreCase = true) || trimmed.equals("Detecting…", ignoreCase = true) ->
                context.getString(R.string.resort_detecting)
            else -> raw
        }
    }

    fun pisteDifficulty(context: Context, difficulty: PisteDifficulty): String = context.getString(
        when (difficulty) {
            PisteDifficulty.NOVICE -> R.string.piste_green
            PisteDifficulty.EASY -> R.string.piste_blue
            PisteDifficulty.INTERMEDIATE -> R.string.piste_red
            PisteDifficulty.ADVANCED -> R.string.piste_black
            PisteDifficulty.FREERIDE -> R.string.piste_freeride
            PisteDifficulty.UNKNOWN -> R.string.piste_unknown
        }
    )

    fun liftType(context: Context, liftType: LiftType?): String = context.getString(
        when (liftType) {
            LiftType.GONDOLA -> R.string.lift_gondola
            LiftType.CHAIR_LIFT -> R.string.lift_chairlift
            LiftType.CABLE_CAR -> R.string.lift_cable_car
            LiftType.FUNITEL -> R.string.lift_funitel
            LiftType.T_BAR -> R.string.lift_t_bar
            LiftType.PLATTER -> R.string.lift_platter
            LiftType.MAGIC_CARPET -> R.string.lift_magic_carpet
            LiftType.UNKNOWN, null -> R.string.lift_generic
        }
    )

    fun powerProfile(context: Context, raw: String): String {
        val resId = when (raw.trim().lowercase(Locale.US)) {
            "cold eco" -> R.string.power_cold_eco
            "active skiing" -> R.string.power_active_skiing
            "lift eco" -> R.string.power_lift_eco
            "lift cruise" -> R.string.power_lift_cruise
            "transit eco" -> R.string.power_transit_eco
            "transit" -> R.string.power_transit
            "auto-pause" -> R.string.power_auto_pause
            "standby" -> R.string.power_standby
            else -> return raw
        }
        return context.getString(resId)
    }
}

@Composable
fun localizedWeatherCondition(condition: WeatherCondition): String =
    LocalizedLabels.weatherCondition(LocalContext.current, condition)

@Composable
fun localizedSnowQuality(quality: SnowQuality): String =
    LocalizedLabels.snowQuality(LocalContext.current, quality)

@Composable
fun localizedWeatherSource(source: WeatherSource): String =
    LocalizedLabels.weatherSource(LocalContext.current, source)

@Composable
fun localizedResortStatus(status: String?): String? =
    LocalizedLabels.resortStatus(LocalContext.current, status)

@Composable
fun localizedCountry(country: String): String =
    LocalizedLabels.country(LocalContext.current, country)

@Composable
fun localizedDayPassPrice(raw: String): String =
    LocalizedLabels.dayPassPrice(LocalContext.current, raw)

@Composable
fun localizedSnowCondition(raw: String): String =
    LocalizedLabels.snowCondition(LocalContext.current, raw)

@Composable
fun localizedActivityType(raw: String): String =
    LocalizedLabels.activityType(LocalContext.current, raw)

@Composable
fun localizedWeatherTag(raw: String): String =
    LocalizedLabels.weatherTag(LocalContext.current, raw)

@Composable
fun localizedPowerProfile(raw: String): String =
    LocalizedLabels.powerProfile(LocalContext.current, raw)

@Composable
fun localizedResortDisplayName(raw: String): String =
    LocalizedLabels.resortDisplayName(LocalContext.current, raw)

@Composable
fun localizedPisteDifficulty(difficulty: PisteDifficulty): String =
    LocalizedLabels.pisteDifficulty(LocalContext.current, difficulty)

@Composable
fun localizedLiftType(liftType: LiftType?): String =
    LocalizedLabels.liftType(LocalContext.current, liftType)
