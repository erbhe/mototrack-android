package id.mototrack.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Watch
import id.mototrack.app.data.preferences.AppPreferences
import id.mototrack.app.data.preferences.BatteryMode
import id.mototrack.app.data.preferences.MapProvider
import id.mototrack.app.data.preferences.UserSettings
import id.mototrack.app.data.repository.RideRepository
import id.mototrack.app.domain.roads.ApiKeyTestResult
import id.mototrack.app.domain.roads.GoogleRoadsSnapper
import id.mototrack.app.domain.roads.OsrmRoadSnapper
import id.mototrack.app.ui.theme.MotoColors
import id.mototrack.app.wear.WearTelemetryBroadcaster
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    preferences: AppPreferences,
    repository: RideRepository,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var apiKeyInput by remember(settings.runtimeGoogleApiKey) { mutableStateOf(settings.runtimeGoogleApiKey) }
    var showKey by remember { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf(false) }
    var isTestingKey by remember { mutableStateOf(false) }
    var isTestingOsrm by remember { mutableStateOf(false) }
    var osrmTestResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var testResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var savedBanner by remember { mutableStateOf<String?>(null) }
    var connectedWatches by remember { mutableStateOf<List<String>?>(null) }
    var isCheckingWatch by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MotoColors.Background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Pengaturan",
            color = MotoColors.TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )

        // Battery Mode Card
        SettingsCard(title = "Mode Baterai GPS", icon = {
            Icon(Icons.Rounded.BatterySaver, contentDescription = null, tint = MotoColors.Emerald, modifier = Modifier.size(18.dp))
        }) {
            Text(
                text = "Pilih keseimbangan antara penghematan baterai HP dan kerapatan titik GPS:",
                color = MotoColors.TextSecondary,
                fontSize = 12.sp
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BatteryMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.batteryMode == mode,
                        onClick = { scope.launch { preferences.setBatteryMode(mode) } },
                        label = { Text(mode.displayName, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = if (mode == BatteryMode.BALANCED_TOURING) MotoColors.Emerald else MotoColors.PrimaryOrange,
                            selectedLabelColor = if (mode == BatteryMode.BALANCED_TOURING) Color(0xFF042F2E) else Color.White
                        )
                    )
                }
            }
            Text(
                text = if (settings.batteryMode == BatteryMode.BALANCED_TOURING) {
                    "✓ Interval adaptif 3 dtk + batching 4,5 dtk saat jalan, otomatis turun ke 20 dtk saat transit/berhenti, serta bulk-write DB tiap 15 titik."
                } else {
                    "• Polling GPS rapat 1,5 dtk saat jalan (8 dtk saat transit). Konsumsi baterai lebih tinggi."
                },
                color = MotoColors.TextMuted,
                fontSize = 11.sp
            )
        }

        // Motor Profile & Monthly Fuel Price Card
        val idrFormat = remember { java.text.NumberFormat.getNumberInstance(java.util.Locale("id", "ID")) }
        var ccInput by remember(settings.motorCc) { mutableStateOf(settings.motorCc.toString()) }
        var customKmlInput by remember(settings.customKmPerLiter) {
            mutableStateOf(if (settings.customKmPerLiter > 0.0) String.format(java.util.Locale.US, "%.1f", settings.customKmPerLiter) else "")
        }
        var fuelPriceInput by remember(settings.fuelPriceIdr) { mutableStateOf(settings.fuelPriceIdr.toString()) }
        var isCheckingFuelPrice by remember { mutableStateOf(false) }

        val previewKmL = remember(settings.motorType, settings.motorCc, settings.motorCondition, settings.customKmPerLiter) {
            id.mototrack.app.domain.fuel.FuelEstimator.baseEfficiencyKmPerLiter(
                settings.motorType,
                settings.motorCc,
                settings.motorCondition,
                settings.customKmPerLiter
            )
        }

        SettingsCard(title = "Profil Motor & Estimasi BBM (Opsi B)") {
            Text(
                text = "Basis efisiensi saat ini: ${String.format(java.util.Locale.US, "%.1f", previewKmL)} km/L (disesuaikan kecepatan & tanjakan).",
                color = MotoColors.Emerald,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )

            Text("Jenis Motor", color = MotoColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                id.mototrack.app.data.preferences.MotorType.entries.forEach { type ->
                    FilterChip(
                        selected = settings.motorType == type,
                        onClick = { scope.launch { preferences.setMotorType(type) } },
                        label = { Text(type.displayName, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MotoColors.PrimaryOrange,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }

            Text("Kapasitas Mesin (CC)", color = MotoColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(110, 125, 150, 160, 250, 500).forEach { cc ->
                    FilterChip(
                        selected = settings.motorCc == cc,
                        onClick = {
                            ccInput = cc.toString()
                            scope.launch { preferences.setMotorCc(cc) }
                        },
                        label = { Text("${cc}cc", fontSize = 11.sp) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = ccInput,
                    onValueChange = { ccInput = it.filter { ch -> ch.isDigit() }.take(4) },
                    label = { Text("CC Custom", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = customKmlInput,
                    onValueChange = { customKmlInput = it.filter { ch -> ch.isDigit() || ch == '.' }.take(5) },
                    label = { Text("km/L Manual (opt)", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1.2f)
                )
                Button(
                    onClick = {
                        scope.launch {
                            ccInput.toIntOrNull()?.let { preferences.setMotorCc(it) }
                            val kml = customKmlInput.toDoubleOrNull() ?: 0.0
                            preferences.setCustomKmPerLiter(kml)
                            savedBanner = "Profil motor disimpan."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MotoColors.Emerald)
                ) {
                    Text("OK", color = Color(0xFF042F2E), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }

            Text("Kondisi Motor", color = MotoColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                id.mototrack.app.data.preferences.MotorCondition.entries.forEach { cond ->
                    FilterChip(
                        selected = settings.motorCondition == cond,
                        onClick = { scope.launch { preferences.setMotorCondition(cond) } },
                        label = { Text(cond.displayName, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MotoColors.Cyan,
                            selectedLabelColor = Color(0xFF042F2E)
                        )
                    )
                }
            }

            Text("Jenis & Harga BBM (Update Awal Bulan)", color = MotoColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                id.mototrack.app.data.preferences.FuelType.entries.forEach { ft ->
                    FilterChip(
                        selected = settings.fuelType == ft,
                        onClick = {
                            if (ft != id.mototrack.app.data.preferences.FuelType.CUSTOM) {
                                fuelPriceInput = ft.defaultPriceIdr.toString()
                            }
                            scope.launch { preferences.setFuelType(ft, applyDefaultPrice = true) }
                        },
                        label = { Text(ft.displayName, fontSize = 10.sp) }
                    )
                }
            }

            if (settings.isFuelPriceStaleForCurrentMonth) {
                Surface(
                    color = Color(0x33F59E0B),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "⚠ Bulan baru (${id.mototrack.app.data.preferences.currentYearMonth()}) — periksa harga terbaru di Pertamina Patra Niaga & simpan jika berubah.",
                        color = Color(0xFFFDE68A),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = fuelPriceInput,
                    onValueChange = { fuelPriceInput = it.filter { ch -> ch.isDigit() }.take(6) },
                    label = { Text("Harga Rp/L (${settings.fuelPriceUpdatedMonth})", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1.3f)
                )
                Button(
                    onClick = {
                        val price = fuelPriceInput.toIntOrNull()
                        if (price != null && price in 1_000..100_000) {
                            scope.launch {
                                preferences.setFuelPrice(price, "Manual (${id.mototrack.app.data.preferences.currentYearMonth()})")
                                savedBanner = "Harga BBM diperbarui: Rp ${idrFormat.format(price)}/L."
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MotoColors.PrimaryOrange)
                ) {
                    Text("Simpan", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Cek otomatis awal bulan", color = MotoColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text(settings.fuelPriceSourceNote, color = MotoColors.TextMuted, fontSize = 10.sp)
                }
                Switch(
                    checked = settings.autoCheckFuelPriceMonthly,
                    onCheckedChange = { enabled -> scope.launch { preferences.setAutoCheckFuelPriceMonthly(enabled) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = MotoColors.Emerald)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    enabled = !isCheckingFuelPrice,
                    onClick = {
                        isCheckingFuelPrice = true
                        scope.launch {
                            val res = id.mototrack.app.domain.fuel.FuelPriceUpdater.checkMonthlyPrice(settings.fuelType)
                            preferences.markFuelPriceChecked(res.sourceNote, res.parsedPriceIdr)
                            res.parsedPriceIdr?.let { fuelPriceInput = it.toString() }
                            savedBanner = if (res.updated && res.parsedPriceIdr != null) {
                                "Harga diperbarui: Rp ${idrFormat.format(res.parsedPriceIdr)}/L"
                            } else {
                                res.sourceNote
                            }
                            isCheckingFuelPrice = false
                        }
                    },
                    border = BorderStroke(1.dp, MotoColors.Emerald),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (isCheckingFuelPrice) "Mengecek..." else "Cek Harga", color = MotoColors.Emerald, fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = {
                        try {
                            val i = android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(id.mototrack.app.domain.fuel.FuelPriceUpdater.PERTAMINA_OFFICIAL_URL)
                            )
                            context.startActivity(i)
                        } catch (_: Exception) {
                        }
                    },
                    border = BorderStroke(1.dp, MotoColors.Cyan),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Web Pertamina", color = MotoColors.Cyan, fontSize = 11.sp)
                }
            }
        }

        // Samsung Galaxy Watch 8 Remote Companion + Heart Rate Card
        SettingsCard(title = "Samsung Galaxy Watch 8 (Remote + HR)", icon = {
            Icon(Icons.Rounded.Watch, contentDescription = null, tint = MotoColors.Cyan, modifier = Modifier.size(18.dp))
        }) {
            Text(
                text = "GPS tetap direkam di HP agar baterai jam awet. Sensor detak jantung (BPM) berjalan opsional & di-batch tiap 10 dtk di jam lalu dikirim via Bluetooth.",
                color = MotoColors.TextSecondary,
                fontSize = 12.sp
            )
            Text(
                text = "Instal file APK pendamping MotoTrack-GalaxyWatch-v1.3.0-debug.apk pada Galaxy Watch 8 Anda.",
                color = MotoColors.TextMuted,
                fontSize = 11.sp
            )
            OutlinedButton(
                enabled = !isCheckingWatch,
                onClick = {
                    isCheckingWatch = true
                    scope.launch {
                        connectedWatches = WearTelemetryBroadcaster.getConnectedWatchNames(context)
                        isCheckingWatch = false
                    }
                },
                border = BorderStroke(1.dp, MotoColors.Cyan),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isCheckingWatch) {
                    CircularProgressIndicator(strokeWidth = 2.dp, color = MotoColors.Cyan, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Mengecek koneksi jam...", color = MotoColors.Cyan, fontSize = 12.sp)
                } else {
                    Text("Cek Koneksi Watch", color = MotoColors.Cyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            connectedWatches?.let { names ->
                Surface(
                    color = if (names.isNotEmpty()) Color(0x2810B981) else Color(0x28F59E0B),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (names.isNotEmpty()) {
                            "✓ Terhubung dengan: ${names.joinToString(", ")}"
                        } else {
                            "Belum ada Galaxy Watch / Wear OS terhubung. Pastikan Bluetooth & Galaxy Wearable aktif."
                        },
                        color = if (names.isNotEmpty()) MotoColors.Emerald else Color(0xFFFDE68A),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }

        // Map Provider & Basemap Style Selection Card
        SettingsCard(title = "Basemap Default & Snap-to-Road", icon = {
            Icon(Icons.Rounded.Map, contentDescription = null, tint = MotoColors.Emerald, modifier = Modifier.size(18.dp))
        }) {
            Text(
                text = "Basemap Default (semua 100% gratis):",
                color = MotoColors.TextSecondary,
                fontSize = 12.sp
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                id.mototrack.app.data.preferences.BasemapStyle.entries.forEach { style ->
                    FilterChip(
                        selected = settings.basemapStyle == style,
                        onClick = { scope.launch { preferences.setBasemapStyle(style) } },
                        label = {
                            Text(
                                text = if (style == id.mototrack.app.data.preferences.BasemapStyle.OSM_DARK) "${style.label} ★" else style.label,
                                fontSize = 11.sp
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MotoColors.Cyan,
                            selectedLabelColor = Color(0xFF042F2E)
                        )
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = "Layanan Snap-to-Road:",
                color = MotoColors.TextSecondary,
                fontSize = 12.sp
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = settings.mapProvider == MapProvider.OSM,
                    onClick = { scope.launch { preferences.setMapProvider(MapProvider.OSM) } },
                    label = { Text("OpenStreetMap + OSRM (Gratis) ★", fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MotoColors.Emerald,
                        selectedLabelColor = Color(0xFF042F2E)
                    )
                )
                FilterChip(
                    selected = settings.mapProvider == MapProvider.GOOGLE,
                    onClick = { scope.launch { preferences.setMapProvider(MapProvider.GOOGLE) } },
                    label = { Text("Google Maps (API Key)", fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MotoColors.PrimaryOrange,
                        selectedLabelColor = Color.White
                    )
                )
            }

            if (settings.mapProvider == MapProvider.OSM) {
                Surface(
                    color = Color(0x2810B981),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "✓ 100% Gratis tanpa API Key & tanpa kartu kredit. Peta jalan OpenStreetMap otomatis tersimpan di cache HP.",
                        color = MotoColors.Emerald,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                OutlinedButton(
                    enabled = !isTestingOsrm,
                    onClick = {
                        isTestingOsrm = true
                        osrmTestResult = null
                        scope.launch {
                            when (val res = OsrmRoadSnapper.testConnection()) {
                                is ApiKeyTestResult.Success -> osrmTestResult = true to res.message
                                is ApiKeyTestResult.Failure -> osrmTestResult = false to res.message
                            }
                            isTestingOsrm = false
                        }
                    },
                    border = BorderStroke(1.dp, MotoColors.Emerald),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isTestingOsrm) {
                        CircularProgressIndicator(strokeWidth = 2.dp, color = MotoColors.Emerald, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Menguji server OSRM...", color = MotoColors.Emerald, fontSize = 12.sp)
                    } else {
                        Text("Tes Koneksi OSRM Snap-to-Road", color = MotoColors.Emerald, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                osrmTestResult?.let { (ok, msg) ->
                    Surface(
                        color = if (ok) Color(0x2810B981) else Color(0x28EF4444),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(10.dp)
                        ) {
                            Icon(
                                imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = if (ok) MotoColors.Emerald else MotoColors.Red,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = msg,
                                color = if (ok) MotoColors.Emerald else Color(0xFFFCA5A5),
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }

        // Google Cloud API Key Card (Shown when Google Maps provider is selected)
        AnimatedVisibility(visible = settings.mapProvider == MapProvider.GOOGLE) {
            SettingsCard(title = "Google Cloud API Key", icon = {
                Icon(Icons.Rounded.Key, contentDescription = null, tint = MotoColors.PrimaryOrange, modifier = Modifier.size(18.dp))
            }) {
                Text(
                    text = "Digunakan untuk Google Maps & Google Roads API (Snap-to-Road agar jalur akurat menempel di jalan).",
                    color = MotoColors.TextSecondary,
                    fontSize = 12.sp
                )

                if (settings.buildTimeApiKey.isNotEmpty()) {
                    Surface(
                        color = Color(0x2810B981),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "✓ API Key bawaan build (MAPS_API_KEY) aktif untuk Google Maps SDK native.",
                            color = MotoColors.Emerald,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = {
                        apiKeyInput = it
                        testResult = null
                    },
                    label = { Text("Masukkan API Key (AIza...)") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "Tampilkan/Sembunyikan"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            scope.launch {
                                preferences.setGoogleApiKey(apiKeyInput)
                                savedBanner = if (apiKeyInput.isBlank()) "API Key dikosongkan." else "Google Cloud API Key disimpan."
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MotoColors.PrimaryOrange),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Simpan Key", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        enabled = !isTestingKey,
                        onClick = {
                            val targetKey = apiKeyInput.trim().ifEmpty { settings.buildTimeApiKey }
                            isTestingKey = true
                            testResult = null
                            scope.launch {
                                when (val res = GoogleRoadsSnapper.testApiKey(targetKey)) {
                                    is ApiKeyTestResult.Success -> testResult = true to res.message
                                    is ApiKeyTestResult.Failure -> testResult = false to res.message
                                }
                                isTestingKey = false
                            }
                        },
                        border = BorderStroke(1.dp, MotoColors.Emerald),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1.1f)
                    ) {
                        if (isTestingKey) {
                            CircularProgressIndicator(strokeWidth = 2.dp, color = MotoColors.Emerald, modifier = Modifier.size(14.dp))
                        } else {
                            Text("Tes Roads API", color = MotoColors.Emerald, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                testResult?.let { (ok, msg) ->
                    Surface(
                        color = if (ok) Color(0x2810B981) else Color(0x28EF4444),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(10.dp)
                        ) {
                            Icon(
                                imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = if (ok) MotoColors.Emerald else MotoColors.Red,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = msg,
                                color = if (ok) MotoColors.Emerald else Color(0xFFFCA5A5),
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                // Collapsible Google Cloud Setup Checklist
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showGuide = !showGuide }
                        .padding(vertical = 4.dp)
                ) {
                    Text(
                        text = "Panduan Aktivasi API di Google Cloud",
                        color = MotoColors.Cyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = if (showGuide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MotoColors.Cyan
                    )
                }
                AnimatedVisibility(visible = showGuide) {
                    Surface(
                        color = MotoColors.SurfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("1. Buka Google Cloud Console → Buat/Pilih Project.", color = MotoColors.TextPrimary, fontSize = 11.sp)
                            Text("2. Aktifkan Billing (wajib agar Roads API & Maps aktif).", color = MotoColors.TextPrimary, fontSize = 11.sp)
                            Text("3. Aktifkan 3 API berikut di API Library:", color = MotoColors.TextPrimary, fontSize = 11.sp)
                            Text("   • Maps JavaScript API (untuk peta langsung di APK)", color = MotoColors.Emerald, fontSize = 11.sp)
                            Text("   • Roads API (untuk Snap-to-Road presisi jalan)", color = MotoColors.Emerald, fontSize = 11.sp)
                            Text("   • Maps SDK for Android (opsional jika build di Android Studio)", color = MotoColors.TextSecondary, fontSize = 11.sp)
                            Text("4. Buat Credentials → API Key, lalu tempel di kolom atas.", color = MotoColors.TextPrimary, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // Stop & Transit Detection Card
        SettingsCard(title = "Deteksi Berhenti & Transit") {
            Text(
                text = "Durasi minimum berhenti untuk otomatis dicatat sebagai transit (lampu merah singkat di bawah batas ini diabaikan).",
                color = MotoColors.TextSecondary,
                fontSize = 12.sp
            )
            val durations = listOf(
                30 to "30 dtk",
                60 to "1 mnt",
                120 to "2 mnt ★",
                180 to "3 mnt",
                300 to "5 mnt",
                600 to "10 mnt"
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                durations.forEach { (sec, label) ->
                    FilterChip(
                        selected = settings.minStopDurationSeconds == sec,
                        onClick = { scope.launch { preferences.setMinStopDurationSeconds(sec) } },
                        label = { Text(label, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MotoColors.PrimaryOrange,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Radius deteksi diam: ${settings.stopRadiusMeters} meter",
                color = MotoColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Slider(
                value = settings.stopRadiusMeters.toFloat(),
                onValueChange = { value ->
                    scope.launch { preferences.setStopRadiusMeters(value.toInt()) }
                },
                valueRange = 15f..50f,
                colors = SliderDefaults.colors(
                    thumbColor = MotoColors.PrimaryOrange,
                    activeTrackColor = MotoColors.PrimaryOrange
                )
            )
        }

        // Zones & Automation Card
        SettingsCard(title = "Zona Jalur & Otomatisasi") {
            Text(
                text = "Interval default Zona Waktu",
                color = MotoColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5, 10, 15).forEach { min ->
                    FilterChip(
                        selected = settings.defaultTimeZoneMinutes == min,
                        onClick = { scope.launch { preferences.setDefaultTimeZoneMinutes(min) } },
                        label = { Text("$min menit", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MotoColors.Cyan,
                            selectedLabelColor = Color(0xFF042F2E)
                        )
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto Snap-to-Road saat selesai", color = MotoColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(
                        text = if (settings.mapProvider == MapProvider.OSM) {
                            "Otomatis menyelaraskan rute ke jalan via OSRM (gratis) saat selesai."
                        } else {
                            "Otomatis memanggil Google Roads API saat menekan Selesai."
                        },
                        color = MotoColors.TextMuted,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = settings.autoSnapToRoad,
                    onCheckedChange = { enabled -> scope.launch { preferences.setAutoSnapToRoad(enabled) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = MotoColors.Emerald)
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Paksa Kanvas Offline", color = MotoColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text("Hemat kuota data peta dengan mode kanvas vektor gelap.", color = MotoColors.TextMuted, fontSize = 11.sp)
                }
                Switch(
                    checked = settings.preferOfflineCanvas,
                    onCheckedChange = { enabled -> scope.launch { preferences.setPreferOfflineCanvas(enabled) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = MotoColors.PrimaryOrange)
                )
            }
        }

        // Demo Data Restore Card
        SettingsCard(title = "Data Contoh") {
            OutlinedButton(
                onClick = {
                    scope.launch {
                        val added = repository.restoreDemoRides()
                        savedBanner = if (added > 0) "$added rute contoh ditambahkan ke Riwayat." else "Semua rute contoh sudah ada di Riwayat."
                    }
                },
                border = BorderStroke(1.dp, MotoColors.SurfaceBorder),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Restore, contentDescription = null, tint = MotoColors.Cyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Muat Ulang Rute Contoh (Demo)", color = MotoColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        savedBanner?.let { msg ->
            Surface(
                color = Color(0x2806B6D4),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(msg, color = MotoColors.Cyan, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SettingsCard(
    title: String,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Surface(
        color = MotoColors.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MotoColors.SurfaceBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                icon?.invoke()
                Text(text = title, color = MotoColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            content()
        }
    }
}
