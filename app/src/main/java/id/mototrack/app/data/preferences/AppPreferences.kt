package id.mototrack.app.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import id.mototrack.app.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "mototrack_settings")

enum class MapProvider(val code: String, val displayName: String) {
    OSM("OSM", "OpenStreetMap + OSRM (Gratis)"),
    GOOGLE("GOOGLE", "Google Maps + Roads API");

    companion object {
        fun fromCode(code: String?): MapProvider =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: OSM
    }
}

enum class BasemapStyle(val code: String, val label: String) {
    OSM_DARK("OSM_DARK", "OSM Gelap"),
    OPENFREEMAP_LIBERTY("LIBERTY", "OpenFreeMap Liberty"),
    SATELLITE("SATELLITE", "Satelit"),
    OSM_LIGHT("OSM_LIGHT", "OSM Terang"),
    CANVAS("CANVAS", "Kanvas Offline");

    companion object {
        fun fromCode(code: String?): BasemapStyle =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: OSM_DARK
    }
}

enum class BatteryMode(val code: String, val displayName: String, val shortLabel: String) {
    BALANCED_TOURING("TOURING", "Hemat Baterai / Touring ★", "Hemat"),
    HIGH_PRECISION("PRECISE", "Presisi Tinggi (1,5 dtk)", "Presisi");

    companion object {
        fun fromCode(code: String?): BatteryMode =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: BALANCED_TOURING
    }
}

enum class MotorType(val code: String, val displayName: String, val efficiencyMultiplier: Double) {
    MATIC("MATIC", "Matic (CVT)", 0.94),
    BEBEK("BEBEK", "Bebek (Underbone)", 1.08),
    SPORT("SPORT", "Sport / Naked", 1.00),
    TRAIL("TRAIL", "Trail / Adventure", 0.92),
    TOURING("TOURING", "Touring / Cruiser", 0.96);

    companion object {
        fun fromCode(code: String?): MotorType =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: MATIC
    }
}

enum class MotorCondition(val code: String, val displayName: String, val efficiencyMultiplier: Double) {
    PRIMA("PRIMA", "Prima (Baru Servis)", 1.06),
    NORMAL("NORMAL", "Normal (Harian)", 1.00),
    KURANG_PRIMA("BOROS", "Kurang Prima / Agak Boros", 0.87);

    companion object {
        fun fromCode(code: String?): MotorCondition =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: NORMAL
    }
}

enum class FuelType(val code: String, val displayName: String, val defaultPriceIdr: Int) {
    PERTALITE("PERTALITE", "Pertalite (RON 90)", 10_000),
    PERTAMAX("PERTAMAX", "Pertamax (RON 92)", 15_950),
    PERTAMAX_GREEN("GREEN95", "Pertamax Green 95", 19_150),
    PERTAMAX_TURBO("TURBO", "Pertamax Turbo (RON 98)", 19_600),
    CUSTOM("CUSTOM", "Custom", 15_950);

    companion object {
        fun fromCode(code: String?): FuelType =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: PERTAMAX
    }
}

data class UserSettings(
    val mapProvider: MapProvider = MapProvider.OSM,
    val basemapStyle: BasemapStyle = BasemapStyle.OSM_DARK,
    val osmDarkTiles: Boolean = true,
    val batteryMode: BatteryMode = BatteryMode.BALANCED_TOURING,
    val motorType: MotorType = MotorType.MATIC,
    val motorCc: Int = 150,
    val motorCondition: MotorCondition = MotorCondition.NORMAL,
    val customKmPerLiter: Double = 0.0, // >0 overrides automatic motor profile
    val fuelType: FuelType = FuelType.PERTAMAX,
    val fuelPriceIdr: Int = 15_950, // Verified Dec 2026 Pertamax DKI/PBBKB 5%
    val fuelPriceUpdatedMonth: String = "2026-12",
    val fuelPriceLastCheckedMs: Long = 0L,
    val fuelPriceSourceNote: String = "Tarif acuan Pertamina Des 2026",
    val autoCheckFuelPriceMonthly: Boolean = true,
    val runtimeGoogleApiKey: String = "",
    val minStopDurationSeconds: Int = 120,
    val stopRadiusMeters: Int = 25,
    val autoSnapToRoad: Boolean = true,
    val defaultTimeZoneMinutes: Int = 10,
    val preferOfflineCanvas: Boolean = false
) {
    val buildTimeApiKey: String get() = BuildConfig.MAPS_API_KEY.trim()

    val effectiveRoadsApiKey: String
        get() = runtimeGoogleApiKey.trim().ifEmpty { buildTimeApiKey }

    val hasAnyGoogleApiKey: Boolean
        get() = effectiveRoadsApiKey.isNotEmpty()

    val canAutoSnapToRoad: Boolean
        get() = mapProvider == MapProvider.OSM || hasAnyGoogleApiKey

    val isFuelPriceStaleForCurrentMonth: Boolean
        get() = fuelPriceUpdatedMonth != currentYearMonth()
}

