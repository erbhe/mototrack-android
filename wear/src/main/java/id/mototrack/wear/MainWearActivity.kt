package id.mototrack.wear

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.Vignette
import androidx.wear.compose.material.VignettePosition
import kotlinx.coroutines.delay
import java.util.Locale

private object WearColors {
    val Black = Color(0xFF000000)
    val Surface = Color(0xFF141B2D)
    val Orange = Color(0xFFF97316)
    val Emerald = Color(0xFF10B981)
    val Cyan = Color(0xFF06B6D4)
    val Amber = Color(0xFFF59E0B)
    val Red = Color(0xFFEF4444)
    val Rose = Color(0xFFFB7185)
    val Blue = Color(0xFF3B82F6)
    val Violet = Color(0xFF8B5CF6)
    val TextSecondary = Color(0xFF94A3B8)
}

private val MotoWearColorPalette = Colors(
    primary = WearColors.Orange,
    onPrimary = Color.White,
    secondary = WearColors.Emerald,
    onSecondary = Color(0xFF042F2E),
    background = WearColors.Black,
    onBackground = Color.White,
    surface = WearColors.Surface,
    onSurface = Color.White,
    error = WearColors.Red,
    onError = Color.White
)

private enum class WatchSubScreen {
    MAIN,
    PICK_TRANSIT,
    CONFIRM_STOP
}

private data class TransitOption(val code: String, val label: String)

private val transitOptions = listOf(
    TransitOption("SPBU", "SPBU / Bensin"),
    TransitOption("ISTIRAHAT", "Kopi / Istirahat"),
    TransitOption("MINIMARKET", "Minimarket"),
    TransitOption("BENGKEL", "Bengkel"),
    TransitOption("PARKIR", "Parkir / Transit")
)

class MainWearActivity : ComponentActivity() {
    private lateinit var remoteClient: PhoneRemoteClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        remoteClient = PhoneRemoteClient(this)

        setContent {
            MaterialTheme(colors = MotoWearColorPalette) {
                val context = LocalContext.current
                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_RESUME -> remoteClient.startListening()
                            Lifecycle.Event.ON_PAUSE -> remoteClient.stopListening()
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                val uiState by remoteClient.uiState.collectAsState()
                val localBpm by HeartRateMonitorService.latestBpm.collectAsState()
                val isHrServiceRunning by HeartRateMonitorService.isRunning.collectAsState()
                var hrToggleEnabled by remember { mutableStateOf(true) }

                val hrPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { grants ->
                    val granted = grants.values.any { it } || hasHeartRatePermission(context)
                    if (granted && hrToggleEnabled && uiState.telemetry.status == "RECORDING") {
                        HeartRateMonitorService.start(context)
                    } else if (!granted) {
                        hrToggleEnabled = false
                    }
                }

                // Automatically run/stop batched HR service alongside phone ride recording
                LaunchedEffect(uiState.telemetry.status, hrToggleEnabled) {
                    val recording = uiState.telemetry.status == "RECORDING"
                    if (recording && hrToggleEnabled) {
                        if (hasHeartRatePermission(context)) {
                            HeartRateMonitorService.start(context)
                        } else {
                            val perms = buildList {
                                add(Manifest.permission.BODY_SENSORS)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    add(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }.toTypedArray()
                            hrPermissionLauncher.launch(perms)
                        }
                    } else if (isHrServiceRunning) {
                        HeartRateMonitorService.stop(context)
                    }
                }

                MotoWearApp(
                    uiState = uiState,
                    localBpm = localBpm,
                    hrEnabled = hrToggleEnabled,
                    onToggleHr = {
                        val next = !hrToggleEnabled
                        hrToggleEnabled = next
                        remoteClient.sendToggleHr(next)
                        if (next && hasHeartRatePermission(context) && uiState.telemetry.status == "RECORDING") {
                            HeartRateMonitorService.start(context)
                        } else if (!next && isHrServiceRunning) {
                            HeartRateMonitorService.stop(context)
                        } else if (next && !hasHeartRatePermission(context)) {
                            hrPermissionLauncher.launch(arrayOf(Manifest.permission.BODY_SENSORS))
                        }
                    },
                    onRefresh = { remoteClient.refreshConnectionAndPing() },
                    onStartGps = { remoteClient.sendStartGps() },
                    onStartSim = { remoteClient.sendStartSim() },
                    onPause = { remoteClient.sendPause() },
                    onResume = { remoteClient.sendResume() },
                    onMarkTransit = { cat -> remoteClient.sendMarkTransit(cat) },
                    onStopSave = {
                        if (isHrServiceRunning) HeartRateMonitorService.stop(context)
                        remoteClient.sendStopAndSave()
                    },
                    onClearFeedback = { remoteClient.clearFeedback() }
                )
            }
        }
    }

