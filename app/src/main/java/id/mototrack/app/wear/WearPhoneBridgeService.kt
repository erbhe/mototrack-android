package id.mototrack.app.wear

import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import id.mototrack.app.domain.model.TransitCategory
import id.mototrack.app.service.RideTrackingService
import id.mototrack.app.service.TrackingStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Receives remote control commands from Samsung Galaxy Watch 8 via Bluetooth Wearable Data Layer
 * and forwards them to RideTrackingService on the phone.
 */
class WearPhoneBridgeService : WearableListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMessageReceived(messageEvent: MessageEvent) {
        val sourceNodeId = messageEvent.sourceNodeId
        when (messageEvent.path) {
            WearProtocol.CMD_PING -> {
                serviceScope.launch {
                    WearTelemetryBroadcaster.broadcastState(this@WearPhoneBridgeService, TrackingStateHolder.state.value)
                }
            }

            WearProtocol.CMD_START_GPS -> {
                val hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                val hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                if (!hasFine && !hasCoarse) {
                    notifyWatch(sourceNodeId, "Izinkan akses lokasi GPS di HP terlebih dahulu.")
                    return
                }
                startTrackingSafely(sourceNodeId, RideTrackingService.ACTION_START_GPS, "Memulai GPS di HP...")
            }

            WearProtocol.CMD_START_SIM -> {
                startTrackingSafely(sourceNodeId, RideTrackingService.ACTION_START_SIM, "Memulai simulasi di HP...")
            }

            WearProtocol.CMD_PAUSE -> {
                sendCommandSafely(sourceNodeId, RideTrackingService.ACTION_PAUSE, "Perekaman dijeda")
            }

            WearProtocol.CMD_RESUME -> {
                sendCommandSafely(sourceNodeId, RideTrackingService.ACTION_RESUME, "Perekaman dilanjutkan")
            }

            WearProtocol.CMD_STOP_SAVE -> {
                sendCommandSafely(sourceNodeId, RideTrackingService.ACTION_STOP_AND_SAVE, "Menyimpan perjalanan di HP...")
            }

            WearProtocol.CMD_MARK_TRANSIT -> {
                val code = messageEvent.data.toString(Charsets.UTF_8).trim().ifEmpty { "PARKIR" }
                val cat = TransitCategory.fromCode(code)
                try {
                    RideTrackingService.sendCommand(this, RideTrackingService.ACTION_MARK_TRANSIT) {
                        putExtra(RideTrackingService.EXTRA_TRANSIT_CATEGORY, cat.code)
                        putExtra(RideTrackingService.EXTRA_TRANSIT_LABEL, cat.displayName)
                    }
                    notifyWatch(sourceNodeId, "Transit ditandai: ${cat.displayName}")
                } catch (_: Exception) {
                    notifyWatch(sourceNodeId, "Gagal menandai transit. Buka MotoTrack di HP.")
                }
            }

            WearProtocol.PATH_HR_BATCH -> {
                val batch = WearProtocol.decodeHeartRateBatch(messageEvent.data)
                if (batch != null && batch.samples.isNotEmpty()) {
                    TrackingStateHolder.recordHeartRateSamples(batch.samples)
                }
            }

            WearProtocol.CMD_TOGGLE_HR -> {
                val enabled = messageEvent.data.toString(Charsets.UTF_8).trim() != "false"
                TrackingStateHolder.setHrMonitoringEnabled(enabled)
                serviceScope.launch {
                    WearTelemetryBroadcaster.broadcastState(
                        this@WearPhoneBridgeService,
                        TrackingStateHolder.state.value,
                        if (enabled) "Sensor HR aktif" else "Sensor HR dimatikan"
                    )
                }
            }
        }
    }

    private fun startTrackingSafely(sourceNodeId: String, action: String, okMessage: String) {
        try {
            RideTrackingService.sendCommand(this, action)
            notifyWatch(sourceNodeId, okMessage)
        } catch (_: Exception) {
            // Android 12+ may restrict starting a location FGS while phone is locked without "All the time" permission
            notifyWatch(sourceNodeId, "Buka layar HP sekali atau aktifkan izin lokasi 'Sepanjang waktu'.")
        }
    }

    private fun sendCommandSafely(sourceNodeId: String, action: String, okMessage: String) {
        try {
            RideTrackingService.sendCommand(this, action)
            notifyWatch(sourceNodeId, okMessage)
        } catch (_: Exception) {
            notifyWatch(sourceNodeId, "Gagal mengirim perintah. Pastikan MotoTrack aktif di HP.")
        }
    }

    private fun notifyWatch(nodeId: String, msg: String) {
        serviceScope.launch {
            WearTelemetryBroadcaster.sendFeedbackToNode(this@WearPhoneBridgeService, nodeId, msg)
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