fun currentYearMonth(): String = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM"))

class AppPreferences(private val context: Context) {

    private object Keys {
        val MAP_PROVIDER = stringPreferencesKey("map_provider")
        val BASEMAP_STYLE = stringPreferencesKey("basemap_style")
        val OSM_DARK_TILES = booleanPreferencesKey("osm_dark_tiles")
        val BATTERY_MODE = stringPreferencesKey("battery_mode")
        val MOTOR_TYPE = stringPreferencesKey("motor_type")
        val MOTOR_CC = intPreferencesKey("motor_cc")
        val MOTOR_CONDITION = stringPreferencesKey("motor_condition")
        val CUSTOM_KM_PER_LITER = doublePreferencesKey("custom_km_per_liter")
        val FUEL_TYPE = stringPreferencesKey("fuel_type")
        val FUEL_PRICE_IDR = intPreferencesKey("fuel_price_idr")
        val FUEL_PRICE_UPDATED_MONTH = stringPreferencesKey("fuel_price_updated_month")
        val FUEL_PRICE_LAST_CHECKED_MS = longPreferencesKey("fuel_price_last_checked_ms")
        val FUEL_PRICE_SOURCE_NOTE = stringPreferencesKey("fuel_price_source_note")
        val AUTO_CHECK_FUEL_MONTHLY = booleanPreferencesKey("auto_check_fuel_monthly")
        val GOOGLE_API_KEY = stringPreferencesKey("google_api_key")
        val MIN_STOP_SECONDS = intPreferencesKey("min_stop_duration_seconds")
        val STOP_RADIUS_METERS = intPreferencesKey("stop_radius_meters")
        val AUTO_SNAP_TO_ROAD = booleanPreferencesKey("auto_snap_to_road")
        val DEFAULT_TIME_ZONE_MINUTES = intPreferencesKey("default_time_zone_minutes")
        val PREFER_OFFLINE_CANVAS = booleanPreferencesKey("prefer_offline_canvas")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        val rawDark = prefs[Keys.OSM_DARK_TILES] ?: true
        val savedStyle = prefs[Keys.BASEMAP_STYLE]?.let { BasemapStyle.fromCode(it) }
            ?: if (rawDark) BasemapStyle.OSM_DARK else BasemapStyle.OSM_LIGHT
        val fuelType = FuelType.fromCode(prefs[Keys.FUEL_TYPE])
        UserSettings(
            mapProvider = MapProvider.fromCode(prefs[Keys.MAP_PROVIDER]),
            basemapStyle = savedStyle,
            osmDarkTiles = savedStyle == BasemapStyle.OSM_DARK,
            batteryMode = BatteryMode.fromCode(prefs[Keys.BATTERY_MODE]),
            motorType = MotorType.fromCode(prefs[Keys.MOTOR_TYPE]),
            motorCc = (prefs[Keys.MOTOR_CC] ?: 150).coerceIn(50, 1500),
            motorCondition = MotorCondition.fromCode(prefs[Keys.MOTOR_CONDITION]),
            customKmPerLiter = (prefs[Keys.CUSTOM_KM_PER_LITER] ?: 0.0).coerceIn(0.0, 120.0),
            fuelType = fuelType,
            fuelPriceIdr = (prefs[Keys.FUEL_PRICE_IDR] ?: fuelType.defaultPriceIdr).coerceIn(1_000, 100_000),
            fuelPriceUpdatedMonth = prefs[Keys.FUEL_PRICE_UPDATED_MONTH] ?: "2026-12",
            fuelPriceLastCheckedMs = prefs[Keys.FUEL_PRICE_LAST_CHECKED_MS] ?: 0L,
            fuelPriceSourceNote = prefs[Keys.FUEL_PRICE_SOURCE_NOTE] ?: "Tarif acuan Pertamina Des 2026",
            autoCheckFuelPriceMonthly = prefs[Keys.AUTO_CHECK_FUEL_MONTHLY] ?: true,
            runtimeGoogleApiKey = prefs[Keys.GOOGLE_API_KEY].orEmpty(),
            minStopDurationSeconds = (prefs[Keys.MIN_STOP_SECONDS] ?: 120).coerceIn(15, 900),
            stopRadiusMeters = (prefs[Keys.STOP_RADIUS_METERS] ?: 25).coerceIn(15, 50),
            autoSnapToRoad = prefs[Keys.AUTO_SNAP_TO_ROAD] ?: true,
            defaultTimeZoneMinutes = (prefs[Keys.DEFAULT_TIME_ZONE_MINUTES] ?: 10).coerceIn(5, 30),
            preferOfflineCanvas = prefs[Keys.PREFER_OFFLINE_CANVAS] ?: false
        )
    }