    override fun onDestroy() {
        remoteClient.dispose()
        super.onDestroy()
    }
}

private fun hasHeartRatePermission(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.BODY_SENSORS
    ) == PackageManager.PERMISSION_GRANTED
}

@Composable
private fun MotoWearApp(
    uiState: WearRemoteUiState,
    localBpm: Int,
    hrEnabled: Boolean,
    onToggleHr: () -> Unit,
    onRefresh: () -> Unit,
    onStartGps: () -> Unit,
    onStartSim: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onMarkTransit: (String) -> Unit,
    onStopSave: () -> Unit,
    onClearFeedback: () -> Unit
) {
    val context = LocalContext.current
    var subScreen by remember { mutableStateOf(WatchSubScreen.MAIN) }
    val listState = rememberScalingLazyListState()

    val status = uiState.telemetry.status
    val isRideActive = status == "RECORDING" || status == "PAUSED" || status == "SAVING"

    LaunchedEffect(isRideActive) {
        if (!isRideActive) subScreen = WatchSubScreen.MAIN
    }

    LaunchedEffect(uiState.lastFeedback) {
        if (uiState.lastFeedback != null) {
            delay(3500L)
            onClearFeedback()
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(WearColors.Black),
        timeText = { TimeText() },
        vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
    ) {
        when (subScreen) {
            WatchSubScreen.PICK_TRANSIT -> {
                ScalingLazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(top = 26.dp, bottom = 26.dp, start = 12.dp, end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        Text(
                            text = "Pilih Transit",
                            color = WearColors.Orange,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    items(transitOptions) { opt ->
                        Chip(
                            onClick = {
                                hapticTick(context)
                                onMarkTransit(opt.code)
                                subScreen = WatchSubScreen.MAIN
                            },
                            label = { Text(opt.label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            colors = ChipDefaults.secondaryChipColors(backgroundColor = WearColors.Surface),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    item {
                        Chip(
                            onClick = { subScreen = WatchSubScreen.MAIN },
                            label = { Text("Batal", fontSize = 12.sp) },
                            colors = ChipDefaults.chipColors(backgroundColor = Color(0xFF1F2937)),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            WatchSubScreen.CONFIRM_STOP -> {
                Column(
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 18.dp)
                ) {
                    Text(
                        text = "Selesai & Simpan?",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = String.format(Locale.US, "%.2f km • %d transit", uiState.telemetry.distanceMeters / 1000.0, uiState.telemetry.stopCount),
                        color = WearColors.TextSecondary,
                        fontSize = 11.sp
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Button(
                            onClick = { subScreen = WatchSubScreen.MAIN },
                            colors = ButtonDefaults.secondaryButtonColors(backgroundColor = Color(0xFF334155))
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Batal")
                        }
                        Button(
                            onClick = {
                                hapticTick(context)
                                onStopSave()
                                subScreen = WatchSubScreen.MAIN
                            },
                            colors = ButtonDefaults.primaryButtonColors(backgroundColor = WearColors.Red)
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = "Simpan")
                        }
                    }
                }
            }

            WatchSubScreen.MAIN -> {
                if (!isRideActive) {
                    IdleWatchView(
                        uiState = uiState,
                        hrEnabled = hrEnabled,
                        listState = listState,
                        onToggleHr = {
                            hapticTick(context)
                            onToggleHr()
                        },
                        onRefresh = {
                            hapticTick(context)
                            onRefresh()
                        },
                        onStartGps = {
                            hapticTick(context)
                            onStartGps()
                        },
                        onStartSim = {
                            hapticTick(context)
                            onStartSim()
                        }
                    )
                } else {
                    ActiveRideWatchView(
                        uiState = uiState,
                        localBpm = localBpm,
                        hrEnabled = hrEnabled,
                        listState = listState,
                        onToggleHr = {
                            hapticTick(context)
                            onToggleHr()
                        },
                        onOpenTransit = { subScreen = WatchSubScreen.PICK_TRANSIT },
                        onTogglePause = {
                            hapticTick(context)
                            if (status == "PAUSED") onResume() else onPause()
                        },
                        onRequestStop = { subScreen = WatchSubScreen.CONFIRM_STOP }
                    )
                }
            }
        }
    }
}

@Composable
private fun IdleWatchView(
    uiState: WearRemoteUiState,
    hrEnabled: Boolean,
    listState: androidx.wear.compose.foundation.lazy.ScalingLazyListState,
    onToggleHr: () -> Unit,
    onRefresh: () -> Unit,
    onStartGps: () -> Unit,
    onStartSim: () -> Unit
) {
    ScalingLazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = 26.dp, bottom = 26.dp, start = 14.dp, end = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "MotoTrack",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = if (uiState.isPhoneConnected) {
                        "● HP Terhubung (GPS di HP)"
                    } else {
                        "○ HP Belum Terhubung"
                    },
                    color = if (uiState.isPhoneConnected) WearColors.Emerald else WearColors.Amber,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center
                )
            }
        }

        uiState.lastFeedback?.let { msg ->
            item {
                Text(
                    text = msg,
                    color = WearColors.Cyan,
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }

        item {
            Chip(
                onClick = onStartGps,
                icon = { Icon(Icons.Rounded.TwoWheeler, contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = { Text("Mulai Motor", fontSize = 13.sp, fontWeight = FontWeight.Bold) },
                colors = ChipDefaults.primaryChipColors(backgroundColor = WearColors.Orange),
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Chip(
                onClick = onToggleHr,
                icon = {
                    Icon(
                        imageVector = if (hrEnabled) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = null,
                        tint = if (hrEnabled) WearColors.Rose else WearColors.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = {
                    Text(
                        text = if (hrEnabled) "Sensor BPM: ON" else "Sensor BPM: OFF",
                        fontSize = 11.sp,
                        color = if (hrEnabled) WearColors.Rose else WearColors.TextSecondary
                    )
                },
                colors = ChipDefaults.secondaryChipColors(backgroundColor = WearColors.Surface),
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Chip(
                onClick = onStartSim,
                icon = { Icon(Icons.Rounded.Science, contentDescription = null, tint = WearColors.Cyan, modifier = Modifier.size(16.dp)) },
                label = { Text("Simulasi", fontSize = 12.sp, color = WearColors.Cyan) },
                colors = ChipDefaults.secondaryChipColors(backgroundColor = WearColors.Surface),
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Chip(
                onClick = onRefresh,
                icon = { Icon(Icons.Rounded.Refresh, contentDescription = null, tint = WearColors.TextSecondary, modifier = Modifier.size(15.dp)) },
                label = { Text("Cek HP", fontSize = 11.sp, color = WearColors.TextSecondary) },
                colors = ChipDefaults.secondaryChipColors(backgroundColor = Color(0xFF111827)),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ActiveRideWatchView(
    uiState: WearRemoteUiState,
    localBpm: Int,
    hrEnabled: Boolean,
    listState: androidx.wear.compose.foundation.lazy.ScalingLazyListState,
    onToggleHr: () -> Unit,
    onOpenTransit: () -> Unit,
    onTogglePause: () -> Unit,
    onRequestStop: () -> Unit
) {
    val t = uiState.telemetry
    val isPaused = t.status == "PAUSED"
    val isSaving = t.status == "SAVING"
    val hasTransit = t.activeTransitLabel.isNotBlank()
    val shownBpm = if (localBpm > 0) localBpm else t.latestHeartRateBpm

    ScalingLazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = 24.dp, bottom = 28.dp, start = 12.dp, end = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            val badgeText = when {
                isSaving -> "MENYIMPAN..."
                isPaused -> "DIJEDA"
                hasTransit -> "TRANSIT"
                t.isSimulation -> "SIMULASI"
                t.isStationaryPowerSave -> "HEMAT • DIAM"
                else -> "MEREKAM • ${t.batteryModeLabel.uppercase(Locale.US)}"
            }
            val badgeColor = when {
                isPaused -> WearColors.Amber
                hasTransit -> WearColors.Orange
                t.isSimulation -> WearColors.Cyan
                else -> WearColors.Emerald
            }
            Box(
                modifier = Modifier
                    .background(badgeColor.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(text = badgeText, color = badgeColor, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Big AMOLED Speedometer + Heart Rate pill
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = String.format(Locale.US, "%.0f", t.speedKmh),
                    color = speedColor(t.speedKmh),
                    fontSize = 42.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 42.sp
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "km/j",
                        color = WearColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (hrEnabled) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .background(Color(0x33FB7185), RoundedCornerShape(8.dp))
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Favorite,
                                contentDescription = null,
                                tint = WearColors.Rose,
                                modifier = Modifier.size(10.dp)
                            )
                            Text(
                                text = if (shownBpm > 0) "$shownBpm BPM" else "--",
                                color = WearColors.Rose,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth()
            ) {
                MetricMini("Durasi", formatClock(t.totalDurationMs))
                MetricMini("Jarak", String.format(Locale.US, "%.2f", t.distanceMeters / 1000.0) + "k")
                MetricMini("Transit", "${t.stopCount}")
            }
        }

        if (hasTransit) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .background(Color(0x33F97316), RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Rounded.Flag, contentDescription = null, tint = WearColors.Orange, modifier = Modifier.size(12.dp))
                    Text(
                        text = "${t.activeTransitLabel} (${t.activeTransitDurationSec / 60}m${t.activeTransitDurationSec % 60}d)",
                        color = Color(0xFFFDBA74),
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else if (t.candidateStopElapsedSec >= 5L && !isPaused) {
            item {
                Text(
                    text = "Diam ${t.candidateStopElapsedSec}d (Transit dlm ${t.candidateStopRemainingSec}d)",
                    color = WearColors.Amber,
                    fontSize = 9.sp,
                    textAlign = TextAlign.Center
                )
            }
        }

        uiState.lastFeedback?.let { msg ->
            item {
                Text(text = msg, color = WearColors.Cyan, fontSize = 10.sp, textAlign = TextAlign.Center)
            }
        }

        item {
            Chip(
                enabled = !isSaving,
                onClick = onOpenTransit,
                icon = { Icon(Icons.Rounded.AddLocationAlt, contentDescription = null, tint = WearColors.Orange, modifier = Modifier.size(16.dp)) },
                label = { Text("Tandai Transit", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                colors = ChipDefaults.secondaryChipColors(backgroundColor = WearColors.Surface),
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Chip(
                enabled = !isSaving,
                onClick = onToggleHr,
                icon = {
                    Icon(
                        if (hrEnabled) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = null,
                        tint = if (hrEnabled) WearColors.Rose else WearColors.TextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                },
                label = { Text(if (hrEnabled) "BPM Aktif (Hemat)" else "Aktifkan BPM", fontSize = 11.sp) },
                colors = ChipDefaults.secondaryChipColors(backgroundColor = Color(0xFF1A1F33)),
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    enabled = !isSaving,
                    onClick = onTogglePause,
                    colors = ButtonDefaults.primaryButtonColors(
                        backgroundColor = if (isPaused) WearColors.Emerald else Color(0xFF334155)
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = if (isPaused) "Lanjut" else "Jeda"
                    )
                }
                Button(
                    enabled = !isSaving,
                    onClick = onRequestStop,
                    colors = ButtonDefaults.primaryButtonColors(backgroundColor = WearColors.Red),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = "Selesai")
                }
            }
        }
    }
}

@Composable
private fun MetricMini(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(text = label, color = WearColors.TextSecondary, fontSize = 9.sp)
    }
}

private fun speedColor(speedKmh: Float): Color = when {
    speedKmh < 20f -> WearColors.Red
    speedKmh < 40f -> WearColors.Amber
    speedKmh < 60f -> WearColors.Emerald
    speedKmh < 80f -> WearColors.Blue
    else -> WearColors.Violet
}

private fun formatClock(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

private fun hapticTick(context: Context) {
    try {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        vibrator.vibrate(VibrationEffect.createOneShot(30L, VibrationEffect.DEFAULT_AMPLITUDE))
    } catch (_: Exception) {
    }
}
