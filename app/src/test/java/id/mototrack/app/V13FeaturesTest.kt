package id.mototrack.app

import id.mototrack.app.data.preferences.MotorCondition
import id.mototrack.app.data.preferences.MotorType
import id.mototrack.app.domain.elevation.ElevationHelper
import id.mototrack.app.domain.export.RideExporter
import id.mototrack.app.domain.fuel.FuelEstimator
import id.mototrack.app.domain.fuel.FuelPriceUpdater
import id.mototrack.app.domain.geo.GeoMath
import id.mototrack.app.domain.geo.NominatimGeocoder
import id.mototrack.app.domain.model.RideFullDetail
import id.mototrack.app.domain.model.RideSummary
import id.mototrack.app.domain.model.RoutePoint
import id.mototrack.app.wear.HeartRateBatchPayload
import id.mototrack.app.wear.HeartRateSample
import id.mototrack.app.wear.WearProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V13FeaturesTest {

    @Test
    fun fuelEstimator_respectsMotorProfileConditionAndUphillPenalty() {
        val flatPoints = listOf(
            RoutePoint(-6.890, 107.610, 0L, 50f, 0f, altitudeMeters = 700.0),
            RoutePoint(-6.872, 107.610, 144_000L, 50f, 0f, altitudeMeters = 700.0)
        )
        val uphillPoints = listOf(
            RoutePoint(-6.890, 107.610, 0L, 50f, 0f, altitudeMeters = 700.0),
            RoutePoint(-6.872, 107.610, 144_000L, 50f, 0f, altitudeMeters = 860.0)
        )

        val bebekPrima = FuelEstimator.estimate(
            points = flatPoints,
            totalDistanceMeters = 2000.0,
            motorType = MotorType.BEBEK,
            motorCc = 110,
            motorCondition = MotorCondition.PRIMA,
            fuelPriceIdr = 15_950
        )
        val sportBorosUphill = FuelEstimator.estimate(
            points = uphillPoints,
            totalDistanceMeters = 2000.0,
            motorType = MotorType.SPORT,
            motorCc = 250,
            motorCondition = MotorCondition.KURANG_PRIMA,
            fuelPriceIdr = 15_950
        )
        val customOverride = FuelEstimator.estimate(
            points = flatPoints,
            totalDistanceMeters = 2000.0,
            motorType = MotorType.SPORT,
            motorCc = 600,
            motorCondition = MotorCondition.KURANG_PRIMA,
            fuelPriceIdr = 15_950,
            customKmPerLiter = 40.0
        )

        assertTrue(sportBorosUphill.totalLiters > bebekPrima.totalLiters * 1.8)
        assertTrue(sportBorosUphill.estimatedCostIdr > bebekPrima.estimatedCostIdr)
        assertTrue(sportBorosUphill.uphillSharePct > 50f)
        assertEquals(40.0, customOverride.baseKmPerLiter, 0.01)
    }

    @Test
    fun fuelPriceUpdater_extractsSanePriceAndRejectsOutOfBounds() {
        val regex = FuelPriceUpdater.buildPriceRegex(id.mototrack.app.data.preferences.FuelType.PERTAMAX)!!
        val okHtml = "<div>Pertamax (RON 92) <span>Rp 15.950</span></div>"
        val badHtml = "<div>Pertamax <span>Rp 99.999</span></div>"
        assertEquals(15_950, FuelPriceUpdater.extractPriceFromHtml(okHtml, regex))
        assertNull(FuelPriceUpdater.extractPriceFromHtml(badHtml, regex))
    }

    @Test
    fun elevationHelper_filtersSmallJitterDeadband() {
        val points = listOf(
            RoutePoint(0.0, 0.0, 0L, 40f, 0f, altitudeMeters = 100.0),
            RoutePoint(0.0, 0.0, 1000L, 40f, 0f, altitudeMeters = 101.2), // jitter ignored
            RoutePoint(0.0, 0.0, 2000L, 40f, 0f, altitudeMeters = 100.4), // jitter ignored
            RoutePoint(0.0, 0.0, 3000L, 40f, 0f, altitudeMeters = 112.0), // +12m climb
            RoutePoint(0.0, 0.0, 4000L, 40f, 0f, altitudeMeters = 106.0)  // -6m descent
        )
        val stats = ElevationHelper.computeStats(points)
        assertEquals(12.0, stats.gainMeters, 0.1)
        assertEquals(6.0, stats.lossMeters, 0.1)
        assertEquals(100.0, stats.minMeters ?: 0.0, 0.1)
        assertEquals(112.0, stats.maxMeters ?: 0.0, 0.1)
    }

    @Test
    fun geoMath_cardinalDirectionIndonesian() {
        assertEquals("U" to "Utara", GeoMath.cardinalDirectionId(0f))
        assertEquals("TL" to "Timur Laut", GeoMath.cardinalDirectionId(45f))
        assertEquals("T" to "Timur", GeoMath.cardinalDirectionId(90f))
        assertEquals("S" to "Selatan", GeoMath.cardinalDirectionId(180f))
        assertEquals("B" to "Barat", GeoMath.cardinalDirectionId(270f))
        assertEquals("BL" to "Barat Laut", GeoMath.cardinalDirectionId(315f))
    }

    @Test
    fun nominatimGeocoder_formatsRoadBeforeVillageDistrictCityState() {
        val sampleJson = """
            {
              "address": {
                "road": "Jalan Bukit Dago Utara I",
                "suburb": "Dago",
                "city_district": "Coblong",
                "city": "Kota Bandung",
                "state": "Jawa Barat"
              }
            }
        """.trimIndent()
        val parsed = NominatimGeocoder.parseNominatimJson(sampleJson)
        assertNotNull(parsed)
        assertEquals(
            "Jalan Bukit Dago Utara I · Dago · Coblong · Kota Bandung · Jawa Barat",
            parsed?.formattedShort()
        )
    }

    @Test
    fun wearProtocol_roundTripsHeartRateBatch() {
        val payload = HeartRateBatchPayload(
            samples = listOf(
                HeartRateSample(1000L, 88),
                HeartRateSample(3000L, 102)
            )
        )
        val encoded = WearProtocol.encodeHeartRateBatch(payload)
        val decoded = WearProtocol.decodeHeartRateBatch(encoded)
        assertNotNull(decoded)
        assertEquals(2, decoded?.samples?.size)
        assertEquals(102, decoded?.samples?.get(1)?.bpm)
    }

    @Test
    fun rideExporter_includesElevationAndHeartRateInGpx() {
        val pts = listOf(
            RoutePoint(-6.890, 107.610, 1_700_000_000_000L, 42f, 15f, altitudeMeters = 742.5, heartRateBpm = 96),
            RoutePoint(-6.885, 107.614, 1_700_000_030_000L, 58f, 20f, altitudeMeters = 768.0, heartRateBpm = 114)
        )
        val summary = RideSummary(
            id = 7L,
            title = "Test Ride",
            startTimeMillis = pts.first().timestampMillis,
            endTimeMillis = pts.last().timestampMillis,
            totalDurationMs = 30_000L,
            movingDurationMs = 30_000L,
            stoppedDurationMs = 0L,
            distanceMeters = 700.0,
            avgSpeedKmh = 50f,
            maxSpeedKmh = 58f,
            isSnappedToRoad = false,
            rawPointCount = 2,
            snappedPointCount = 0,
            stopCount = 0
        )
        val gpx = RideExporter.toGpx(RideFullDetail(summary, pts, emptyList(), emptyList()), preferSnapped = false)
        assertTrue(gpx.contains("<ele>742.5</ele>"))
        assertTrue(gpx.contains("<gpxtpx:hr>114</gpxtpx:hr>"))
    }
}
