package id.mototrack.wear

import android.content.Context
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

data class WearRemoteUiState(
    val isPhoneConnected: Boolean = false,
    val phoneName: String = "",
    val telemetry: WearTelemetryPayload = WearTelemetryPayload(),
    val lastFeedback: String? = null,
    val isSendingCommand: Boolean = false
)

/**
 * Ultra-low-power Bluetooth remote client for Samsung Galaxy Watch 8.
 * Listens ONLY while the watch screen is active (registered in ON_RESUME, removed in ON_PAUSE)
 * so background watch battery drain is virtually 0%.
 */
class PhoneRemoteClient(context: Context) : MessageClient.OnMessageReceivedListener {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val messageClient = Wearable.getMessageClient(appContext)
    private val nodeClient = Wearable.getNodeClient(appContext)

    private var activePhoneNodeId: String? = null

    private val _uiState = MutableStateFlow(WearRemoteUiState())
    val uiState: StateFlow<WearRemoteUiState> = _uiState.asStateFlow()

    fun startListening() {
        messageClient.addListener(this)
        refreshConnectionAndPing()
    }

    fun stopListening() {
        messageClient.removeListener(this)
    }

    fun refreshConnectionAndPing() {
        scope.launch {
            try {
                val nodes = nodeClient.connectedNodes.await()
                val phone = nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull()
                activePhoneNodeId = phone?.id
                _uiState.value = _uiState.value.copy(
                    isPhoneConnected = phone != null,
                    phoneName = phone?.displayName.orEmpty()
                )
                if (phone != null) {
                    messageClient.sendMessage(phone.id, WearProtocol.CMD_PING, ByteArray(0)).await()
                }
            } catch (_: Exception) {
                activePhoneNodeId = null
                _uiState.value = _uiState.value.copy(isPhoneConnected = false, phoneName = "")
            }
        }
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        when (messageEvent.path) {
            WearProtocol.PATH_TELEMETRY -> {
                val payload = WearProtocol.decodeTelemetry(messageEvent.data) ?: return
                _uiState.value = _uiState.value.copy(
                    isPhoneConnected = true,
                    telemetry = payload,
                    lastFeedback = payload.feedbackMessage.takeIf { it.isNotBlank() } ?: _uiState.value.lastFeedback
                )
            }
            WearProtocol.PATH_FEEDBACK -> {
                val msg = messageEvent.data.toString(Charsets.UTF_8).trim()
                if (msg.isNotEmpty()) {
                    _uiState.value = _uiState.value.copy(lastFeedback = msg, isSendingCommand = false)
                }
            }
        }
    }

    fun sendStartGps() = sendCommand(WearProtocol.CMD_START_GPS)
    fun sendStartSim() = sendCommand(WearProtocol.CMD_START_SIM)
    fun sendPause() = sendCommand(WearProtocol.CMD_PAUSE)
    fun sendResume() = sendCommand(WearProtocol.CMD_RESUME)
    fun sendStopAndSave() = sendCommand(WearProtocol.CMD_STOP_SAVE)
    fun sendToggleHr(enabled: Boolean) = sendCommand(
        path = WearProtocol.CMD_TOGGLE_HR,
        data = enabled.toString().toByteArray(Charsets.UTF_8)
    )
    fun sendMarkTransit(categoryCode: String) = sendCommand(
        path = WearProtocol.CMD_MARK_TRANSIT,
        data = categoryCode.toByteArray(Charsets.UTF_8)
    )

    fun clearFeedback() {
        _uiState.value = _uiState.value.copy(lastFeedback = null)
    }

    private fun sendCommand(path: String, data: ByteArray = ByteArray(0)) {
        scope.launch {
            _uiState.value = _uiState.value.copy(isSendingCommand = true)
            try {
                val nodeId = activePhoneNodeId ?: nodeClient.connectedNodes.await().firstOrNull()?.also {
                    activePhoneNodeId = it.id
                    _uiState.value = _uiState.value.copy(isPhoneConnected = true, phoneName = it.displayName)
                }?.id

                if (nodeId == null) {
                    _uiState.value = _uiState.value.copy(
                        isPhoneConnected = false,
                        isSendingCommand = false,
                        lastFeedback = "HP belum terhubung via Bluetooth."
                    )
                    return@launch
                }
                messageClient.sendMessage(nodeId, path, data).await()
                _uiState.value = _uiState.value.copy(isSendingCommand = false)
            } catch (_: Exception) {
                _uiState.value = _uiState.value.copy(
                    isSendingCommand = false,
                    lastFeedback = "Gagal mengirim perintah ke HP."
                )
            }
        }
    }

    fun dispose() {
        stopListening()
        scope.cancel()
    }
}
