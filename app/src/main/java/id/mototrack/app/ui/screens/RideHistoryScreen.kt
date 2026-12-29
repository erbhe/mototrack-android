package id.mototrack.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.mototrack.app.domain.model.RideSummary
import id.mototrack.app.ui.theme.MotoColors
import id.mototrack.app.ui.util.Formatters

@Composable
fun RideHistoryScreen(
    rides: List<RideSummary>,
    onOpenRide: (Long) -> Unit,
    onDeleteRide: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var pendingDelete by remember { mutableStateOf<RideSummary?>(null) }

    val totalDistanceMeters = remember(rides) { rides.sumOf { it.distanceMeters } }
    val totalDurationMs = remember(rides) { rides.sumOf { it.totalDurationMs } }
    val totalStops = remember(rides) { rides.sumOf { it.stopCount } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MotoColors.Background)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(14.dp))
        Text(
            text = "Riwayat Perjalanan",
            color = MotoColors.TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Ketuk rute untuk memutar animasi & menganalisis zona",
            color = MotoColors.TextSecondary,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(12.dp))

        // Aggregate Summary Banner
        Surface(
            color = MotoColors.Surface,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, MotoColors.SurfaceBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SummaryStat("Total Rute", "${rides.size}", MotoColors.PrimaryOrange)
                SummaryStat("Total Jarak", Formatters.formatDistanceKm(totalDistanceMeters), MotoColors.Emerald)
                SummaryStat("Durasi", Formatters.formatDurationHumanMs(totalDurationMs), MotoColors.Cyan)
                SummaryStat("Transit", "$totalStops", MotoColors.Amber)
            }
        }

        Spacer(Modifier.height(14.dp))

        if (rides.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Route, contentDescription = null, tint = MotoColors.TextMuted, modifier = Modifier.size(48.dp))
                    Text("Belum ada perjalanan tersimpan", color = MotoColors.TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("Mulai berkendara dari tab Lacak atau muat rute contoh di Pengaturan.", color = MotoColors.TextMuted, fontSize = 12.sp)
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(rides, key = { it.id }) { ride ->
                    RideHistoryCard(
                        ride = ride,
                        onClick = { onOpenRide(ride.id) },
                        onDeleteClick = { pendingDelete = ride }
                    )
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = MotoColors.Surface,
            title = { Text("Hapus Perjalanan?", color = MotoColors.TextPrimary) },
            text = {
                Text(
                    "\"${target.title}\" beserta seluruh titik GPS dan riwayat transit akan dihapus permanen.",
                    color = MotoColors.TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteRide(target.id)
                        pendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MotoColors.Red)
                ) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Batal", color = MotoColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun SummaryStat(label: String, value: String, accent: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, color = accent, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
        Text(text = label, color = MotoColors.TextMuted, fontSize = 10.sp)
    }
}

@Composable
private fun RideHistoryCard(
    ride: RideSummary,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Surface(
        color = MotoColors.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MotoColors.SurfaceBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = ride.title,
                        color = MotoColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = Formatters.formatDateTime(ride.startTimeMillis),
                        color = MotoColors.TextMuted,
                        fontSize = 11.sp
                    )
                }
                IconButton(
                    onClick = onDeleteClick,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Hapus rute",
                        tint = MotoColors.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RideBadge(Icons.Rounded.Route, Formatters.formatDistanceKm(ride.distanceMeters), MotoColors.Emerald)
                RideBadge(Icons.Rounded.Timer, Formatters.formatDurationHumanMs(ride.totalDurationMs), MotoColors.Cyan)
                RideBadge(Icons.Rounded.Speed, "${Formatters.formatSpeedInt(ride.avgSpeedKmh)} km/j", MotoColors.Blue)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = if (ride.isSnappedToRoad) Color(0x2810B981) else Color(0x2864748B),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            if (ride.isSnappedToRoad) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MotoColors.Emerald, modifier = Modifier.size(11.dp))
                            }
                            Text(
                                text = if (ride.isSnappedToRoad) "Akurat (Snap-to-Road)" else "GPS Asli",
                                color = if (ride.isSnappedToRoad) MotoColors.Emerald else MotoColors.TextSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (ride.stopCount > 0) {
                        Surface(
                            color = Color(0x28F97316),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Icon(Icons.Rounded.Flag, contentDescription = null, tint = MotoColors.PrimaryOrange, modifier = Modifier.size(11.dp))
                                Text(
                                    text = "${ride.stopCount} transit",
                                    color = Color(0xFFFDBA74),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.PlayCircle, contentDescription = null, tint = MotoColors.PrimaryOrange, modifier = Modifier.size(16.dp))
                    Text("Putar", color = MotoColors.PrimaryOrange, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun RideBadge(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color) {
    Surface(
        color = MotoColors.SurfaceElevated,
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(13.dp))
            Text(text = text, color = MotoColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
