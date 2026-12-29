package id.mototrack.app.domain.fuel

import id.mototrack.app.data.preferences.MotorCondition
import id.mototrack.app.data.preferences.MotorType
import id.mototrack.app.domain.geo.GeoMath
import id.mototrack.app.domain.model.RoutePoint
import kotlin.math.roundToLong

data class FuelAnalysisResult(
    val totalLiters: Double,
    val estimatedCostIdr: Long,
    val costPerKmIdr: Long,
    val effectiveKmPerLiter: Double,
    val baseKmPerLiter: Double,
    val macetSharePct: Float,
    val cruisingSharePct: Float,
    val fastSharePct: Float,
    val uphillSharePct: Float,
    val ecoScore: Int,
    val ecoVerdict: String,
    val profileLabel: String,
    val fuelPriceIdr: Int
)

/**
 * Estimates motorcycle fuel consumption & cost using motor profile (type, CC, condition),
 * speed-tier burn multipliers, and uphill elevation gain penalties.
 */
object FuelEstimator {

    fun baseEfficiencyKmPerLiter(
        motorType: MotorType,
        motorCc: Int,
        motorCondition: MotorCondition,
        customKmPerLiter: Double = 0.0
    ): Double {
        if (customKmPerLiter > 1.0) {
            return customKmPerLiter.coerceIn(5.0, 120.0)
        }
        val cc = motorCc.coerceIn(50, 1500)
        // Baseline reference curve for average well-tuned Indonesian motorcycles.
        val rawByCc = when {
            cc <= 115 -> 52.0
            cc <= 130 -> 47.0
            cc <= 160 -> 42.0
            cc <= 185 -> 37.0
            cc <= 260 -> 30.0
            cc <= 350 -> 25.0
            cc <= 550 -> 21.0
            cc <= 750 -> 18.0
            cc <= 1050 -> 15.0
            else -> 13.0
        }
        return (rawByCc * motorType.efficiencyMultiplier * motorCondition.efficiencyMultiplier)
            .coerceIn(8.0, 85.0)
    }

    fun speedBurnMultiplier(speedKmh: Float): Double = when {
        speedKmh < 3f -> 0.0
        speedKmh < 20f -> 1.30 // stop & go / macet
        speedKmh < 40f -> 1.10 // dalam kota pelan
        speedKmh < 60f -> 1.00 // cruising paling hemat
        speedKmh < 80f -> 1.12 // cepat / touring sedang
        else -> 1.28           // kecepatan tinggi / hambatan angin besar
    }

