package id.mototrack.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import id.mototrack.app.data.preferences.AppPreferences
import id.mototrack.app.data.preferences.BasemapStyle
import id.mototrack.app.data.preferences.MapProvider
import id.mototrack.app.data.preferences.UserSettings
import id.mototrack.app.data.repository.RideRepository
import id.mototrack.app.domain.analysis.ZoneAnalyzer
import id.mototrack.app.domain.analysis.ZoneBreakdownItem
import id.mototrack.app.domain.analysis.ZoneMode
import id.mototrack.app.domain.elevation.ElevationHelper
import id.mototrack.app.domain.export.RideExporter
import id.mototrack.app.domain.fuel.FuelAnalysisResult
import id.mototrack.app.domain.fuel.FuelEstimator
import id.mototrack.app.domain.geo.NominatimGeocoder
import id.mototrack.app.domain.model.RideFullDetail
import id.mototrack.app.domain.model.RoutePoint
import id.mototrack.app.domain.model.TransitCategory
import id.mototrack.app.domain.model.TransitStop
import id.mototrack.app.domain.replay.ReplayEngine
import id.mototrack.app.domain.roads.SnapToRoadResult
import id.mototrack.app.ui.components.AzimuthCompassPill
import id.mototrack.app.ui.components.ElevationSparklinePill
import id.mototrack.app.ui.components.HeroSpeedometerDial
import id.mototrack.app.ui.components.MetricAreaGraph
import id.mototrack.app.ui.map.MapApiKeyConfig
import id.mototrack.app.ui.map.MotoMapView
import id.mototrack.app.ui.map.RiderMarkerState
import id.mototrack.app.ui.theme.MotoColors
import id.mototrack.app.ui.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

private enum class DetailDrawer(val label: String) {
    ECO("Eco BBM"),
    ELEVATION("Elevasi"),
    ZONES("Zona"),
    TRANSIT("Transit"),
    HEART_RATE("BPM")
}

private val REPLAY_SPEEDS = listOf(0.5f, 1f, 2f, 5f, 10f, 20f, 40f, 60f, 100f)

