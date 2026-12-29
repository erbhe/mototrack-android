package id.mototrack.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import id.mototrack.app.data.preferences.UserSettings
import id.mototrack.app.domain.analysis.ZoneAnalyzer
import id.mototrack.app.domain.model.TransitCategory
import id.mototrack.app.service.ActiveTrackingUiState
import id.mototrack.app.service.RideTrackingService
import id.mototrack.app.service.TrackingStatus
import id.mototrack.app.ui.map.MapApiKeyConfig
import id.mototrack.app.ui.map.MotoMapView
import id.mototrack.app.ui.map.RiderMarkerState
import id.mototrack.app.ui.theme.MotoColors
import id.mototrack.app.ui.util.Formatters

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeTrackingScreen(
    trackingState: ActiveTrackingUiState,
    settings: UserSettings,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showTransitSheet by remember { mutableStateOf(false) }
    var showFinishDialog by remember { mutableStateOf(false) }
    var finishTitle by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(TransitCategory.SPBU) }
    var customStopLabel by remember { mutableStateOf("") }
    var permissionDeniedNote by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val fineGranted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarseGranted = result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (fineGranted || coarseGranted) {
            permissionDeniedNote = false
            RideTrackingService.sendCommand(context, RideTrackingService.ACTION_START_GPS)
        } else {
            permissionDeniedNote = true
        }
    }

    fun startRealGpsRide() {
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            RideTrackingService.sendCommand(context, RideTrackingService.ACTION_START_GPS)
        } else {
            val perms = buildList {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }.toTypedArray()
            permissionLauncher.launch(perms)
        }
    }

    val liveSegments = remember(trackingState.livePoints) {
        if (trackingState.livePoints.size >= 2) {
            ZoneAnalyzer.analyzeBySpeed(trackingState.livePoints, trackingState.confirmedStops).segments
        } else emptyList()
    }

    val riderMarker = remember(trackingState.latestPoint, trackingState.currentSpeedKmh, trackingState.activeTransitStop) {
        trackingState.latestPoint?.let {
            RiderMarkerState(
                latitude = it.latitude,
                longitude = it.longitude,
                bearing = it.bearing,
                speedKmh = trackingState.currentSpeedKmh,
                isStopped = trackingState.activeTransitStop != null || trackingState.currentSpeedKmh < 3f
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MotoColors.Background)
    ) {
        // Top Map Area
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            MotoMapView(
                segments = liveSegments,
                stops = trackingState.confirmedStops,
                startPoint = trackingState.livePoints.firstOrNull(),
                endPoint = null,
                riderMarker = riderMarker,
                cameraFollowRider = trackingState.status == TrackingStatus.RECORDING,
                focusedLocation = null,
                apiKeyConfig = MapApiKeyConfig(
                    buildTimeKey = settings.buildTimeApiKey,
                    runtimeKey = settings.runtimeGoogleApiKey
                ),
                forceOfflineCanvas = settings.preferOfflineCanvas,
                onRequestSettings = onNavigateToSettings,
                mapProvider = settings.mapProvider,
                osmDarkTiles = settings.osmDarkTiles,
                basemapStyle = settings.basemapStyle,
                modifier = Modifier.fillMaxSize()
            )

            // Live status + HR BPM + Azimuth/Altitude pills (top right)
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.End,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            ) {
                if (trackingState.status != TrackingStatus.IDLE) {
                    Surface(
                        color = Color(0xDD0B1120),
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(
                            1.dp,
                            when (trackingState.status) {
                                TrackingStatus.RECORDING -> MotoColors.Emerald
                                TrackingStatus.PAUSED -> MotoColors.Amber
                                else -> MotoColors.PrimaryOrange
                            }
                        )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when (trackingState.status) {
                                            TrackingStatus.RECORDING -> MotoColors.Emerald
                                            TrackingStatus.PAUSED -> MotoColors.Amber
                                            else -> MotoColors.PrimaryOrange
                                        }
                                    )
                            )
                            Text(
                                text = when {
                                    trackingState.status == TrackingStatus.SAVING -> "Menyimpan..."
                                    trackingState.status == TrackingStatus.PAUSED -> "DIJEDA"
                                    trackingState.isSimulation -> "SIMULASI"
                                    else -> "MEREKAM"
                                },
                                color = MotoColors.TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                if (trackingState.latestPoint != null) {
                    id.mototrack.app.ui.components.AzimuthCompassPill(
                        bearingDeg = trackingState.latestPoint.bearing,
                        altitudeMeters = trackingState.currentAltitudeMeters
                    )
                }
                if (trackingState.isWatchConnected && trackingState.hrMonitoringEnabled) {
                    trackingState.currentHeartRateBpm?.takeIf { it > 30 }?.let { bpm ->
                        Surface(
                            color = Color(0xDD0B1120),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, Color(0xFFFB7185))
                        ) {
                            Text(
                                text = "❤ $bpm BPM",
                                color = Color(0xFFFB7185),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // Live Simulation phase note
            if (trackingState.isSimulation && trackingState.simulationPhaseLabel.isNotBlank()) {
                Surface(
                    color = Color(0xCC1E293B),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp)
                ) {
                    Text(
                        text = "Simulasi: ${trackingState.simulationPhaseLabel}",
                        color = MotoColors.Cyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // Bottom Motorcycle Cockpit Panel
        Surface(
            color = MotoColors.Surface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Live Transit / Candidate Stop Banner
                when {
                    trackingState.activeTransitStop != null -> {
                        val stop = trackingState.activeTransitStop
                        Surface(
                            color = Color(0x33F97316),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MotoColors.PrimaryOrange),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            ) {
                                Icon(Icons.Rounded.Flag, contentDescription = null, tint = MotoColors.PrimaryOrange, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "SEDANG TRANSIT #${stop.sequenceNumber} • ${stop.label}",
                                        color = MotoColors.TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Durasi berhenti: ${Formatters.formatDurationClock(stop.durationSeconds * 1000L)}",
                                        color = Color(0xFFFDBA74),
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                    trackingState.candidateStopElapsedMs > 3000L && trackingState.status == TrackingStatus.RECORDING -> {
                        Surface(
                            color = Color(0x28F59E0B),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MotoColors.Amber),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Rounded.Timer, contentDescription = null, tint = MotoColors.Amber, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Berhenti ${Formatters.formatDurationClock(trackingState.candidateStopElapsedMs)} (Transit otomatis dalam ${Formatters.formatDurationClock(trackingState.candidateStopRemainingMs)})",
                                    color = Color(0xFFFDE68A),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                    permissionDeniedNote -> {
                        Surface(
                            color = Color(0x33EF4444),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Izin lokasi ditolak. Aktifkan izin GPS atau coba tombol Simulasi Motor.",
                                color = Color(0xFFFCA5A5),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }

                // Speedometer + Duration Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Big Speedometer
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = Formatters.formatSpeedInt(trackingState.currentSpeedKmh),
                            color = speedColor(trackingState.currentSpeedKmh),
                            fontSize = 50.sp,
                            fontWeight = FontWeight.ExtraBold,
                            lineHeight = 50.sp
                        )
                        Spacer(Modifier.width(6.dp))
                        Column(modifier = Modifier.padding(bottom = 8.dp)) {
                            Text(
                                text = "km/j",
                                color = MotoColors.TextSecondary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Kecepatan",
                                color = MotoColors.TextMuted,
                                fontSize = 10.sp
                            )
                        }
                    }

                    // Duration Stack
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = Formatters.formatDurationClock(trackingState.totalDurationMs),
                            color = MotoColors.TextPrimary,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Berkendara: ${Formatters.formatDurationClock(trackingState.movingDurationMs)}",
                            color = MotoColors.Emerald,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // Telemetry Mini Cards Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TelemetryTile(
                        label = "Jarak",
                        value = Formatters.formatDistanceKm(trackingState.distanceMeters),
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryTile(
                        label = "Rata-rata",
                        value = "${Formatters.formatSpeed(trackingState.avgSpeedKmh)} km/j",
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryTile(
                        label = "Maks",
                        value = "${Formatters.formatSpeedInt(trackingState.maxSpeedKmh)} km/j",
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryTile(
                        label = "Transit",
                        value = "${trackingState.confirmedStops.size} titik",
                        modifier = Modifier.weight(0.85f)
                    )
                }

                // Action Buttons
                when (trackingState.status) {
                    TrackingStatus.IDLE -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { startRealGpsRide() },
                                colors = ButtonDefaults.buttonColors(containerColor = MotoColors.PrimaryOrange),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1.35f)
                                    .height(52.dp)
                            ) {
                                Icon(Icons.Rounded.TwoWheeler, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Mulai Berkendara", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    RideTrackingService.sendCommand(context, RideTrackingService.ACTION_START_SIM)
                                },
                                border = BorderStroke(1.dp, MotoColors.Cyan),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                            ) {
                                Icon(Icons.Rounded.Science, contentDescription = null, tint = MotoColors.Cyan, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Simulasi", color = MotoColors.Cyan, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            }
                        }
                        Text(
                            text = "Transit otomatis aktif saat berhenti ≥ ${Formatters.formatDurationHuman(settings.minStopDurationSeconds.toLong())} (atur di Pengaturan).",
                            color = MotoColors.TextMuted,
                            fontSize = 11.sp
                        )
                    }

                    TrackingStatus.SAVING -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                color = MotoColors.PrimaryOrange,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = trackingState.statusMessage ?: "Menyimpan & menyelaraskan jalur...",
                                color = MotoColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    TrackingStatus.RECORDING, TrackingStatus.PAUSED -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showTransitSheet = true },
                                border = BorderStroke(1.dp, MotoColors.PrimaryOrange),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1.1f)
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Rounded.AddLocationAlt, contentDescription = null, tint = MotoColors.PrimaryOrange, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Transit", color = MotoColors.PrimaryOrange, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            }

                            Button(
                                onClick = {
                                    val cmd = if (trackingState.status == TrackingStatus.PAUSED) {
                                        RideTrackingService.ACTION_RESUME
                                    } else {
                                        RideTrackingService.ACTION_PAUSE
                                    }
                                    RideTrackingService.sendCommand(context, cmd)
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (trackingState.status == TrackingStatus.PAUSED) MotoColors.Emerald else MotoColors.SurfaceElevated
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Icon(
                                    imageVector = if (trackingState.status == TrackingStatus.PAUSED) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (trackingState.status == TrackingStatus.PAUSED) "Lanjut" else "Jeda",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp
                                )
                            }

                            Button(
                                onClick = {
                                    finishTitle = ""
                                    showFinishDialog = true
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MotoColors.Red),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1.05f)
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Selesai", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    // Manual Transit Tagging Bottom Sheet
    if (showTransitSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTransitSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MotoColors.Surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Tandai Titik Transit / Berhenti",
                    color = MotoColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Pilih kategori tempat berhenti Anda saat ini. Durasi transit akan tercatat otomatis hingga Anda jalan lagi.",
                    color = MotoColors.TextSecondary,
                    fontSize = 12.sp
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TransitCategory.entries.filter { it != TransitCategory.AUTO }.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat.displayName, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MotoColors.PrimaryOrange,
                                selectedLabelColor = Color.White
                            )
                        )
                    }
                }
                OutlinedTextField(
                    value = customStopLabel,
                    onValueChange = { customStopLabel = it },
                    label = { Text("Nama tempat (opsional)") },
                    placeholder = { Text("cth. SPBU Pertamina Dago") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        RideTrackingService.sendCommand(context, RideTrackingService.ACTION_MARK_TRANSIT) {
                            putExtra(RideTrackingService.EXTRA_TRANSIT_CATEGORY, selectedCategory.code)
                            putExtra(RideTrackingService.EXTRA_TRANSIT_LABEL, customStopLabel)
                        }
                        customStopLabel = ""
                        showTransitSheet = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MotoColors.PrimaryOrange),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Simpan Transit Sekarang", fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Finish & Save Ride Dialog
    if (showFinishDialog) {
        AlertDialog(
            onDismissRequest = { showFinishDialog = false },
            containerColor = MotoColors.Surface,
            title = { Text("Selesai & Simpan Perjalanan?", color = MotoColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Jarak ${Formatters.formatDistanceKm(trackingState.distanceMeters)} • Durasi ${Formatters.formatDurationClock(trackingState.totalDurationMs)} • ${trackingState.confirmedStops.size} transit",
                        color = MotoColors.TextSecondary,
                        fontSize = 13.sp
                    )
                    OutlinedTextField(
                        value = finishTitle,
                        onValueChange = { finishTitle = it },
                        label = { Text("Judul perjalanan (opsional)") },
                        placeholder = { Text("cth. Pulang Kantor via Sudirman") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (settings.autoSnapToRoad && settings.canAutoSnapToRoad) {
                        Text(
                            text = if (settings.mapProvider == id.mototrack.app.data.preferences.MapProvider.OSM) {
                                "✓ Jalur akan otomatis diselaraskan ke jalan dengan OpenStreetMap (OSRM)."
                            } else {
                                "✓ Jalur akan otomatis diselaraskan ke jalan dengan Google Roads API."
                            },
                            color = MotoColors.Emerald,
                            fontSize = 11.sp
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFinishDialog = false
                        RideTrackingService.sendCommand(context, RideTrackingService.ACTION_STOP_AND_SAVE) {
                            putExtra(RideTrackingService.EXTRA_RIDE_TITLE, finishTitle)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MotoColors.PrimaryOrange)
                ) {
                    Text("Simpan")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        showFinishDialog = false
                        RideTrackingService.sendCommand(context, RideTrackingService.ACTION_DISCARD)
                    }) {
                        Text("Hapus", color = MotoColors.Red)
                    }
                    TextButton(onClick = { showFinishDialog = false }) {
                        Text("Batal", color = MotoColors.TextSecondary)
                    }
                }
            }
        )
    }
}

@Composable
private fun TelemetryTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MotoColors.SurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(text = label, color = MotoColors.TextMuted, fontSize = 10.sp)
            Text(
                text = value,
                color = MotoColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

private fun speedColor(speedKmh: Float): Color = when {
    speedKmh < 20f -> Color(0xFFEF4444)
    speedKmh < 40f -> Color(0xFFF59E0B)
    speedKmh < 60f -> Color(0xFF10B981)
    speedKmh < 80f -> Color(0xFF3B82F6)
    else -> Color(0xFF8B5CF6)
}
