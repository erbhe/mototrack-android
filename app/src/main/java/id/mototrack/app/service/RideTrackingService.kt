package id.mototrack.app.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import id.mototrack.app.MainActivity
import id.mototrack.app.MotoTrackApp
import id.mototrack.app.R
import id.mototrack.app.data.demo.RideSimulator
import id.mototrack.app.data.preferences.BatteryMode
import id.mototrack.app.data.preferences.MapProvider
import id.mototrack.app.domain.elevation.ElevationHelper
import id.mototrack.app.domain.geo.GpsKalmanFilter
import id.mototrack.app.domain.model.RoutePoint
import id.mototrack.app.domain.model.TransitStop
import id.mototrack.app.domain.roads.SnapToRoadResult
import id.mototrack.app.domain.tracking.AdaptiveGpsPolicy
import id.mototrack.app.domain.tracking.StopDetectionUpdate
import id.mototrack.app.domain.tracking.StopDetector
import id.mototrack.app.wear.WearTelemetryBroadcaster
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RideTrackingService : LifecycleService() {

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var locationCallback: LocationCallback
    private lateinit var app: MotoTrackApp

    private val kalmanFilter = GpsKalmanFilter()
    private var stopDetector = StopDetector()

    private var tickerJob: Job? = null
    private var simJob: Job? = null

    private var activeRideId: Long? = null
    private var isSimulationMode = false
    private var isPaused = false
    private var autoSnapOnFinish = true
    private var roadsApiKey = ""
    private var minStopThresholdSec = 120
    private var currentBatteryMode = BatteryMode.BALANCED_TOURING
    private var isGpsInStationaryMode = false

    private var rideStartMs = 0L
    private var totalDistanceMeters = 0.0
    private var movingDurationMs = 0L
    private var stoppedDurationMs = 0L
    private var maxSpeedKmh = 0f
    private var lastGpsCallbackMs = 0L
    private var lastPoint: RoutePoint? = null
    private val livePointsBuffer = mutableListOf<RoutePoint>()
    private val pendingDbPoints = mutableListOf<RoutePoint>()
    private val confirmedStopsBuffer = mutableListOf<TransitStop>()
    private var activeConfirmedStopDbId: Long? = null
    private var lastStopDbSyncMs = 0L
    private var lastDbFlushMs = 0L
    private var lastNotificationUpdateMs = 0L
    private var lastWearPushMs = 0L

    private var pausedTotalMs = 0L
    private var pauseStartedMs = 0L
    private var simPhaseLabel = ""

    override fun onCreate() {
        super.onCreate()
        app = application as MotoTrackApp
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        createNotificationChannel()

        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                for (location in result.locations) {
                    handleRawLocation(location)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START_GPS -> startTracking(simulate = false)
            ACTION_START_SIM -> startTracking(simulate = true)
            ACTION_PAUSE -> pauseTracking()
            ACTION_RESUME -> resumeTracking()
            ACTION_MARK_TRANSIT -> {
                val category = intent.getStringExtra(EXTRA_TRANSIT_CATEGORY) ?: "PARKIR"
                val label = intent.getStringExtra(EXTRA_TRANSIT_LABEL).orEmpty()
                markManualTransit(category, label)
            }
            ACTION_STOP_AND_SAVE -> {
                val customTitle = intent.getStringExtra(EXTRA_RIDE_TITLE)
                stopAndSave(customTitle)
            }
            ACTION_DISCARD -> discardRide()
        }
        return START_STICKY
    }

    private fun startTracking(simulate: Boolean) {
        if (activeRideId != null && TrackingStateHolder.state.value.status != TrackingStatus.IDLE) {
            return
        }
        isSimulationMode = simulate
        isPaused = false
        isGpsInStationaryMode = false
        pausedTotalMs = 0L
        pauseStartedMs = 0L
        totalDistanceMeters = 0.0
        movingDurationMs = 0L
        stoppedDurationMs = 0L
        maxSpeedKmh = 0f
        lastGpsCallbackMs = 0L
        lastPoint = null
        livePointsBuffer.clear()
        synchronized(pendingDbPoints) { pendingDbPoints.clear() }
        confirmedStopsBuffer.clear()
        activeConfirmedStopDbId = null
        lastStopDbSyncMs = 0L
        lastDbFlushMs = System.currentTimeMillis()
        lastNotificationUpdateMs = 0L
        lastWearPushMs = 0L
        simPhaseLabel = if (simulate) "Memulai simulasi motor..." else ""
        kalmanFilter.reset()

        val initialNotification = buildNotification(
            title = if (simulate) "Simulasi MotoTrack Aktif" else "Merekam Perjalanan Motor",
            content = "Menunggu sinyal lokasi...",
            elapsedMs = 0L,
            useChronometer = true
        )
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            initialNotification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                0
            }
        )

        lifecycleScope.launch {
            val settings = app.preferences.getCurrentSettings()
            minStopThresholdSec = settings.minStopDurationSeconds
            autoSnapOnFinish = settings.autoSnapToRoad
            roadsApiKey = settings.effectiveRoadsApiKey
            currentBatteryMode = settings.batteryMode

            stopDetector = StopDetector(
                minStopDurationMs = settings.minStopDurationSeconds * 1000L,
                stopRadiusMeters = settings.stopRadiusMeters.toDouble(),
                exitRadiusMeters = (settings.stopRadiusMeters + 10).toDouble()
            )
            stopDetector.reset(startingSequence = 1)

            rideStartMs = System.currentTimeMillis()
            val timeLabel = SimpleDateFormat("dd MMM HH:mm", Locale("id", "ID")).format(Date(rideStartMs))
            val initialTitle = if (simulate) "Simulasi Motor • $timeLabel" else "Perjalanan • $timeLabel"

            val newId = app.repository.createRideSession(
                title = initialTitle,
                startTimeMillis = rideStartMs,
                notes = if (simulate) "Direkam melalui mode Simulasi Motor" else "Mode: ${currentBatteryMode.shortLabel}"
            )
            activeRideId = newId

            TrackingStateHolder.update {
                ActiveTrackingUiState(
                    status = TrackingStatus.RECORDING,
                    isSimulation = simulate,
                    simulationPhaseLabel = simPhaseLabel,
                    rideId = newId,
                    startTimeMillis = rideStartMs,
                    batteryMode = currentBatteryMode,
                    isStationaryPowerSave = false,
                    minStopThresholdSeconds = minStopThresholdSec
                )
            }

            if (simulate) {
                startSimulationStream()
            } else {
                requestAdaptiveLocationUpdates(stationaryTransit = false)
            }
            pushToWatchAsync(force = true)
            startTicker()
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestAdaptiveLocationUpdates(stationaryTransit: Boolean) {
        if (isSimulationMode) return
        val spec = AdaptiveGpsPolicy.resolveSpec(currentBatteryMode, stationaryTransit)
        val priority = if (spec.highAccuracy) {
            Priority.PRIORITY_HIGH_ACCURACY
        } else {
            Priority.PRIORITY_BALANCED_POWER_ACCURACY
        }
        val builder = LocationRequest.Builder(priority, spec.intervalMs)
            .setMinUpdateIntervalMillis(spec.minIntervalMs)
            .setMinUpdateDistanceMeters(spec.minDistanceMeters)
        if (spec.maxDelayMs > 0L) {
            builder.setMaxUpdateDelayMillis(spec.maxDelayMs)
        }
        val request = builder.build()
        try {
            fusedLocationClient.removeLocationUpdates(locationCallback)
            fusedLocationClient.requestLocationUpdates(
                request,
                locationCallback,
                Looper.getMainLooper()
            )
            isGpsInStationaryMode = stationaryTransit
        } catch (e: SecurityException) {
            TrackingStateHolder.update {
                it.copy(statusMessage = "Izin lokasi diperlukan untuk melacak perjalanan.")
            }
            stopSelf()
        }
    }

    private fun startSimulationStream() {
        simJob?.cancel()
        simJob = lifecycleScope.launch {
            RideSimulator.stream().collect { fix ->
                if (!isPaused) {
                    simPhaseLabel = fix.phaseLabel
                    processFix(
                        lat = fix.latitude,
                        lon = fix.longitude,
                        accuracy = fix.accuracyMeters,
                        speedMps = fix.speedMps,
                        hasSpeed = true,
                        bearing = fix.bearing,
                        altitudeMeters = fix.altitudeMeters,
                        timestampMillis = fix.timestampMillis
                    )
                }
            }
        }
    }

    private fun handleRawLocation(location: Location) {
        if (isPaused) return
        processFix(
            lat = location.latitude,
            lon = location.longitude,
            accuracy = if (location.hasAccuracy()) location.accuracy else 15f,
            speedMps = if (location.hasSpeed()) location.speed else null,
            hasSpeed = location.hasSpeed(),
            bearing = if (location.hasBearing()) location.bearing else null,
            altitudeMeters = if (location.hasAltitude()) location.altitude else null,
            timestampMillis = if (location.time > 0L) location.time else System.currentTimeMillis()
        )
    }

    private fun processFix(
        lat: Double,
        lon: Double,
        accuracy: Float,
        speedMps: Float?,
        hasSpeed: Boolean,
        bearing: Float?,
        altitudeMeters: Double?,
        timestampMillis: Long
    ) {
        val rideId = activeRideId ?: return
        val filtered = kalmanFilter.processSample(
            lat = lat,
            lon = lon,
            accuracyMeters = accuracy,
            rawSpeedMps = speedMps,
            hasSpeed = hasSpeed,
            bearing = bearing,
            timestampMillis = timestampMillis
        ) ?: return

        lastGpsCallbackMs = System.currentTimeMillis()

        val prev = lastPoint
        if (prev != null) {
            val dt = (filtered.timestampMillis - prev.timestampMillis).coerceIn(0L, 25_000L)
            if (filtered.speedKmh >= 3.5f) {
                movingDurationMs += dt
            } else {
                stoppedDurationMs += dt
            }
        }

        totalDistanceMeters += filtered.distanceFromPreviousMeters
        if (filtered.speedKmh > maxSpeedKmh) {
            maxSpeedKmh = filtered.speedKmh
        }

        // Light EMA smoothing suppresses noisy GPS elevation jumps at zero battery cost.
        val smoothedAlt = when {
            altitudeMeters != null && prev?.altitudeMeters != null ->
                prev.altitudeMeters * 0.72 + altitudeMeters * 0.28
            altitudeMeters != null -> altitudeMeters
            else -> prev?.altitudeMeters
        }
        val freshHr = TrackingStateHolder.latestHeartRateIfFresh(filtered.timestampMillis)

        val routePoint = RoutePoint(
            latitude = filtered.latitude,
            longitude = filtered.longitude,
            timestampMillis = filtered.timestampMillis,
            speedKmh = filtered.speedKmh,
            bearing = filtered.bearing,
            accuracyMeters = filtered.accuracyMeters,
            isSnapped = false,
            altitudeMeters = smoothedAlt,
            heartRateBpm = freshHr
        )
        lastPoint = routePoint
        livePointsBuffer.add(routePoint)

        // Bulk DB queueing reduces flash I/O & CPU wakeups substantially
        val shouldFlushNow = synchronized(pendingDbPoints) {
            pendingDbPoints.add(routePoint)
            pendingDbPoints.size >= AdaptiveGpsPolicy.DB_BATCH_FLUSH_COUNT ||
                (lastGpsCallbackMs - lastDbFlushMs) >= AdaptiveGpsPolicy.DB_BATCH_FLUSH_INTERVAL_MS
        }
        if (shouldFlushNow) {
            flushPendingDbPoints(rideId)
        }

        // Feed StopDetector
        val stopUpdate = stopDetector.onLocationSample(
            lat = routePoint.latitude,
            lon = routePoint.longitude,
            speedKmh = routePoint.speedKmh,
            timestampMillis = routePoint.timestampMillis
        )
        handleStopUpdate(rideId, stopUpdate)

        publishState(currentSpeed = routePoint.speedKmh, latest = routePoint, stopUpdate = stopUpdate)
        pushToWatchAsync(force = stopUpdate is StopDetectionUpdate.TransitActive && stopUpdate.justConfirmed || stopUpdate is StopDetectionUpdate.TransitCompleted)
    }

    private fun flushPendingDbPoints(rideId: Long) {
        val batch = synchronized(pendingDbPoints) {
            if (pendingDbPoints.isEmpty()) return
            pendingDbPoints.toList().also {
                pendingDbPoints.clear()
                lastDbFlushMs = System.currentTimeMillis()
            }
        }
        lifecycleScope.launch(Dispatchers.IO) {
            app.repository.appendRawPointsBatch(rideId, batch)
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = lifecycleScope.launch {
            while (isActive) {
                delay(1000L)
                val rideId = activeRideId ?: break
                if (isPaused) continue

                val now = System.currentTimeMillis()
                val elapsedTotal = (now - rideStartMs - pausedTotalMs).coerceAtLeast(0L)

                // Feed stationary ticks when hardware GPS pauses while parked
                var tickerStopUpdate: StopDetectionUpdate? = null
                val latest = lastPoint
                val quietMs = now - lastGpsCallbackMs
                val stationaryThresholdMs = if (isGpsInStationaryMode) 22_000L else 4_500L
                if (latest != null && quietMs > 2_500L) {
                    if (quietMs <= stationaryThresholdMs + 2_000L) {
                        stoppedDurationMs += 1000L
                    } else {
                        stoppedDurationMs += 1000L
                    }
                    tickerStopUpdate = stopDetector.onLocationSample(
                        lat = latest.latitude,
                        lon = latest.longitude,
                        speedKmh = 0f,
                        timestampMillis = now
                    )
                    handleStopUpdate(rideId, tickerStopUpdate)
                }

                // Periodic DB flush safety net
                val pendingOld = synchronized(pendingDbPoints) {
                    pendingDbPoints.isNotEmpty() && (now - lastDbFlushMs) >= AdaptiveGpsPolicy.DB_BATCH_FLUSH_INTERVAL_MS
                }
                if (pendingOld) {
                    flushPendingDbPoints(rideId)
                }

                val effectiveSpeed = if (quietMs > 5_000L) 0f else (latest?.speedKmh ?: 0f)
                publishState(
                    currentSpeed = effectiveSpeed,
                    latest = latest,
                    stopUpdate = tickerStopUpdate,
                    overrideTotalMs = elapsedTotal
                )

                // Throttled Bluetooth push to Galaxy Watch 8
                pushToWatchAsync(force = false)

                // Battery-friendly notification updates (every 10s or on state transition)
                if (now - lastNotificationUpdateMs >= AdaptiveGpsPolicy.NOTIFICATION_UPDATE_INTERVAL_MS ||
                    (tickerStopUpdate is StopDetectionUpdate.TransitActive && tickerStopUpdate.justConfirmed) ||
                    tickerStopUpdate is StopDetectionUpdate.TransitCompleted
                ) {
                    lastNotificationUpdateMs = now
                    val km = String.format(Locale.US, "%.2f", totalDistanceMeters / 1000.0)
                    val spd = String.format(Locale.US, "%.0f", effectiveSpeed)
                    val transitTag = if (stopDetector.hasActiveConfirmedStop()) " • TRANSIT" else ""
                    val ecoTag = if (isGpsInStationaryMode) " (Hemat)" else ""
                    updateNotification(
                        title = (if (isSimulationMode) "Simulasi • " else "MotoTrack • ") + "$spd km/j$transitTag$ecoTag",
                        content = "Jarak $km km · ${confirmedStopsBuffer.size} transit · ${currentBatteryMode.shortLabel}",
                        elapsedMs = elapsedTotal,
                        useChronometer = true
                    )
                }
            }
        }
    }

    private fun handleStopUpdate(rideId: Long, update: StopDetectionUpdate) {
        when (update) {
            is StopDetectionUpdate.Moving -> Unit
            is StopDetectionUpdate.CandidatePending -> Unit
            is StopDetectionUpdate.TransitActive -> {
                if (update.justConfirmed) {
                    confirmedStopsBuffer.add(update.stop)
                    // Switch GPS hardware into low-power stationary cadence while parked
                    if (!isGpsInStationaryMode) {
                        requestAdaptiveLocationUpdates(stationaryTransit = true)
                    }
                    lifecycleScope.launch(Dispatchers.IO) {
                        val dbId = app.repository.insertStop(rideId, update.stop)
                        activeConfirmedStopDbId = dbId
                        lastStopDbSyncMs = System.currentTimeMillis()
                        val idx = confirmedStopsBuffer.indexOfFirst { it.sequenceNumber == update.stop.sequenceNumber }
                        if (idx >= 0) {
                            confirmedStopsBuffer[idx] = confirmedStopsBuffer[idx].copy(id = dbId, rideId = rideId)
                        }
                    }
                } else {
                    val idx = confirmedStopsBuffer.indexOfLast { it.sequenceNumber == update.stop.sequenceNumber }
                    if (idx >= 0) {
                        confirmedStopsBuffer[idx] = confirmedStopsBuffer[idx].copy(
                            endTimeMillis = update.stop.endTimeMillis,
                            durationSeconds = update.stop.durationSeconds
                        )
                    }
                    val dbId = activeConfirmedStopDbId
                    val now = System.currentTimeMillis()
                    if (dbId != null && now - lastStopDbSyncMs >= 10_000L) {
                        lastStopDbSyncMs = now
                        lifecycleScope.launch(Dispatchers.IO) {
                            app.repository.updateStopDuration(dbId, update.stop.endTimeMillis, update.stop.durationSeconds)
                        }
                    }
                }
            }
            is StopDetectionUpdate.TransitCompleted -> {
                // Resume normal moving GPS cadence immediately when rider departs
                if (isGpsInStationaryMode) {
                    requestAdaptiveLocationUpdates(stationaryTransit = false)
                }
                val idx = confirmedStopsBuffer.indexOfLast { it.sequenceNumber == update.stop.sequenceNumber }
                val existingDbId = activeConfirmedStopDbId
                if (idx >= 0) {
                    confirmedStopsBuffer[idx] = confirmedStopsBuffer[idx].copy(
                        endTimeMillis = update.stop.endTimeMillis,
                        durationSeconds = update.stop.durationSeconds
                    )
                }
                activeConfirmedStopDbId = null
                if (existingDbId != null) {
                    lifecycleScope.launch(Dispatchers.IO) {
                        app.repository.updateStopDuration(
                            existingDbId,
                            update.stop.endTimeMillis,
                            update.stop.durationSeconds
                        )
                    }
                }
            }
        }
    }

    private fun markManualTransit(category: String, label: String) {
        val rideId = activeRideId ?: return
        val point = lastPoint ?: RoutePoint(-6.8902, 107.6132, System.currentTimeMillis(), 0f, 0f)
        val now = System.currentTimeMillis()
        val wasAlreadyConfirmed = stopDetector.hasActiveConfirmedStop()
        val stop = stopDetector.markManualTransit(
            lat = point.latitude,
            lon = point.longitude,
            timestampMillis = now,
            category = category,
            label = label
        )

        if (!isGpsInStationaryMode) {
            requestAdaptiveLocationUpdates(stationaryTransit = true)
        }

        if (wasAlreadyConfirmed) {
            val idx = confirmedStopsBuffer.indexOfLast { it.sequenceNumber == stop.sequenceNumber }
            if (idx >= 0) {
                confirmedStopsBuffer[idx] = confirmedStopsBuffer[idx].copy(
                    category = stop.category,
                    label = stop.label,
                    isManual = true,
                    endTimeMillis = stop.endTimeMillis,
                    durationSeconds = stop.durationSeconds
                )
            }
            val dbId = activeConfirmedStopDbId
            if (dbId != null) {
                lifecycleScope.launch(Dispatchers.IO) {
                    app.repository.updateStopDetails(dbId, stop.label, stop.category)
                    app.repository.updateStopDuration(dbId, stop.endTimeMillis, stop.durationSeconds)
                }
            }
        } else {
            confirmedStopsBuffer.add(stop)
            lifecycleScope.launch(Dispatchers.IO) {
                val dbId = app.repository.insertStop(rideId, stop)
                activeConfirmedStopDbId = dbId
                lastStopDbSyncMs = now
                val idx = confirmedStopsBuffer.indexOfFirst { it.sequenceNumber == stop.sequenceNumber }
                if (idx >= 0) {
                    confirmedStopsBuffer[idx] = confirmedStopsBuffer[idx].copy(id = dbId, rideId = rideId)
                }
            }
        }

        TrackingStateHolder.update {
            it.copy(
                activeTransitStop = stop,
                isStationaryPowerSave = isGpsInStationaryMode,
                confirmedStops = confirmedStopsBuffer.toList(),
                candidateStopElapsedMs = 0L,
                candidateStopRemainingMs = 0L,
                statusMessage = "Transit ditandai: ${stop.label}"
            )
        }
        pushToWatchAsync(force = true, feedbackMessage = "Transit: ${stop.label}")
    }

    private fun pauseTracking() {
        val rideId = activeRideId ?: return
        if (isPaused) return
        isPaused = true
        pauseStartedMs = System.currentTimeMillis()
        flushPendingDbPoints(rideId)
        try {
            fusedLocationClient.removeLocationUpdates(locationCallback)
        } catch (_: Exception) {
        }
        TrackingStateHolder.update {
            it.copy(status = TrackingStatus.PAUSED, currentSpeedKmh = 0f, statusMessage = "Perekaman dijeda")
        }
        val elapsedTotal = (pauseStartedMs - rideStartMs - pausedTotalMs).coerceAtLeast(0L)
        updateNotification("MotoTrack Dijeda", "Ketuk untuk melanjutkan perjalanan", elapsedTotal, useChronometer = false)
        pushToWatchAsync(force = true, feedbackMessage = "Dijeda")
    }

    private fun resumeTracking() {
        if (!isPaused || activeRideId == null) return
        val now = System.currentTimeMillis()
        if (pauseStartedMs > 0L) {
            pausedTotalMs += (now - pauseStartedMs).coerceAtLeast(0L)
        }
        pauseStartedMs = 0L
        isPaused = false
        lastGpsCallbackMs = now
        if (!isSimulationMode) {
            requestAdaptiveLocationUpdates(stationaryTransit = isGpsInStationaryMode)
        }
        TrackingStateHolder.update {
            it.copy(status = TrackingStatus.RECORDING, statusMessage = "Perekaman dilanjutkan")
        }
        val elapsedTotal = (now - rideStartMs - pausedTotalMs).coerceAtLeast(0L)
        updateNotification("MotoTrack Aktif", "Melanjutkan perekaman...", elapsedTotal, useChronometer = true)
        pushToWatchAsync(force = true, feedbackMessage = "Dilanjutkan")
    }

    private fun stopAndSave(customTitle: String?) {
        val rideId = activeRideId ?: run {
            stopSelf()
            return
        }
        tickerJob?.cancel()
        simJob?.cancel()
        try {
            fusedLocationClient.removeLocationUpdates(locationCallback)
        } catch (_: Exception) {
        }

        TrackingStateHolder.update {
            it.copy(status = TrackingStatus.SAVING, statusMessage = "Menyimpan perjalanan...")
        }
        pushToWatchAsync(force = true, feedbackMessage = "Menyimpan...")

        lifecycleScope.launch {
            // Flush any queued GPS points synchronously before finalizing
            val tailBatch = synchronized(pendingDbPoints) {
                pendingDbPoints.toList().also { pendingDbPoints.clear() }
            }
            if (tailBatch.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    app.repository.appendRawPointsBatch(rideId, tailBatch)
                }
            }

            val endMs = System.currentTimeMillis()
            val finalizedStop = stopDetector.finalizeAtRideEnd(endMs)
            val existingDbId = activeConfirmedStopDbId
            if (finalizedStop != null && existingDbId != null) {
                withContext(Dispatchers.IO) {
                    app.repository.updateStopDuration(
                        existingDbId,
                        finalizedStop.endTimeMillis,
                        finalizedStop.durationSeconds
                    )
                }
            }

            if (livePointsBuffer.size < 2) {
                withContext(Dispatchers.IO) {
                    app.repository.deleteRide(rideId)
                }
                activeRideId = null
                TrackingStateHolder.resetToIdle(
                    completedRideId = null,
                    statusMessage = "Perjalanan terlalu singkat (kurang dari 2 titik GPS) dan tidak disimpan."
                )
                pushToWatchAsync(force = true, feedbackMessage = "Terlalu singkat, tidak disimpan")
                stopForegroundAndSelf()
                return@launch
            }

            val totalDurMs = (endMs - rideStartMs - pausedTotalMs).coerceAtLeast(1000L)
            val avgSpeed = if (movingDurationMs > 0L) {
                ((totalDistanceMeters / (movingDurationMs / 1000.0)) * 3.6).toFloat()
            } else 0f

            val dateLabel = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID")).format(Date(rideStartMs))
            val title = customTitle?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (isSimulationMode) "Simulasi Motor ($dateLabel)" else "Perjalanan Motor ($dateLabel)"
            val elevStats = ElevationHelper.computeStats(livePointsBuffer)
            val hrState = TrackingStateHolder.state.value

            withContext(Dispatchers.IO) {
                app.repository.finalizeRideSession(
                    rideId = rideId,
                    title = title,
                    startTimeMillis = rideStartMs,
                    endTimeMillis = endMs,
                    totalDurationMs = totalDurMs,
                    movingDurationMs = movingDurationMs,
                    stoppedDurationMs = stoppedDurationMs,
                    distanceMeters = totalDistanceMeters,
                    avgSpeedKmh = avgSpeed,
                    maxSpeedKmh = maxSpeedKmh,
                    rawPointCount = livePointsBuffer.size,
                    stopCount = confirmedStopsBuffer.size,
                    notes = if (isSimulationMode) "Direkam melalui mode Simulasi Motor" else "Mode: ${currentBatteryMode.shortLabel}",
                    elevationGainMeters = elevStats.gainMeters,
                    elevationLossMeters = elevStats.lossMeters,
                    avgHeartRateBpm = hrState.avgHeartRateBpm,
                    maxHeartRateBpm = hrState.maxHeartRateBpm
                )
            }

            var finalMessage = "Perjalanan berhasil disimpan."
            val latestSettings = app.preferences.getCurrentSettings()
            val effectiveKey = latestSettings.effectiveRoadsApiKey
            if (autoSnapOnFinish && latestSettings.mapProvider == MapProvider.OSM) {
                TrackingStateHolder.update {
                    it.copy(statusMessage = "Menyelaraskan jalur ke jalan OpenStreetMap (OSRM)...")
                }
                val snapOutcome = app.repository.snapRideToRoad(rideId, MapProvider.OSM)
                finalMessage = when (snapOutcome) {
                    is SnapToRoadResult.Success -> "Tersimpan & diselaraskan ke jalan OSM (${snapOutcome.snappedPoints.size} titik)!"
                    is SnapToRoadResult.Failure -> "Tersimpan (GPS asli). Snap OSRM: ${snapOutcome.message}"
                }
            } else if (autoSnapOnFinish && latestSettings.mapProvider == MapProvider.GOOGLE && effectiveKey.isNotEmpty()) {
                TrackingStateHolder.update {
                    it.copy(statusMessage = "Menyelaraskan jalur ke jalan (Google Roads API)...")
                }
                val snapOutcome = app.repository.snapRideToRoad(rideId, MapProvider.GOOGLE, effectiveKey)
                finalMessage = when (snapOutcome) {
                    is SnapToRoadResult.Success -> "Tersimpan & diselaraskan ke jalan (${snapOutcome.snappedPoints.size} titik)!"
                    is SnapToRoadResult.Failure -> "Tersimpan (GPS asli). Snap-to-Road: ${snapOutcome.message}"
                }
            }

            activeRideId = null
            TrackingStateHolder.resetToIdle(
                completedRideId = rideId,
                statusMessage = finalMessage
            )
            pushToWatchAsync(force = true, feedbackMessage = "Tersimpan!")
            stopForegroundAndSelf()
        }
    }

    private fun discardRide() {
        val rideId = activeRideId
        tickerJob?.cancel()
        simJob?.cancel()
        synchronized(pendingDbPoints) { pendingDbPoints.clear() }
        try {
            fusedLocationClient.removeLocationUpdates(locationCallback)
        } catch (_: Exception) {
        }
        activeRideId = null
        if (rideId != null) {
            lifecycleScope.launch(Dispatchers.IO) {
                app.repository.deleteRide(rideId)
            }
        }
        TrackingStateHolder.resetToIdle(statusMessage = "Perjalanan dibatalkan.")
        pushToWatchAsync(force = true, feedbackMessage = "Dibatalkan")
        stopForegroundAndSelf()
    }

    private fun publishState(
        currentSpeed: Float,
        latest: RoutePoint?,
        stopUpdate: StopDetectionUpdate?,
        overrideTotalMs: Long? = null
    ) {
        val now = System.currentTimeMillis()
        val totalMs = overrideTotalMs ?: (now - rideStartMs - pausedTotalMs).coerceAtLeast(0L)
        val avgSpeed = if (movingDurationMs > 0L) {
            ((totalDistanceMeters / (movingDurationMs / 1000.0)) * 3.6).toFloat()
        } else 0f

        var candidateElapsed = TrackingStateHolder.state.value.candidateStopElapsedMs
        var candidateRemaining = TrackingStateHolder.state.value.candidateStopRemainingMs
        var activeStop = stopDetector.getCurrentConfirmedStop()

        when (stopUpdate) {
            is StopDetectionUpdate.CandidatePending -> {
                candidateElapsed = stopUpdate.elapsedStopMs
                candidateRemaining = stopUpdate.remainingToConfirmMs
                activeStop = null
            }
            is StopDetectionUpdate.TransitActive -> {
                candidateElapsed = 0L
                candidateRemaining = 0L
                activeStop = stopUpdate.stop
            }
            is StopDetectionUpdate.Moving, is StopDetectionUpdate.TransitCompleted -> {
                candidateElapsed = 0L
                candidateRemaining = 0L
                activeStop = null
            }
            null -> Unit
        }

        val pointsSnapshot = if (livePointsBuffer.size <= 1200) {
            livePointsBuffer.toList()
        } else {
            val step = (livePointsBuffer.size / 1000).coerceAtLeast(1)
            livePointsBuffer.filterIndexed { index, _ -> index % step == 0 || index == livePointsBuffer.lastIndex }
        }

        TrackingStateHolder.update {
            it.copy(
                status = if (isPaused) TrackingStatus.PAUSED else TrackingStatus.RECORDING,
                isSimulation = isSimulationMode,
                simulationPhaseLabel = simPhaseLabel,
                rideId = activeRideId,
                startTimeMillis = rideStartMs,
                totalDurationMs = totalMs,
                movingDurationMs = movingDurationMs,
                stoppedDurationMs = stoppedDurationMs,
                distanceMeters = totalDistanceMeters,
                currentSpeedKmh = currentSpeed,
                avgSpeedKmh = avgSpeed,
                maxSpeedKmh = maxSpeedKmh,
                currentAltitudeMeters = latest?.altitudeMeters,
                batteryMode = currentBatteryMode,
                isStationaryPowerSave = isGpsInStationaryMode,
                minStopThresholdSeconds = minStopThresholdSec,
                candidateStopElapsedMs = candidateElapsed,
                candidateStopRemainingMs = candidateRemaining,
                activeTransitStop = activeStop,
                confirmedStops = confirmedStopsBuffer.toList(),
                livePoints = pointsSnapshot,
                latestPoint = latest
            )
        }
    }

    private fun pushToWatchAsync(force: Boolean, feedbackMessage: String = "") {
        val now = System.currentTimeMillis()
        val interval = if (isGpsInStationaryMode || isPaused) {
            AdaptiveGpsPolicy.WEAR_PUSH_IDLE_INTERVAL_MS
        } else {
            AdaptiveGpsPolicy.WEAR_PUSH_MOVING_INTERVAL_MS
        }
        if (!force && (now - lastWearPushMs) < interval) return
        lastWearPushMs = now
        val snapshot = TrackingStateHolder.state.value
        lifecycleScope.launch(Dispatchers.IO) {
            WearTelemetryBroadcaster.broadcastState(this@RideTrackingService, snapshot, feedbackMessage)
        }
    }

    private fun stopForegroundAndSelf() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.tracking_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.tracking_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        title: String,
        content: String,
        elapsedMs: Long,
        useChronometer: Boolean
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_motorcycle)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setUsesChronometer(useChronometer)
            .setWhen(System.currentTimeMillis() - elapsedMs)
            .setShowWhen(useChronometer)
            .setContentIntent(openIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .build()
    }

    private fun updateNotification(title: String, content: String, elapsedMs: Long, useChronometer: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(title, content, elapsedMs, useChronometer))
    }

    override fun onDestroy() {
        val rideId = activeRideId
        if (rideId != null) {
            val tail = synchronized(pendingDbPoints) {
                pendingDbPoints.toList().also { pendingDbPoints.clear() }
            }
            if (tail.isNotEmpty()) {
                app.applicationScope.launch {
                    app.repository.appendRawPointsBatch(rideId, tail)
                }
            }
        }
        tickerJob?.cancel()
        simJob?.cancel()
        try {
            fusedLocationClient.removeLocationUpdates(locationCallback)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "mototrack_recording_channel"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START_GPS = "id.mototrack.action.START_GPS"
        const val ACTION_START_SIM = "id.mototrack.action.START_SIM"
        const val ACTION_PAUSE = "id.mototrack.action.PAUSE"
        const val ACTION_RESUME = "id.mototrack.action.RESUME"
        const val ACTION_MARK_TRANSIT = "id.mototrack.action.MARK_TRANSIT"
        const val ACTION_STOP_AND_SAVE = "id.mototrack.action.STOP_AND_SAVE"
        const val ACTION_DISCARD = "id.mototrack.action.DISCARD"

        const val EXTRA_TRANSIT_CATEGORY = "extra_transit_category"
        const val EXTRA_TRANSIT_LABEL = "extra_transit_label"
        const val EXTRA_RIDE_TITLE = "extra_ride_title"

        fun sendCommand(context: Context, action: String, extras: Intent.() -> Unit = {}) {
            val intent = Intent(context, RideTrackingService::class.java).apply {
                this.action = action
                extras()
            }
            if (action == ACTION_START_GPS || action == ACTION_START_SIM) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } else {
                context.startService(intent)
            }
        }
    }
}
