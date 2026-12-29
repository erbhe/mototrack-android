package id.mototrack.app.wear

import android.content.Context
import com.google.android.gms.wearable.Wearable
import id.mototrack.app.service.ActiveTrackingUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Low-overhead Bluetooth Data Layer broadcaster that pushes compact JSON telemetry snapshots
 * to paired Wear OS watches (e.g., Samsung Galaxy Watch 8).
 * Safely no-ops if no watch is paired or Play Services Wearable API is unavailable.
 */
object WearTelemetryBroadcaster {
    private const val NODE_CACHE_TTL_MS = 20_000L

    @Volatile
    private var cachedNodeIds: List<String> = emptyList()

    @Volatile
    private var lastNodeLookupMs: Long = 0L

    suspend fun getConnectedWatchNames(context: Context): List<String> = withContext(Dispatchers.IO) {
        try {
            val nodes = Wearable.getNodeClient(context.applicationContext).connectedNodes.await()
            cachedNodeIds = nodes.map { it.id }
            lastNodeLookupMs = System.currentTimeMillis()
            id.mototrack.app.service.TrackingStateHolder.setWatchConnected(nodes.isNotEmpty())
            nodes.map { it.displayName.ifBlank { it.id } }
        } catch (_: Exception) {
            id.mototrack.app.service.TrackingStateHolder.setWatchConnected(false)
            emptyList()
        }
    }

    suspend fun broadcastState(
        context: Context,
        state: ActiveTrackingUiState,
        feedbackMessage: String = ""
    ) {
        val payload = WearTelemetryPayload(
            status = state.status.name,
            isSimulation = state.isSimulation,
            speedKmh = state.currentSpeedKmh,
            avgSpeedKmh = state.avgSpeedKmh,
            maxSpeedKmh = state.maxSpeedKmh,
            distanceMeters = state.distanceMeters,
            totalDurationMs = state.totalDurationMs,
            movingDurationMs = state.movingDurationMs,
            stopCount = state.confirmedStops.size,
            activeTransitLabel = state.activeTransitStop?.label.orEmpty(),
            activeTransitDurationSec = state.activeTransitStop?.durationSeconds ?: 0L,
            candidateStopElapsedSec = state.candidateStopElapsedMs / 1000L,
            candidateStopRemainingSec = state.candidateStopRemainingMs / 1000L,
            batteryModeLabel = state.batteryMode.shortLabel,
            isStationaryPowerSave = state.isStationaryPowerSave,
            hrMonitoringEnabled = state.hrMonitoringEnabled,
            latestHeartRateBpm = state.currentHeartRateBpm ?: 0,
            feedbackMessage = feedbackMessage,
            timestampMs = System.currentTimeMillis()
        )
        broadcastPayload(context, payload)
    }

    suspend fun broadcastPayload(context: Context, payload: WearTelemetryPayload) = withContext(Dispatchers.IO) {
        try {
            val appCtx = context.applicationContext
            val now = System.currentTimeMillis()
            val nodeIds = if (now - lastNodeLookupMs > NODE_CACHE_TTL_MS || cachedNodeIds.isEmpty()) {
                val nodes = Wearable.getNodeClient(appCtx).connectedNodes.await()
                lastNodeLookupMs = now
                nodes.map { it.id }.also {
                    cachedNodeIds = it
                    id.mototrack.app.service.TrackingStateHolder.setWatchConnected(it.isNotEmpty())
                }
            } else {
                cachedNodeIds
            }
            if (nodeIds.isEmpty()) return@withContext

            val bytes = WearProtocol.encodeTelemetry(payload)
            val msgClient = Wearable.getMessageClient(appCtx)
            for (nodeId in nodeIds) {
                try {
                    msgClient.sendMessage(nodeId, WearProtocol.PATH_TELEMETRY, bytes).await()
                } catch (_: Exception) {
                    // Refresh cache on next send if a node disconnected
                    lastNodeLookupMs = 0L
                }
            }
        } catch (_: Exception) {
            id.mototrack.app.service.TrackingStateHolder.setWatchConnected(false)
        }
    }

    suspend fun sendFeedbackToNode(context: Context, nodeId: String, message: String) = withContext(Dispatchers.IO) {
        try {
            val bytes = message.toByteArray(Charsets.UTF_8)
            Wearable.getMessageClient(context.applicationContext)
                .sendMessage(nodeId, WearProtocol.PATH_FEEDBACK, bytes)
                .await()
        } catch (_: Exception) {
        }
    }
}
