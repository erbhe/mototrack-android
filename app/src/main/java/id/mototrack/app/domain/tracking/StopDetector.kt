package id.mototrack.app.domain.tracking

import id.mototrack.app.domain.geo.GeoMath
import id.mototrack.app.domain.model.TransitCategory
import id.mototrack.app.domain.model.TransitStop

sealed interface StopDetectionUpdate {
    data object Moving : StopDetectionUpdate

    data class CandidatePending(
        val anchorLatitude: Double,
        val anchorLongitude: Double,
        val startedAtMillis: Long,
        val elapsedStopMs: Long,
        val remainingToConfirmMs: Long
    ) : StopDetectionUpdate

    data class TransitActive(
        val stop: TransitStop,
        val justConfirmed: Boolean
    ) : StopDetectionUpdate

    data class TransitCompleted(
        val stop: TransitStop
    ) : StopDetectionUpdate
}

/**
 * Detects motorcycle stops and transit locations automatically when stationary for >= minStopDurationMs
 * within stopRadiusMeters (default 2 minutes, 25m radius), ignoring short stops such as traffic lights.
 * Also supports immediate manual transit tagging.
 */
class StopDetector(
    val minStopDurationMs: Long = 120_000L,
    val stopRadiusMeters: Double = 25.0,
    val exitRadiusMeters: Double = 35.0,
    val movingSpeedKmh: Float = 5.5f,
    private val enterStopSpeedKmh: Float = 3.5f
) {
    private sealed interface InternalState {
        data object Moving : InternalState
        data class Candidate(
            val anchorLat: Double,
            val anchorLon: Double,
            val startedAtMs: Long,
            var lastInsideAtMs: Long,
            var consecutiveMovingTicks: Int = 0
        ) : InternalState

        data class Confirmed(
            var stop: TransitStop,
            var consecutiveMovingTicks: Int = 0
        ) : InternalState
    }

    private var state: InternalState = InternalState.Moving
    private var nextSequenceNumber: Int = 1

    fun reset(startingSequence: Int = 1) {
        state = InternalState.Moving
        nextSequenceNumber = startingSequence
    }

    fun hasActiveConfirmedStop(): Boolean = state is InternalState.Confirmed

    fun getCurrentConfirmedStop(): TransitStop? = (state as? InternalState.Confirmed)?.stop

    fun onLocationSample(
        lat: Double,
        lon: Double,
        speedKmh: Float,
        timestampMillis: Long
    ): StopDetectionUpdate {
        return when (val current = state) {
            is InternalState.Moving -> {
                if (speedKmh < enterStopSpeedKmh) {
                    state = InternalState.Candidate(
                        anchorLat = lat,
                        anchorLon = lon,
                        startedAtMs = timestampMillis,
                        lastInsideAtMs = timestampMillis,
                        consecutiveMovingTicks = 0
                    )
                    val remaining = minStopDurationMs.coerceAtLeast(0L)
                    if (remaining == 0L) {
                        val stop = createConfirmedStop(
                            lat = lat,
                            lon = lon,
                            startMs = timestampMillis,
                            endMs = timestampMillis,
                            category = TransitCategory.AUTO.code,
                            label = "Transit #$nextSequenceNumber",
                            isManual = false
                        )
                        state = InternalState.Confirmed(stop = stop)
                        StopDetectionUpdate.TransitActive(stop = stop, justConfirmed = true)
                    } else {
                        StopDetectionUpdate.CandidatePending(
                            anchorLatitude = lat,
                            anchorLongitude = lon,
                            startedAtMillis = timestampMillis,
                            elapsedStopMs = 0L,
                            remainingToConfirmMs = remaining
                        )
                    }
                } else {
                    StopDetectionUpdate.Moving
                }
            }

            is InternalState.Candidate -> {
                val dist = GeoMath.haversineMeters(current.anchorLat, current.anchorLon, lat, lon)
                val looksMoving = dist > exitRadiusMeters || speedKmh >= movingSpeedKmh
                if (looksMoving) {
                    current.consecutiveMovingTicks += 1
                    if (dist > exitRadiusMeters || current.consecutiveMovingTicks >= 2) {
                        // Brief stop (e.g., traffic light) -> discard without recording transit
                        state = InternalState.Moving
                        return StopDetectionUpdate.Moving
                    }
                } else {
                    current.consecutiveMovingTicks = 0
                }

                if (dist <= stopRadiusMeters || (speedKmh < 4.0f && dist <= exitRadiusMeters)) {
                    current.lastInsideAtMs = timestampMillis
                }

                val elapsed = (timestampMillis - current.startedAtMs).coerceAtLeast(0L)
                if (elapsed >= minStopDurationMs) {
                    val stop = createConfirmedStop(
                        lat = current.anchorLat,
                        lon = current.anchorLon,
                        startMs = current.startedAtMs,
                        endMs = timestampMillis,
                        category = TransitCategory.AUTO.code,
                        label = "Transit #$nextSequenceNumber",
                        isManual = false
                    )
                    state = InternalState.Confirmed(stop = stop, consecutiveMovingTicks = 0)
                    StopDetectionUpdate.TransitActive(stop = stop, justConfirmed = true)
                } else {
                    StopDetectionUpdate.CandidatePending(
                        anchorLatitude = current.anchorLat,
                        anchorLongitude = current.anchorLon,
                        startedAtMillis = current.startedAtMs,
                        elapsedStopMs = elapsed,
                        remainingToConfirmMs = (minStopDurationMs - elapsed).coerceAtLeast(0L)
                    )
                }
            }

            is InternalState.Confirmed -> {
                val dist = GeoMath.haversineMeters(
                    current.stop.latitude,
                    current.stop.longitude,
                    lat,
                    lon
                )
                val looksMoving = dist > exitRadiusMeters || speedKmh >= movingSpeedKmh
                if (looksMoving) {
                    current.consecutiveMovingTicks += 1
                    if (dist > exitRadiusMeters || current.consecutiveMovingTicks >= 2) {
                        val finalized = current.stop.copy(
                            endTimeMillis = maxOf(current.stop.endTimeMillis, timestampMillis),
                            durationSeconds = ((maxOf(current.stop.endTimeMillis, timestampMillis) - current.stop.startTimeMillis) / 1000L)
                                .coerceAtLeast(1L)
                        )
                        state = InternalState.Moving
                        return StopDetectionUpdate.TransitCompleted(stop = finalized)
                    }
                } else {
                    current.consecutiveMovingTicks = 0
                }

                val updatedEnd = maxOf(current.stop.endTimeMillis, timestampMillis)
                val updated = current.stop.copy(
                    endTimeMillis = updatedEnd,
                    durationSeconds = ((updatedEnd - current.stop.startTimeMillis) / 1000L).coerceAtLeast(0L)
                )
                current.stop = updated
                StopDetectionUpdate.TransitActive(stop = updated, justConfirmed = false)
            }
        }
    }

    /**
     * Immediately confirms or upgrades the current stop as a manual transit entry.
     * Continues accumulating duration until the rider resumes moving.
     */
    fun markManualTransit(
        lat: Double,
        lon: Double,
        timestampMillis: Long,
        category: String,
        label: String
    ): TransitStop {
        val trimmedLabel = label.trim().ifEmpty {
            "${TransitCategory.fromCode(category).displayName} #$nextSequenceNumber"
        }
        return when (val current = state) {
            is InternalState.Confirmed -> {
                val updatedEnd = maxOf(current.stop.endTimeMillis, timestampMillis)
                val upgraded = current.stop.copy(
                    category = category,
                    label = trimmedLabel,
                    isManual = true,
                    endTimeMillis = updatedEnd,
                    durationSeconds = ((updatedEnd - current.stop.startTimeMillis) / 1000L).coerceAtLeast(0L)
                )
                current.stop = upgraded
                current.consecutiveMovingTicks = 0
                upgraded
            }

            is InternalState.Candidate -> {
                val stop = createConfirmedStop(
                    lat = current.anchorLat,
                    lon = current.anchorLon,
                    startMs = current.startedAtMs,
                    endMs = maxOf(current.startedAtMs, timestampMillis),
                    category = category,
                    label = trimmedLabel,
                    isManual = true
                )
                state = InternalState.Confirmed(stop = stop, consecutiveMovingTicks = 0)
                stop
            }

            is InternalState.Moving -> {
                val stop = createConfirmedStop(
                    lat = lat,
                    lon = lon,
                    startMs = timestampMillis,
                    endMs = timestampMillis,
                    category = category,
                    label = trimmedLabel,
                    isManual = true
                )
                state = InternalState.Confirmed(stop = stop, consecutiveMovingTicks = 0)
                stop
            }
        }
    }

    fun finalizeAtRideEnd(endTimeMillis: Long): TransitStop? {
        val confirmed = state as? InternalState.Confirmed ?: return null
        val safeEnd = maxOf(confirmed.stop.endTimeMillis, endTimeMillis)
        val finalized = confirmed.stop.copy(
            endTimeMillis = safeEnd,
            durationSeconds = ((safeEnd - confirmed.stop.startTimeMillis) / 1000L).coerceAtLeast(1L)
        )
        state = InternalState.Moving
        return finalized
    }

    private fun createConfirmedStop(
        lat: Double,
        lon: Double,
        startMs: Long,
        endMs: Long,
        category: String,
        label: String,
        isManual: Boolean
    ): TransitStop {
        val seq = nextSequenceNumber++
        val safeEnd = maxOf(startMs, endMs)
        return TransitStop(
            sequenceNumber = seq,
            latitude = lat,
            longitude = lon,
            startTimeMillis = startMs,
            endTimeMillis = safeEnd,
            durationSeconds = ((safeEnd - startMs) / 1000L).coerceAtLeast(0L),
            category = category,
            label = label,
            isManual = isManual
        )
    }
}
