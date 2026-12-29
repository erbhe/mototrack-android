package id.mototrack.wear

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlin.math.roundToInt

/**
 * Battery-friendly heart rate monitor service for Samsung Galaxy Watch 8 (Wear OS 3–6).
 * Uses hardware sensor batching (maxReportLatencyUs = 10s) and uploads compact batches
 * to the paired phone every 15s over Bluetooth Data Layer. Zero GPS on watch!
 */
class HeartRateMonitorService : Service(), SensorEventListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var sensorManager: SensorManager
    private var hrSensor: Sensor? = null
    private var flushJob: Job? = null

    private val pendingSamples = mutableListOf<HeartRateSample>()
    private var lastSampleSavedMs = 0L

    override fun onCreate() {
        super.onCreate()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        hrSensor = sensorManager.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                flushAndStop()
                return START_NOT_STICKY
            }
            else -> startMonitoring()
        }
        return START_STICKY
    }

    private fun startMonitoring() {
        if (_isRunning.value) return
        val sensor = hrSensor
        if (sensor == null) {
            _statusNote.value = "Sensor HR tidak tersedia"
            stopSelf()
            return
        }

        val notif = buildNotification("Memantau detak jantung (Hemat)")
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
                )
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (_: Exception) {
            _statusNote.value = "Izin sensor HR dibutuhkan"
            stopSelf()
            return
        }

        val registered = try {
            // 10s hardware batching drastically lowers CPU wakeups on Galaxy Watch 8.
            sensorManager.registerListener(
                this,
                sensor,
                SensorManager.SENSOR_DELAY_NORMAL,
                10_000_000
            )
        } catch (_: SecurityException) {
            false
        }

        if (!registered) {
            _statusNote.value = "Izin detak jantung ditolak"
            stopForegroundCompat()
            stopSelf()
            return
        }

        _isRunning.value = true
        _statusNote.value = "HR aktif"
        flushJob?.cancel()
        flushJob = scope.launch {
            while (isActive) {
                delay(15_000L)
                flushBatchToPhone()
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_HEART_RATE) return
        val bpm = event.values.firstOrNull()?.roundToInt() ?: return
        if (bpm !in 30..240) return
        val now = System.currentTimeMillis()
        _latestBpm.value = bpm
        // Keep one sample per ~2 seconds to stay ultra compact while smooth.
        if (now - lastSampleSavedMs >= 2_000L) {
            lastSampleSavedMs = now
            synchronized(pendingSamples) {
                pendingSamples.add(HeartRateSample(timestampMs = now, bpm = bpm))
                if (pendingSamples.size > 120) {
                    pendingSamples.removeAt(0)
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private suspend fun flushBatchToPhone() {
        val batch = synchronized(pendingSamples) {
            if (pendingSamples.isEmpty()) return
            pendingSamples.toList().also { pendingSamples.clear() }
        }
        try {
            val appCtx = applicationContext
            val nodes = Wearable.getNodeClient(appCtx).connectedNodes.await()
            val phone = nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull() ?: return
            val bytes = WearProtocol.encodeHeartRateBatch(HeartRateBatchPayload(samples = batch))
            Wearable.getMessageClient(appCtx)
                .sendMessage(phone.id, WearProtocol.PATH_HR_BATCH, bytes)
                .await()
        } catch (_: Exception) {
            // Re-queue tail if Bluetooth drops briefly
            synchronized(pendingSamples) {
                if (pendingSamples.size < 60) {
                    pendingSamples.addAll(0, batch.takeLast(30))
                }
            }
        }
    }

    private fun flushAndStop() {
        flushJob?.cancel()
        try {
            sensorManager.unregisterListener(this)
        } catch (_: Exception) {
        }
        _isRunning.value = false
        _statusNote.value = null
        scope.launch {
            flushBatchToPhone()
            stopForegroundCompat()
            stopSelf()
        }
    }

    private fun stopForegroundCompat() {
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Detak Jantung MotoTrack",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("MotoTrack HR")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    override fun onDestroy() {
        flushJob?.cancel()
        try {
            sensorManager.unregisterListener(this)
        } catch (_: Exception) {
        }
        _isRunning.value = false
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "mototrack_hr_channel"
        private const val NOTIF_ID = 2002
        const val ACTION_START = "id.mototrack.wear.HR_START"
        const val ACTION_STOP = "id.mototrack.wear.HR_STOP"

        private val _latestBpm = MutableStateFlow(0)
        val latestBpm: StateFlow<Int> = _latestBpm.asStateFlow()

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _statusNote = MutableStateFlow<String?>(null)
        val statusNote: StateFlow<String?> = _statusNote.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, HeartRateMonitorService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, HeartRateMonitorService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