    suspend fun getCurrentSettings(): UserSettings = settingsFlow.first()

    suspend fun setMapProvider(provider: MapProvider) {
        context.dataStore.edit { it[Keys.MAP_PROVIDER] = provider.code }
    }

    suspend fun setBasemapStyle(style: BasemapStyle) {
        context.dataStore.edit {
            it[Keys.BASEMAP_STYLE] = style.code
            it[Keys.OSM_DARK_TILES] = (style == BasemapStyle.OSM_DARK)
            it[Keys.PREFER_OFFLINE_CANVAS] = (style == BasemapStyle.CANVAS)
        }
    }

    suspend fun setOsmDarkTiles(dark: Boolean) {
        setBasemapStyle(if (dark) BasemapStyle.OSM_DARK else BasemapStyle.OSM_LIGHT)
    }

    suspend fun setBatteryMode(mode: BatteryMode) {
        context.dataStore.edit { it[Keys.BATTERY_MODE] = mode.code }
    }

    suspend fun setMotorType(type: MotorType) {
        context.dataStore.edit { it[Keys.MOTOR_TYPE] = type.code }
    }

    suspend fun setMotorCc(cc: Int) {
        context.dataStore.edit { it[Keys.MOTOR_CC] = cc.coerceIn(50, 1500) }
    }

    suspend fun setMotorCondition(condition: MotorCondition) {
        context.dataStore.edit { it[Keys.MOTOR_CONDITION] = condition.code }
    }

    suspend fun setCustomKmPerLiter(kmPerLiter: Double) {
        context.dataStore.edit { it[Keys.CUSTOM_KM_PER_LITER] = kmPerLiter.coerceIn(0.0, 120.0) }
    }

    suspend fun setFuelType(type: FuelType, applyDefaultPrice: Boolean = true) {
        context.dataStore.edit {
            it[Keys.FUEL_TYPE] = type.code
            if (applyDefaultPrice && type != FuelType.CUSTOM) {
                it[Keys.FUEL_PRICE_IDR] = type.defaultPriceIdr
                it[Keys.FUEL_PRICE_UPDATED_MONTH] = currentYearMonth()
                it[Keys.FUEL_PRICE_SOURCE_NOTE] = "Default acuan ${type.displayName}"
            }
        }
    }

    suspend fun setFuelPrice(priceIdr: Int, sourceNote: String = "Diatur manual") {
        context.dataStore.edit {
            it[Keys.FUEL_PRICE_IDR] = priceIdr.coerceIn(1_000, 100_000)
            it[Keys.FUEL_PRICE_UPDATED_MONTH] = currentYearMonth()
            it[Keys.FUEL_PRICE_LAST_CHECKED_MS] = System.currentTimeMillis()
            it[Keys.FUEL_PRICE_SOURCE_NOTE] = sourceNote
        }
    }

    suspend fun markFuelPriceChecked(sourceNote: String, newPriceIdr: Int? = null) {
        context.dataStore.edit {
            if (newPriceIdr != null) {
                it[Keys.FUEL_PRICE_IDR] = newPriceIdr.coerceIn(1_000, 100_000)
                it[Keys.FUEL_PRICE_UPDATED_MONTH] = currentYearMonth()
            }
            it[Keys.FUEL_PRICE_LAST_CHECKED_MS] = System.currentTimeMillis()
            it[Keys.FUEL_PRICE_SOURCE_NOTE] = sourceNote
        }
    }

    suspend fun setAutoCheckFuelPriceMonthly(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_CHECK_FUEL_MONTHLY] = enabled }
    }

    suspend fun setGoogleApiKey(key: String) {
        context.dataStore.edit { it[Keys.GOOGLE_API_KEY] = key.trim() }
    }

    suspend fun setMinStopDurationSeconds(seconds: Int) {
        context.dataStore.edit { it[Keys.MIN_STOP_SECONDS] = seconds.coerceIn(15, 900) }
    }

    suspend fun setStopRadiusMeters(meters: Int) {
        context.dataStore.edit { it[Keys.STOP_RADIUS_METERS] = meters.coerceIn(15, 50) }
    }

    suspend fun setAutoSnapToRoad(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SNAP_TO_ROAD] = enabled }
    }

    suspend fun setDefaultTimeZoneMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.DEFAULT_TIME_ZONE_MINUTES] = minutes.coerceIn(5, 30) }
    }

    suspend fun setPreferOfflineCanvas(preferOffline: Boolean) {
        context.dataStore.edit {
            it[Keys.PREFER_OFFLINE_CANVAS] = preferOffline
            if (preferOffline) it[Keys.BASEMAP_STYLE] = BasemapStyle.CANVAS.code
        }
    }
}