@Composable
fun RideDetailScreen(
    rideId: Long,
    repository: RideRepository,
    preferences: AppPreferences,
    settings: UserSettings,
    isWatchConnected: Boolean = false,
    onBack: () -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var detail by remember(rideId) { mutableStateOf<RideFullDetail?>(null) }
    var isLoading by remember(rideId) { mutableStateOf(true) }
    var isSnapping by remember { mutableStateOf(false) }
    var isEnrichingElev by remember { mutableStateOf(false) }
    var infoMessage by remember { mutableStateOf<String?>(null) }

    var activeBasemap by remember(settings.basemapStyle) { mutableStateOf(settings.basemapStyle) }
    var showBasemapMenu by remember { mutableStateOf(false) }
    var preferSnapped by remember { mutableStateOf(true) }
    var zoneMode by remember { mutableStateOf(ZoneMode.SPEED) }
    var timeZoneMinutes by remember { mutableIntStateOf(settings.defaultTimeZoneMinutes) }
    var activeDrawer by remember { mutableStateOf<DetailDrawer?>(null) }

    LaunchedEffect(isWatchConnected) {
        if (!isWatchConnected && activeDrawer == DetailDrawer.HEART_RATE) {
            activeDrawer = null
        }
    }

    var isPlaying by remember { mutableStateOf(false) }
    var replayProgress by remember { mutableFloatStateOf(0f) }
    var replaySpeedMultiplier by remember { mutableFloatStateOf(10f) }
    var skipTransitEnabled by remember { mutableStateOf(false) }
    var cameraFollowRider by remember { mutableStateOf(false) }
    var focusedLocation by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var editingStop by remember { mutableStateOf<TransitStop?>(null) }
    var addressText by remember { mutableStateOf("Menggeser slider untuk memuat alamat...") }

    LaunchedEffect(rideId) {
        isLoading = true
        detail = withContext(Dispatchers.IO) { repository.getRideDetail(rideId) }
        isLoading = false
    }

    LaunchedEffect(infoMessage) {
        if (infoMessage != null) {
            delay(3200L)
            infoMessage = null
        }
    }

    if (isLoading) {
        Box(modifier.fillMaxSize().background(MotoColors.Background), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = MotoColors.PrimaryOrange)
        }
        return
    }

    val currentDetail = detail ?: run {
        Box(modifier.fillMaxSize().background(MotoColors.Background), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Perjalanan tidak ditemukan", color = MotoColors.TextPrimary)
                OutlinedButton(onClick = onBack) { Text("Kembali") }
            }
        }
        return
    }

    val activePoints = remember(currentDetail, preferSnapped) {
        currentDetail.activeRoutePoints(preferSnapped)
    }
    val cumDistances = remember(activePoints) { ReplayEngine.buildCumulativeDistances(activePoints) }
    val zoneResult = remember(activePoints, currentDetail.stops, zoneMode, timeZoneMinutes) {
        when (zoneMode) {
            ZoneMode.SPEED -> ZoneAnalyzer.analyzeBySpeed(activePoints, currentDetail.stops)
            ZoneMode.TIME -> ZoneAnalyzer.analyzeByTime(activePoints, currentDetail.stops, timeZoneMinutes)
        }
    }
    val fuelResult = remember(activePoints, currentDetail.summary.distanceMeters, settings) {
        FuelEstimator.estimate(
            points = activePoints,
            totalDistanceMeters = currentDetail.summary.distanceMeters,
            motorType = settings.motorType,
            motorCc = settings.motorCc,
            motorCondition = settings.motorCondition,
            fuelPriceIdr = settings.fuelPriceIdr,
            customKmPerLiter = settings.customKmPerLiter
        )
    }
    val elevStats = remember(activePoints) { ElevationHelper.computeStats(activePoints) }
    val altSeries = remember(activePoints) { activePoints.mapNotNull { it.altitudeMeters } }
    val altFloatSeries = remember(activePoints) { activePoints.map { (it.altitudeMeters ?: 0.0).toFloat() } }
    val hasAltData = altSeries.size >= 2
    val hrPoints = remember(activePoints) { activePoints.mapNotNull { it.heartRateBpm }.filter { it > 30 } }
    val hasHrData = hrPoints.size >= 2
    val topSpeedPoint = remember(activePoints) { activePoints.maxByOrNull { it.speedKmh } }

    // High-refresh replay loop with Skip Transit support
    val totalSpanMs = remember(activePoints) {
        if (activePoints.size >= 2) (activePoints.last().timestampMillis - activePoints.first().timestampMillis).coerceAtLeast(1L) else 1L
    }
    val rideStartMs = activePoints.firstOrNull()?.timestampMillis ?: 0L

    LaunchedEffect(isPlaying, replaySpeedMultiplier, skipTransitEnabled, totalSpanMs) {
        if (!isPlaying || activePoints.size < 2) return@LaunchedEffect
        var lastNanos = 0L
        while (isPlaying) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dtSec = ((frameNanos - lastNanos) / 1_000_000_000.0).coerceIn(0.0, 0.1)
                    val deltaProgress = ((dtSec * 1000.0 * replaySpeedMultiplier) / totalSpanMs.toDouble()).toFloat()
                    var next = replayProgress + deltaProgress
                    if (skipTransitEnabled) {
                        val targetMs = rideStartMs + (next.coerceIn(0f, 1f) * totalSpanMs).toLong()
                        val hitStop = currentDetail.stops.firstOrNull {
                            targetMs >= it.startTimeMillis && targetMs < it.endTimeMillis
                        }
                        if (hitStop != null) {
                            next = ((hitStop.endTimeMillis + 1000L - rideStartMs).toFloat() / totalSpanMs).coerceIn(0f, 1f)
                        }
                    }
                    if (next >= 1f) {
                        replayProgress = 1f
                        isPlaying = false
                    } else {
                        replayProgress = next
                    }
                }
                lastNanos = frameNanos
            }
        }
    }

    val replayFrame = remember(activePoints, currentDetail.stops, replayProgress, zoneResult, cumDistances) {
        ReplayEngine.computeFrame(activePoints, currentDetail.stops, replayProgress, zoneResult, cumDistances)
    }

    // Debounced, cached reverse geocoding (runs ONLY in Replay — 0% riding battery drain)
    val gridKey = remember(replayFrame?.latitude, replayFrame?.longitude) {
        replayFrame?.let { NominatimGeocoder.gridKey(it.latitude, it.longitude) }.orEmpty()
    }
    LaunchedEffect(gridKey) {
        val frame = replayFrame ?: return@LaunchedEffect
        delay(if (isPlaying) 900L else 380L)
        val addr = repository.resolveAddress(frame.latitude, frame.longitude)
        if (addr != null) {
            addressText = addr.formattedShort()
        }
    }

    val riderMarker = remember(replayFrame) {
        replayFrame?.let {
            RiderMarkerState(
                latitude = it.latitude,
                longitude = it.longitude,
                bearing = it.bearing,
                speedKmh = it.speedKmh,
                isStopped = it.activeTransitStop != null || it.speedKmh < 2.5f
            )
        }
    }

    // Precompute normalized slider event ticks (Transit & Top Speed)
    val transitTicks = remember(currentDetail.stops, rideStartMs, totalSpanMs) {
        currentDetail.stops.map { ((it.startTimeMillis - rideStartMs).toFloat() / totalSpanMs).coerceIn(0f, 1f) }
    }
    val topSpeedTick = remember(topSpeedPoint, rideStartMs, totalSpanMs) {
        topSpeedPoint?.let { ((it.timestampMillis - rideStartMs).toFloat() / totalSpanMs).coerceIn(0f, 1f) }
    }

    Box(modifier = modifier.fillMaxSize().background(MotoColors.Background)) {
        // FULL-BLEED MAP (~80%+ visible perimeter-clean focus)
        MotoMapView(
            segments = zoneResult.segments,
            stops = currentDetail.stops,
            startPoint = activePoints.firstOrNull(),
            endPoint = activePoints.lastOrNull(),
            riderMarker = riderMarker,
            cameraFollowRider = cameraFollowRider,
            focusedLocation = focusedLocation,
            apiKeyConfig = MapApiKeyConfig(
                buildTimeKey = settings.buildTimeApiKey,
                runtimeKey = settings.runtimeGoogleApiKey
            ),
            forceOfflineCanvas = activeBasemap == BasemapStyle.CANVAS,
            onRequestSettings = onNavigateToSettings,
            mapProvider = settings.mapProvider,
            osmDarkTiles = activeBasemap == BasemapStyle.OSM_DARK,
            basemapStyle = activeBasemap,
            replayProgress = replayProgress,
            topSpeedPoint = topSpeedPoint,
            showDefaultBadge = false,
            modifier = Modifier.fillMaxSize()
        )

        // TOP FLOATING PERIMETER BAR
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            Surface(
                color = Color(0xCC0B1120),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, Color(0x33FFFFFF)),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 10.dp)
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentDetail.summary.title,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${Formatters.formatDistanceKm(currentDetail.summary.distanceMeters)} • ${Formatters.formatDurationHumanMs(currentDetail.summary.totalDurationMs)}",
                            color = MotoColors.TextSecondary,
                            fontSize = 9.sp,
                            maxLines = 1
                        )
                    }
                    Box {
                        Surface(
                            color = Color(0xFF1E293B),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.clickable { showBasemapMenu = true }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.Layers, contentDescription = "Basemap", tint = MotoColors.Cyan, modifier = Modifier.size(13.dp))
                                Text(
                                    text = when (activeBasemap) {
                                        BasemapStyle.OSM_DARK -> "Gelap"
                                        BasemapStyle.OPENFREEMAP_LIBERTY -> "Liberty"
                                        BasemapStyle.SATELLITE -> "Satelit"
                                        BasemapStyle.OSM_LIGHT -> "Terang"
                                        BasemapStyle.CANVAS -> "Kanvas"
                                    },
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showBasemapMenu,
                            onDismissRequest = { showBasemapMenu = false },
                            containerColor = MotoColors.Surface
                        ) {
                            BasemapStyle.entries.forEach { style ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (style == activeBasemap) "✓ ${style.label}" else style.label,
                                            color = if (style == activeBasemap) MotoColors.Emerald else MotoColors.TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = if (style == activeBasemap) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        activeBasemap = style
                                        showBasemapMenu = false
                                        scope.launch { preferences.setBasemapStyle(style) }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Top-right Azimuth Compass + Elevation pill
            AzimuthCompassPill(
                bearingDeg = replayFrame?.bearing ?: 0f,
                altitudeMeters = replayFrame?.altitudeMeters
            )
        }

        // Info toast pill below top bar
        infoMessage?.let { msg ->
            Surface(
                color = Color(0xEE131C31),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MotoColors.Cyan),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 60.dp, start = 20.dp, end = 20.dp)
            ) {
                Text(
                    text = msg,
                    color = Color.White,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }

        // RIGHT-EDGE COMPACT FABs (Ikuti Motor, Snap OSRM)
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 10.dp, top = 40.dp)
        ) {
            SmallMapFab(
                active = cameraFollowRider,
                activeColor = MotoColors.Cyan,
                onClick = {
                    cameraFollowRider = !cameraFollowRider
                    if (cameraFollowRider) focusedLocation = null
                }
            ) {
                Icon(Icons.Rounded.CenterFocusStrong, contentDescription = "Ikuti Motor", tint = Color.White, modifier = Modifier.size(18.dp))
            }
            SmallMapFab(
                active = isSnapping,
                activeColor = MotoColors.Emerald,
                onClick = {
                    if (isSnapping) return@SmallMapFab
                    isSnapping = true
                    scope.launch {
                        val res = repository.snapRideToRoad(
                            rideId = rideId,
                            provider = settings.mapProvider,
                            googleApiKey = settings.effectiveRoadsApiKey
                        )
                        isSnapping = false
                        when (res) {
                            is SnapToRoadResult.Success -> {
                                detail = withContext(Dispatchers.IO) { repository.getRideDetail(rideId) }
                                preferSnapped = true
                                infoMessage = "Jalur diselaraskan (${res.snappedPoints.size} titik)."
                            }
                            is SnapToRoadResult.Failure -> {
                                infoMessage = res.message
                            }
                        }
                    }
                }
            ) {
                if (isSnapping) {
                    CircularProgressIndicator(strokeWidth = 2.dp, color = Color.White, modifier = Modifier.size(16.dp))
                } else {
                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = "Snap ke Jalan", tint = MotoColors.Emerald, modifier = Modifier.size(18.dp))
                }
            }
        }

        // BOTTOM STACK (Corner HUD + Bottom Dock + Collapsible Drawer)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            // Corner HUD Row right above bottom dock (keeps center of map 100% open!)
            if (activeDrawer == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    // Bottom-Left: 1 Hero Speedometer Dial + Stacked Jarak/Waktu (+ optional BPM)
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        HeroSpeedometerDial(
                            speedKmh = replayFrame?.speedKmh ?: 0f,
                            maxScaleKmh = maxOf(80f, currentDetail.summary.maxSpeedKmh * 1.15f),
                            zoneColor = Color(replayFrame?.activeZoneColorHex ?: 0xFF10B981L),
                            isStopped = replayFrame?.activeTransitStop != null,
                            size = 86.dp
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            CornerMetricPill(
                                label = "Jarak",
                                value = Formatters.formatDistanceKm(replayFrame?.distanceCoveredMeters ?: 0.0),
                                accent = MotoColors.Cyan
                            )
                            CornerMetricPill(
                                label = "Waktu",
                                value = Formatters.formatDurationClock(replayFrame?.elapsedMillis ?: 0L),
                                accent = MotoColors.Emerald
                            )
                            if (isWatchConnected) {
                                val bpm = replayFrame?.heartRateBpm
                                if (bpm != null && bpm > 30) {
                                    CornerMetricPill(
                                        label = "BPM",
                                        value = "❤ $bpm",
                                        accent = Color(0xFFFB7185)
                                    )
                                }
                            }
                        }
                    }

                    // Bottom-Right: Mini Elevation Sparkline (tap opens Elevasi drawer)
                    ElevationSparklinePill(
                        altitudes = altSeries,
                        currentProgress = replayProgress,
                        currentAltitudeMeters = replayFrame?.altitudeMeters,
                        onClick = { activeDrawer = DetailDrawer.ELEVATION }
                    )
                }
            }

            // Collapsible 1-Tap Bottom Drawer (Opsi B Eco BBM, Elevasi, Zona, Transit, BPM)
            AnimatedVisibility(
                visible = activeDrawer != null,
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut()
            ) {
                activeDrawer?.let { drawer ->
                    Surface(
                        color = Color(0xF0131C31),
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                        border = BorderStroke(1.dp, MotoColors.SurfaceBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = when (drawer) {
                                        DetailDrawer.ECO -> "⛽ Analisis Eco Riding & BBM (Opsi B)"
                                        DetailDrawer.ELEVATION -> "⛰ Profil Ketinggian & Tanjakan"
                                        DetailDrawer.ZONES -> "🎨 Zona Jalur (${if (zoneMode == ZoneMode.SPEED) "Kecepatan" else "Waktu"})"
                                        DetailDrawer.TRANSIT -> "🏁 Titik Transit (${currentDetail.stops.size})"
                                        DetailDrawer.HEART_RATE -> "❤️ Detak Jantung (Galaxy Watch)"
                                    },
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                IconButton(onClick = { activeDrawer = null }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Tutup", tint = MotoColors.TextSecondary, modifier = Modifier.size(18.dp))
                                }
                            }

                            when (drawer) {
                                DetailDrawer.ECO -> {
                                    EcoAnalysisDrawerContent(
                                        fuel = fuelResult,
                                        settings = settings,
                                        onOpenSettings = onNavigateToSettings,
                                        onExportGpx = {
                                            exportAndShare(context, currentDetail, activePoints, preferSnapped, "gpx")
                                        },
                                        onExportJson = {
                                            exportAndShare(context, currentDetail, activePoints, preferSnapped, "json")
                                        }
                                    )
                                }
                                DetailDrawer.ELEVATION -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            MiniStat("Naik", "+${elevStats.gainMeters.roundToInt()} m", MotoColors.Emerald)
                                            MiniStat("Turun", "-${elevStats.lossMeters.roundToInt()} m", MotoColors.PrimaryOrange)
                                            MiniStat("Min", elevStats.minMeters?.let { "${it.roundToInt()} m" } ?: "-", MotoColors.TextSecondary)
                                            MiniStat("Maks", elevStats.maxMeters?.let { "${it.roundToInt()} m" } ?: "-", MotoColors.Cyan)
                                        }
                                        MetricAreaGraph(
                                            values = if (hasAltData) altFloatSeries else emptyList(),
                                            progress = replayProgress,
                                            lineColor = MotoColors.Cyan,
                                            unitLabel = "mdpl"
                                        )
                                        if (!hasAltData) {
                                            OutlinedButton(
                                                enabled = !isEnrichingElev,
                                                onClick = {
                                                    isEnrichingElev = true
                                                    scope.launch {
                                                        val res = repository.enrichRideElevation(rideId)
                                                        isEnrichingElev = false
                                                        res.onSuccess { count ->
                                                            detail = withContext(Dispatchers.IO) { repository.getRideDetail(rideId) }
                                                            infoMessage = "Elevasi diperbarui ($count titik)."
                                                        }.onFailure { err ->
                                                            infoMessage = err.message ?: "Gagal mengambil elevasi."
                                                        }
                                                    }
                                                },
                                                border = BorderStroke(1.dp, MotoColors.Cyan),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = if (isEnrichingElev) "Mengambil data SRTM..." else "Ambil Profil Elevasi Online (Gratis)",
                                                    color = MotoColors.Cyan,
                                                    fontSize = 11.sp
                                                )
                                            }
                                        }
                                    }
                                }
                                DetailDrawer.ZONES -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            FilterChip(
                                                selected = zoneMode == ZoneMode.SPEED,
                                                onClick = { zoneMode = ZoneMode.SPEED },
                                                label = { Text("Kecepatan", fontSize = 11.sp) }
                                            )
                                            FilterChip(
                                                selected = zoneMode == ZoneMode.TIME,
                                                onClick = { zoneMode = ZoneMode.TIME },
                                                label = { Text("Waktu", fontSize = 11.sp) }
                                            )
                                            if (zoneMode == ZoneMode.TIME) {
                                                listOf(5, 10, 15).forEach { mins ->
                                                    FilterChip(
                                                        selected = timeZoneMinutes == mins,
                                                        onClick = { timeZoneMinutes = mins },
                                                        label = { Text("${mins}m", fontSize = 10.sp) }
                                                    )
                                                }
                                            }
                                        }
                                        LazyColumn(
                                            verticalArrangement = Arrangement.spacedBy(5.dp),
                                            modifier = Modifier.heightIn(max = 160.dp)
                                        ) {
                                            items(zoneResult.breakdown) { item ->
                                                ZoneRowCompact(item) {
                                                    val segPt = zoneResult.segments
                                                        .firstOrNull { it.zoneId == item.zoneId }
                                                        ?.points
                                                        ?.let { pts -> pts.getOrNull(pts.size / 2) ?: pts.firstOrNull() }
                                                    if (segPt != null) {
                                                        cameraFollowRider = false
                                                        focusedLocation = segPt.latitude to segPt.longitude
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                DetailDrawer.TRANSIT -> {
                                    if (currentDetail.stops.isEmpty()) {
                                        Text("Tidak ada titik transit tercatat.", color = MotoColors.TextMuted, fontSize = 12.sp)
                                    } else {
                                        LazyColumn(
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.heightIn(max = 190.dp)
                                        ) {
                                            items(currentDetail.stops) { stop ->
                                                TransitRowCompact(
                                                    stop = stop,
                                                    onFocus = {
                                                        cameraFollowRider = false
                                                        focusedLocation = stop.latitude to stop.longitude
                                                    },
                                                    onEdit = { editingStop = stop }
                                                )
                                            }
                                        }
                                    }
                                }
                                DetailDrawer.HEART_RATE -> {
                                    val hrSamples = remember(activePoints) {
                                        activePoints.filter { (it.heartRateBpm ?: 0) > 30 }
                                    }
                                    val displayHistory = remember(hrSamples) {
                                        if (hrSamples.size <= 30) hrSamples
                                        else {
                                            val step = (hrSamples.size / 25).coerceAtLeast(1)
                                            hrSamples.filterIndexed { idx, _ -> idx % step == 0 || idx == hrSamples.lastIndex }
                                        }
                                    }
                                    val relaxedCount = hrSamples.count { (it.heartRateBpm ?: 0) < 95 }
                                    val normalCount = hrSamples.count { (it.heartRateBpm ?: 0) in 95..115 }
                                    val highCount = hrSamples.count { (it.heartRateBpm ?: 0) > 115 }
                                    val totalHrCount = hrSamples.size.coerceAtLeast(1)

                                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                        val avgHr = if (currentDetail.summary.avgHeartRateBpm > 0) currentDetail.summary.avgHeartRateBpm else if (hrPoints.isNotEmpty()) hrPoints.average().roundToInt() else 0
                                        val maxHr = maxOf(currentDetail.summary.maxHeartRateBpm, hrPoints.maxOrNull() ?: 0)
                                        val minHr = hrPoints.minOrNull() ?: 0
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            MiniStat("Saat Ini", replayFrame?.heartRateBpm?.let { "$it bpm" } ?: "-", Color(0xFFFB7185))
                                            MiniStat("Rata-rata", if (avgHr > 0) "$avgHr bpm" else "-", MotoColors.TextPrimary)
                                            MiniStat("Maks", if (maxHr > 0) "$maxHr bpm" else "-", MotoColors.Red)
                                            MiniStat("Min", if (minHr > 0) "$minHr bpm" else "-", MotoColors.Emerald)
                                        }

                                        if (hrSamples.isNotEmpty()) {
                                            // Heart Rate Zone distribution bar
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(7.dp)
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(Color(0xFF1E293B))
                                            ) {
                                                if (relaxedCount > 0) Box(Modifier.weight(relaxedCount.toFloat()).fillMaxHeight().background(MotoColors.Emerald))
                                                if (normalCount > 0) Box(Modifier.weight(normalCount.toFloat()).fillMaxHeight().background(MotoColors.Amber))
                                                if (highCount > 0) Box(Modifier.weight(highCount.toFloat()).fillMaxHeight().background(Color(0xFFFB7185)))
                                            }
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("Santai (<95) ${(relaxedCount * 100 / totalHrCount)}%", color = MotoColors.Emerald, fontSize = 9.sp)
                                                Text("Normal ${(normalCount * 100 / totalHrCount)}%", color = MotoColors.Amber, fontSize = 9.sp)
                                                Text("Tinggi (>115) ${(highCount * 100 / totalHrCount)}%", color = Color(0xFFFB7185), fontSize = 9.sp)
                                            }
                                        }

                                        MetricAreaGraph(
                                            values = if (hasHrData) hrSamples.mapNotNull { it.heartRateBpm?.toFloat() } else emptyList(),
                                            progress = replayProgress,
                                            lineColor = Color(0xFFFB7185),
                                            unitLabel = "bpm"
                                        )

                                        if (displayHistory.isNotEmpty()) {
                                            Text(
                                                text = "Riwayat Detak Jantung Selama Perjalanan (ketuk untuk lompat)",
                                                color = MotoColors.TextSecondary,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            LazyColumn(
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                                modifier = Modifier.heightIn(max = 105.dp)
                                            ) {
                                                items(displayHistory) { sample ->
                                                    val bpm = sample.heartRateBpm ?: return@items
                                                    val (zoneText, zoneCol) = when {
                                                        bpm < 95 -> "Santai" to MotoColors.Emerald
                                                        bpm <= 115 -> "Normal" to MotoColors.Amber
                                                        else -> "Tinggi" to Color(0xFFFB7185)
                                                    }
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .background(MotoColors.SurfaceElevated, RoundedCornerShape(8.dp))
                                                            .clickable {
                                                                isPlaying = false
                                                                replayProgress = ((sample.timestampMillis - rideStartMs).toFloat() / totalSpanMs).coerceIn(0f, 1f)
                                                            }
                                                            .padding(horizontal = 9.dp, vertical = 5.dp)
                                                    ) {
                                                        Text(
                                                            text = "${Formatters.formatClockTime(sample.timestampMillis)} WIB",
                                                            color = MotoColors.TextSecondary,
                                                            fontSize = 10.sp
                                                        )
                                                        Text(
                                                            text = "${sample.speedKmh.roundToInt()} km/j",
                                                            color = MotoColors.TextMuted,
                                                            fontSize = 9.sp
                                                        )
                                                        Text(
                                                            text = "❤ $bpm bpm • $zoneText",
                                                            color = zoneCol,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                }
                                            }
                                        } else {
                                            Text(
                                                text = "Belum ada riwayat detak jantung tersimpan pada perjalanan ini.",
                                                color = MotoColors.TextMuted,
                                                fontSize = 10.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // BOTTOM REPLAY DOCK (Time Slider + Event Ticks + Timemark + Full Address + Drawer Pills)
            Surface(
                color = Color(0xEC0B1120),
                shape = RoundedCornerShape(topStart = if (activeDrawer != null) 0.dp else 18.dp, topEnd = if (activeDrawer != null) 0.dp else 18.dp),
                border = BorderStroke(1.dp, Color(0x28FFFFFF)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    // Row 1: Play/Pause + Slider with Transit/TopSpeed ticks + Replay speed
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Surface(
                            color = MotoColors.PrimaryOrange,
                            shape = CircleShape,
                            modifier = Modifier
                                .size(34.dp)
                                .clickable {
                                    if (replayProgress >= 0.999f) replayProgress = 0f
                                    isPlaying = !isPlaying
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = when {
                                        isPlaying -> Icons.Rounded.Pause
                                        replayProgress >= 0.999f -> Icons.Rounded.Replay
                                        else -> Icons.Rounded.PlayArrow
                                    },
                                    contentDescription = "Putar/Jeda",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            Slider(
                                value = replayProgress,
                                onValueChange = {
                                    isPlaying = false
                                    replayProgress = it
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = MotoColors.PrimaryOrange,
                                    activeTrackColor = MotoColors.PrimaryOrange,
                                    inactiveTrackColor = Color(0xFF334155)
                                ),
                                modifier = Modifier.fillMaxWidth().height(26.dp)
                            )
                            // Event tick markers overlaid on slider track
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .padding(horizontal = 8.dp)
                                    .align(Alignment.BottomCenter)
                            ) {
                                transitTicks.forEach { t ->
                                    val x = t * size.width
                                    drawCircle(Color(0xFFF97316), radius = 3.dp.toPx(), center = Offset(x, size.height / 2f))
                                }
                                topSpeedTick?.let { t ->
                                    val x = t * size.width
                                    drawCircle(Color(0xFF8B5CF6), radius = 3.2.dp.toPx(), center = Offset(x, size.height / 2f))
                                }
                            }
                        }

                        // Speed Cycle pill (0.5x – 100x)
                        Surface(
                            color = MotoColors.SurfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.clickable {
                                val curIdx = REPLAY_SPEEDS.indexOfFirst { it == replaySpeedMultiplier }
                                replaySpeedMultiplier = REPLAY_SPEEDS[(curIdx + 1) % REPLAY_SPEEDS.size]
                            }
                        ) {
                            Text(
                                text = if (replaySpeedMultiplier < 1f) "${replaySpeedMultiplier}x" else "${replaySpeedMultiplier.toInt()}x",
                                color = MotoColors.Cyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }

                    // Row 2: Timemark (Jam WIB, Koordinat tap-to-copy, Skip Transit)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val clockStr = replayFrame?.let { "${Formatters.formatClockTime(it.timestampMillis)} WIB" } ?: "--:--"
                        val coordStr = replayFrame?.let { String.format(Locale.US, "%.5f, %.5f", it.latitude, it.longitude) } ?: ""
                        Text(
                            text = clockStr,
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.clickable {
                                if (coordStr.isNotEmpty()) {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Koordinat MotoTrack", coordStr))
                                    infoMessage = "Koordinat disalin: $coordStr"
                                }
                            }
                        ) {
                            Text(text = coordStr, color = MotoColors.TextSecondary, fontSize = 9.sp)
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Salin", tint = MotoColors.TextMuted, modifier = Modifier.size(11.dp))
                        }
                        Surface(
                            color = if (skipTransitEnabled) Color(0x44F97316) else Color.Transparent,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (skipTransitEnabled) MotoColors.PrimaryOrange else Color(0x3394A3B8)),
                            modifier = Modifier.clickable { skipTransitEnabled = !skipTransitEnabled }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Rounded.FastForward, contentDescription = null, tint = if (skipTransitEnabled) MotoColors.PrimaryOrange else MotoColors.TextMuted, modifier = Modifier.size(11.dp))
                                Text(
                                    text = "Skip",
                                    color = if (skipTransitEnabled) MotoColors.PrimaryOrange else MotoColors.TextMuted,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // Row 3: Full Location RIGHT BELOW time slider (Nama Jalan · Kelurahan · Kecamatan · Kota · Provinsi)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF131C31), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = MotoColors.PrimaryOrange, modifier = Modifier.size(13.dp))
                        Text(
                            text = addressText,
                            color = MotoColors.TextPrimary,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Row 4: 5 Compact 1-tap drawer pills
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        DrawerPill(
                            selected = activeDrawer == DetailDrawer.ECO,
                            label = "Eco BBM",
                            accent = MotoColors.Emerald,
                            icon = { Icon(Icons.Rounded.LocalGasStation, null, modifier = Modifier.size(13.dp)) }
                        ) { activeDrawer = if (activeDrawer == DetailDrawer.ECO) null else DetailDrawer.ECO }

                        DrawerPill(
                            selected = activeDrawer == DetailDrawer.ELEVATION,
                            label = "Elevasi",
                            accent = MotoColors.Cyan,
                            icon = { Icon(Icons.Rounded.Terrain, null, modifier = Modifier.size(13.dp)) }
                        ) { activeDrawer = if (activeDrawer == DetailDrawer.ELEVATION) null else DetailDrawer.ELEVATION }

                        DrawerPill(
                            selected = activeDrawer == DetailDrawer.ZONES,
                            label = "Zona",
                            accent = MotoColors.Blue,
                            icon = { Icon(Icons.Rounded.Timeline, null, modifier = Modifier.size(13.dp)) }
                        ) { activeDrawer = if (activeDrawer == DetailDrawer.ZONES) null else DetailDrawer.ZONES }

                        DrawerPill(
                            selected = activeDrawer == DetailDrawer.TRANSIT,
                            label = "Transit (${currentDetail.stops.size})",
                            accent = MotoColors.PrimaryOrange,
                            icon = { Icon(Icons.Rounded.Flag, null, modifier = Modifier.size(13.dp)) }
                        ) { activeDrawer = if (activeDrawer == DetailDrawer.TRANSIT) null else DetailDrawer.TRANSIT }

                        if (isWatchConnected) {
                            DrawerPill(
                                selected = activeDrawer == DetailDrawer.HEART_RATE,
                                label = "BPM",
                                accent = Color(0xFFFB7185),
                                icon = { Icon(Icons.Rounded.Favorite, null, modifier = Modifier.size(13.dp)) }
                            ) { activeDrawer = if (activeDrawer == DetailDrawer.HEART_RATE) null else DetailDrawer.HEART_RATE }
                        }
                    }
                }
            }
        }
    }

    // Edit Transit Stop Dialog
    editingStop?.let { stop ->
        var labelText by remember(stop.id) { mutableStateOf(stop.label) }
        var cat by remember(stop.id) { mutableStateOf(TransitCategory.fromCode(stop.category)) }
        AlertDialog(
            onDismissRequest = { editingStop = null },
            containerColor = MotoColors.Surface,
            title = { Text("Edit Transit #${stop.sequenceNumber}", color = MotoColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = labelText,
                        onValueChange = { labelText = it },
                        label = { Text("Nama tempat") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TransitCategory.entries.filter { it != TransitCategory.AUTO }.forEach { opt ->
                            FilterChip(
                                selected = cat == opt,
                                onClick = { cat = opt },
                                label = { Text(opt.displayName, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            repository.updateStopDetails(stop.id, labelText.ifBlank { cat.displayName }, cat.code)
                            detail = withContext(Dispatchers.IO) { repository.getRideDetail(rideId) }
                            editingStop = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MotoColors.PrimaryOrange)
                ) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { editingStop = null }) { Text("Batal", color = MotoColors.TextSecondary) }
            }
        )
    }
}

@Composable
private fun EcoAnalysisDrawerContent(
    fuel: FuelAnalysisResult,
    settings: UserSettings,
    onOpenSettings: () -> Unit,
    onExportGpx: () -> Unit,
    onExportJson: () -> Unit
) {
    val idr = remember { NumberFormat.getNumberInstance(Locale("id", "ID")) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Primary Opsi B Eco Card Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Rp ${idr.format(fuel.estimatedCostIdr)}",
                    color = MotoColors.Emerald,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "${String.format(Locale.US, "%.2f", fuel.totalLiters)} L • Rp ${idr.format(fuel.costPerKmIdr)}/km • ${String.format(Locale.US, "%.1f", fuel.effectiveKmPerLiter)} km/L",
                    color = MotoColors.TextSecondary,
                    fontSize = 11.sp
                )
            }
            Surface(
                color = when {
                    fuel.ecoScore >= 78 -> Color(0x3310B981)
                    fuel.ecoScore >= 58 -> Color(0x33F59E0B)
                    else -> Color(0x33EF4444)
                },
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("${fuel.ecoScore}", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                    Text(fuel.ecoVerdict, color = MotoColors.Emerald, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Stacked Eco Riding Breakdown Bar (Macet / Cruising / Kencang / Tanjakan)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Color(0xFF1E293B))
        ) {
            if (fuel.macetSharePct > 1f) Box(Modifier.weight(fuel.macetSharePct).fillMaxHeight().background(MotoColors.Red))
            if (fuel.cruisingSharePct > 1f) Box(Modifier.weight(fuel.cruisingSharePct).fillMaxHeight().background(MotoColors.Emerald))
            if (fuel.fastSharePct > 1f) Box(Modifier.weight(fuel.fastSharePct).fillMaxHeight().background(MotoColors.Violet))
            if (fuel.uphillSharePct > 1f) Box(Modifier.weight(fuel.uphillSharePct * 0.5f).fillMaxHeight().background(MotoColors.Amber))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Macet ${fuel.macetSharePct.roundToInt()}%", color = MotoColors.Red, fontSize = 9.sp)
            Text("Irit ${fuel.cruisingSharePct.roundToInt()}%", color = MotoColors.Emerald, fontSize = 9.sp)
            Text("Cepat ${fuel.fastSharePct.roundToInt()}%", color = MotoColors.Violet, fontSize = 9.sp)
            Text("Tanjak ${fuel.uphillSharePct.roundToInt()}%", color = MotoColors.Amber, fontSize = 9.sp)
        }

        // Motor profile + monthly Pertamax note + action buttons
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .background(MotoColors.SurfaceElevated, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(fuel.profileLabel, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = "${settings.fuelType.displayName} • Rp ${idr.format(settings.fuelPriceIdr)}/L (${settings.fuelPriceUpdatedMonth})",
                    color = if (settings.isFuelPriceStaleForCurrentMonth) MotoColors.Amber else MotoColors.TextMuted,
                    fontSize = 9.sp
                )
            }
            IconButton(onClick = onOpenSettings, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.Settings, contentDescription = "Atur Motor & BBM", tint = MotoColors.Cyan, modifier = Modifier.size(16.dp))
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onExportGpx,
                border = BorderStroke(1.dp, MotoColors.SurfaceBorder),
                contentPadding = PaddingValues(vertical = 6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Share, null, modifier = Modifier.size(14.dp), tint = MotoColors.Cyan)
                Spacer(Modifier.width(4.dp))
                Text("Ekspor GPX", fontSize = 11.sp, color = Color.White)
            }
            OutlinedButton(
                onClick = onExportJson,
                border = BorderStroke(1.dp, MotoColors.SurfaceBorder),
                contentPadding = PaddingValues(vertical = 6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Share, null, modifier = Modifier.size(14.dp), tint = MotoColors.PrimaryOrange)
                Spacer(Modifier.width(4.dp))
                Text("Ekspor JSON", fontSize = 11.sp, color = Color.White)
            }
        }
    }
}

@Composable
private fun SmallMapFab(
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        color = if (active) activeColor.copy(alpha = 0.28f) else Color(0xCC0B1120),
        shape = CircleShape,
        border = BorderStroke(1.dp, if (active) activeColor else Color(0x33FFFFFF)),
        modifier = Modifier
            .size(38.dp)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
private fun CornerMetricPill(label: String, value: String, accent: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .background(Color(0xC80B1120), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(text = label, color = MotoColors.TextMuted, fontSize = 8.sp)
        Text(text = value, color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun DrawerPill(
    selected: Boolean,
    label: String,
    accent: Color,
    icon: @Composable () -> Unit,
    onClick: () -> Unit
) {
    Surface(
        color = if (selected) accent.copy(alpha = 0.25f) else Color(0xFF131C31),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (selected) accent else Color(0x33FFFFFF)),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Box(modifier = Modifier.padding(end = 1.dp)) { icon() }
            Text(
                text = label,
                color = if (selected) Color.White else MotoColors.TextSecondary,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(text = label, color = MotoColors.TextMuted, fontSize = 9.sp)
    }
}

@Composable
private fun ZoneRowCompact(item: ZoneBreakdownItem, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .background(MotoColors.SurfaceElevated, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(Color(item.colorHex)))
            Column {
                Text(item.title, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text(item.subtitle, color = MotoColors.TextMuted, fontSize = 9.sp)
            }
        }
        Text("${item.distanceSharePercent.roundToInt()}% • ${Formatters.formatDistanceKm(item.distanceMeters)}", color = MotoColors.TextSecondary, fontSize = 10.sp)
    }
}

@Composable
private fun TransitRowCompact(stop: TransitStop, onFocus: () -> Unit, onEdit: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .background(MotoColors.SurfaceElevated, RoundedCornerShape(10.dp))
            .clickable(onClick = onFocus)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("#${stop.sequenceNumber} ${stop.label}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${stop.category} • ${Formatters.formatDurationHuman(stop.durationSeconds)} • ${Formatters.formatShortTime(stop.startTimeMillis)}", color = MotoColors.PrimaryOrange, fontSize = 9.sp)
        }
        IconButton(onClick = onEdit, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Rounded.Edit, contentDescription = "Edit", tint = MotoColors.TextSecondary, modifier = Modifier.size(15.dp))
        }
    }
}

private fun exportAndShare(
    context: Context,
    detail: RideFullDetail,
    points: List<RoutePoint>,
    preferSnapped: Boolean,
    format: String
) {
    try {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val ext = if (format == "gpx") "gpx" else "json"
        val file = File(dir, "mototrack_ride_${detail.summary.id}.$ext")
        val content = if (format == "gpx") {
            RideExporter.toGpx(detail, preferSnapped)
        } else {
            RideExporter.toJson(detail)
        }
        file.writeText(content, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = if (format == "gpx") "application/gpx+xml" else "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, detail.summary.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Bagikan ${detail.summary.title}"))
    } catch (_: Exception) {
    }
}