    fun estimate(
        points: List<RoutePoint>,
        totalDistanceMeters: Double,
        motorType: MotorType,
        motorCc: Int,
        motorCondition: MotorCondition,
        fuelPriceIdr: Int,
        customKmPerLiter: Double = 0.0
    ): FuelAnalysisResult {
        val baseKmL = baseEfficiencyKmPerLiter(motorType, motorCc, motorCondition, customKmPerLiter)
        val profileLabel = if (customKmPerLiter > 1.0) {
            "Custom ${String.format("%.1f", baseKmL)} km/L"
        } else {
            "${motorType.displayName} · ${motorCc}cc · ${motorCondition.displayName}"
        }

        if (totalDistanceMeters <= 10.0) {
            return FuelAnalysisResult(
                totalLiters = 0.0,
                estimatedCostIdr = 0L,
                costPerKmIdr = 0L,
                effectiveKmPerLiter = baseKmL,
                baseKmPerLiter = baseKmL,
                macetSharePct = 0f,
                cruisingSharePct = 0f,
                fastSharePct = 0f,
                uphillSharePct = 0f,
                ecoScore = 100,
                ecoVerdict = "Siap dihitung",
                profileLabel = profileLabel,
                fuelPriceIdr = fuelPriceIdr
            )
        }

        var litersFromSegments = 0.0
        var distFromSegments = 0.0
        var macetDist = 0.0
        var cruiseDist = 0.0
        var fastDist = 0.0
        var uphillDist = 0.0

        if (points.size >= 2) {
            for (i in 1 until points.size) {
                val a = points[i - 1]
                val b = points[i]
                val segMeters = GeoMath.haversineMeters(
                    a.latitude, a.longitude, b.latitude, b.longitude
                )
                if (segMeters < 0.5) continue
                val segKm = segMeters / 1000.0
                val avgSpeed = ((a.speedKmh + b.speedKmh) * 0.5f).coerceAtLeast(0f)
                val speedMult = speedBurnMultiplier(avgSpeed).let { if (it == 0.0) 1.15 else it }

                var gradeMult = 1.0
                val altA = a.altitudeMeters
                val altB = b.altitudeMeters
                if (altA != null && altB != null) {
                    val deltaAlt = altB - altA
                    val grade = deltaAlt / segMeters
                    if (deltaAlt > 0.3 && grade > 0.015) {
                        // Gentle-to-steep uphill burns up to +45% fuel; downhill recovers partially.
                        gradeMult = (1.0 + (grade * 5.0).coerceAtMost(0.45))
                        uphillDist += segMeters
                    } else if (deltaAlt < -0.3 && grade < -0.02) {
                        gradeMult = (1.0 - ((-grade) * 2.2).coerceAtMost(0.22))
                    }
                }

                litersFromSegments += (segKm / baseKmL) * speedMult * gradeMult
                distFromSegments += segMeters

                when {
                    avgSpeed < 25f -> macetDist += segMeters
                    avgSpeed < 62f -> cruiseDist += segMeters
                    else -> fastDist += segMeters
                }
            }
        }

        val totalLiters = if (distFromSegments > 20.0) {
            // Scale slightly to match summary totalDistanceMeters if snapped distance differs.
            val scale = (totalDistanceMeters / distFromSegments).coerceIn(0.75, 1.35)
            litersFromSegments * scale
        } else {
            (totalDistanceMeters / 1000.0) / baseKmL
        }

        val totalKm = (totalDistanceMeters / 1000.0).coerceAtLeast(0.001)
        val effectiveKmL = if (totalLiters > 0.0001) totalKm / totalLiters else baseKmL
        val costIdr = (totalLiters * fuelPriceIdr).roundToLong()
        val costPerKm = (costIdr / totalKm).roundToLong()

        val denom = distFromSegments.coerceAtLeast(1.0)
        val macetPct = ((macetDist / denom) * 100.0).toFloat().coerceIn(0f, 100f)
        val cruisePct = ((cruiseDist / denom) * 100.0).toFloat().coerceIn(0f, 100f)
        val fastPct = ((fastDist / denom) * 100.0).toFloat().coerceIn(0f, 100f)
        val uphillPct = ((uphillDist / denom) * 100.0).toFloat().coerceIn(0f, 100f)

        val ecoRatio = (effectiveKmL / baseKmL).coerceIn(0.55, 1.15)
        val ecoScore = ((ecoRatio - 0.55) / 0.55 * 100.0).toInt().coerceIn(35, 100)
        val ecoVerdict = when {
            ecoScore >= 82 -> "Sangat Irit"
            ecoScore >= 68 -> "Efisien"
            ecoScore >= 52 -> "Normal"
            else -> "Agak Boros"
        }

        return FuelAnalysisResult(
            totalLiters = totalLiters,
            estimatedCostIdr = costIdr,
            costPerKmIdr = costPerKm,
            effectiveKmPerLiter = effectiveKmL,
            baseKmPerLiter = baseKmL,
            macetSharePct = macetPct,
            cruisingSharePct = cruisePct,
            fastSharePct = fastPct,
            uphillSharePct = uphillPct,
            ecoScore = ecoScore,
            ecoVerdict = ecoVerdict,
            profileLabel = profileLabel,
            fuelPriceIdr = fuelPriceIdr
        )
    }
}
