package id.mototrack.app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.mototrack.app.domain.geo.GeoMath
import id.mototrack.app.ui.theme.MotoColors
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Animated radial Hero Speedometer dial with smooth needle physics, zone-colored arc,
 * auto-scaled ceiling, and crisp tabular digital readout.
 */
@Composable
fun HeroSpeedometerDial(
    speedKmh: Float,
    maxScaleKmh: Float,
    zoneColor: Color,
    isStopped: Boolean = false,
    size: Dp = 88.dp,
    modifier: Modifier = Modifier
) {
    val ceiling = maxScaleKmh.coerceAtLeast(80f)
    val clampedRatio = (speedKmh / ceiling).coerceIn(0f, 1f)
    val animatedRatio by animateFloatAsState(
        targetValue = clampedRatio,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.78f),
        label = "speedNeedle"
    )
    val activeColor = if (isStopped) MotoColors.Amber else zoneColor

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val strokeW = w * 0.085f
            val inset = strokeW * 0.9f
            val arcSize = Size(w - inset * 2f, h - inset * 2f)
            val topLeft = Offset(inset, inset)
            val startAngle = 140f
            val sweepTotal = 260f

            // Background dial fill
            drawCircle(
                color = Color(0xCC0B1120),
                radius = w * 0.49f
            )

            // Dim track arc
            drawArc(
                color = Color(0xFF23304A),
                startAngle = startAngle,
                sweepAngle = sweepTotal,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )

            // Active speed arc
            drawArc(
                color = activeColor,
                startAngle = startAngle,
                sweepAngle = sweepTotal * animatedRatio,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )

            // Tick marks every 20%
            val cx = w / 2f
            val cy = h / 2f
            val outerR = (w / 2f) - inset - strokeW * 0.55f
            val innerR = outerR - w * 0.06f
            for (i in 0..5) {
                val deg = Math.toRadians((startAngle + (sweepTotal * i / 5f)).toDouble())
                val sx = cx + (cos(deg) * outerR).toFloat()
                val sy = cy + (sin(deg) * outerR).toFloat()
                val ex = cx + (cos(deg) * innerR).toFloat()
                val ey = cy + (sin(deg) * innerR).toFloat()
                drawLine(Color(0x8894A3B8), Offset(sx, sy), Offset(ex, ey), strokeWidth = 1.5f)
            }

            // Rotating indicator needle
            val needleAngleDeg = startAngle + sweepTotal * animatedRatio + 90f
            rotate(degrees = needleAngleDeg, pivot = Offset(cx, cy)) {
                drawLine(
                    color = Color.White,
                    start = Offset(cx, cy - w * 0.14f),
                    end = Offset(cx, cy - outerR + 2f),
                    strokeWidth = 2.4f,
                    cap = StrokeCap.Round
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 6.dp)) {
            Text(
                text = speedKmh.roundToInt().toString(),
                color = if (isStopped) MotoColors.Amber else Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 24.sp
            )
            Text(
                text = "km/j",
                color = activeColor,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * Compact floating Azimuth compass ring showing direction arrow, degree, and Indonesian cardinal code.
 */
@Composable
fun AzimuthCompassPill(
    bearingDeg: Float,
    altitudeMeters: Double?,
    modifier: Modifier = Modifier
) {
    val normDeg = ((bearingDeg % 360f) + 360f) % 360f
    val (shortDir, _) = GeoMath.cardinalDirectionId(normDeg)
    val animBearing by animateFloatAsState(
        targetValue = normDeg,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "azimuth"
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        modifier = modifier
            .background(Color(0xBF0B1120), RoundedCornerShape(20.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Canvas(modifier = Modifier.size(26.dp)) {
            val c = Offset(size.width / 2f, size.height / 2f)
            drawCircle(Color(0xFF1E293B), radius = size.width / 2f)
            drawCircle(Color(0xFF475569), radius = size.width / 2f, style = Stroke(width = 1.5f))
            rotate(degrees = animBearing, pivot = c) {
                val p = Path().apply {
                    moveTo(c.x, 4f)
                    lineTo(c.x + 5f, c.y + 4f)
                    lineTo(c.x, c.y + 1f)
                    lineTo(c.x - 5f, c.y + 4f)
                    close()
                }
                drawPath(p, color = MotoColors.PrimaryOrange)
            }
        }
        Column {
            Text(
                text = "${normDeg.roundToInt()}° $shortDir",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (altitudeMeters != null) "${altitudeMeters.roundToInt()} mdpl" else "Elev --",
                color = MotoColors.Cyan,
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

/**
 * Corner mini Elevation sparkline with live scrubber marker (clickable to expand full Elevation drawer).
 */
@Composable
fun ElevationSparklinePill(
    altitudes: List<Double>,
    currentProgress: Float,
    currentAltitudeMeters: Double?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val valid = altitudes.filter { !it.isNaN() }
    Column(
        modifier = modifier
            .background(Color(0xBF0B1120), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("⛰", fontSize = 10.sp)
            Text(
                text = if (currentAltitudeMeters != null) "${currentAltitudeMeters.roundToInt()} mdpl" else "Elevasi",
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Canvas(
            modifier = Modifier
                .size(width = 76.dp, height = 28.dp)
        ) {
            if (valid.size < 2) {
                drawLine(Color(0xFF334155), Offset(0f, size.height * 0.6f), Offset(size.width, size.height * 0.6f), strokeWidth = 2f)
                return@Canvas
            }
            val minA = valid.minOrNull() ?: 0.0
            val maxA = valid.maxOrNull() ?: 1.0
            val span = (maxA - minA).coerceAtLeast(5.0)
            val step = (valid.size - 1).coerceAtLeast(1)

            val strokePath = Path()
            val fillPath = Path()
            for (i in valid.indices) {
                val x = (i.toFloat() / step) * size.width
                val y = size.height - (((valid[i] - minA) / span).toFloat() * (size.height - 4f)) - 2f
                if (i == 0) {
                    strokePath.moveTo(x, y)
                    fillPath.moveTo(x, size.height)
                    fillPath.lineTo(x, y)
                } else {
                    strokePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo(size.width, size.height)
            fillPath.close()

            drawPath(
                fillPath,
                brush = Brush.verticalGradient(listOf(Color(0x6606B6D4), Color(0x0506B6D4)))
            )
            drawPath(strokePath, color = MotoColors.Cyan, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))

            val curIdx = ((currentProgress.coerceIn(0f, 1f)) * step).roundToInt().coerceIn(0, valid.lastIndex)
            val cx = (curIdx.toFloat() / step) * size.width
            val cy = size.height - (((valid[curIdx] - minA) / span).toFloat() * (size.height - 4f)) - 2f
            drawCircle(Color.White, radius = 3.dp.toPx(), center = Offset(cx, cy))
            drawCircle(MotoColors.Cyan, radius = 1.6.dp.toPx(), center = Offset(cx, cy))
        }
    }
}

/**
 * Full-width interactive Elevation profile graph for the bottom drawer.
 */
@Composable
fun MetricAreaGraph(
    values: List<Float>,
    progress: Float,
    lineColor: Color,
    unitLabel: String,
    modifier: Modifier = Modifier
) {
    if (values.size < 2) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(84.dp)
                .background(MotoColors.SurfaceElevated, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text("Belum ada data $unitLabel untuk perjalanan ini.", color = MotoColors.TextMuted, fontSize = 11.sp)
        }
        return
    }
    val minV = values.minOrNull() ?: 0f
    val maxV = values.maxOrNull() ?: 1f
    val span = (maxV - minV).coerceAtLeast(1f)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Min ${minV.roundToInt()} $unitLabel", color = MotoColors.TextMuted, fontSize = 10.sp)
            Text("Maks ${maxV.roundToInt()} $unitLabel", color = lineColor, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp)
                .background(MotoColors.SurfaceElevated, RoundedCornerShape(10.dp))
                .padding(horizontal = 6.dp, vertical = 8.dp)
        ) {
            val step = (values.size - 1).coerceAtLeast(1)
            val stroke = Path()
            val fill = Path()
            for (i in values.indices) {
                val x = (i.toFloat() / step) * size.width
                val y = size.height - ((values[i] - minV) / span) * size.height
                if (i == 0) {
                    stroke.moveTo(x, y)
                    fill.moveTo(x, size.height)
                    fill.lineTo(x, y)
                } else {
                    stroke.lineTo(x, y)
                    fill.lineTo(x, y)
                }
            }
            fill.lineTo(size.width, size.height)
            fill.close()
            drawPath(fill, brush = Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.35f), Color.Transparent)))
            drawPath(stroke, color = lineColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))

            val cx = progress.coerceIn(0f, 1f) * size.width
            val idx = (progress.coerceIn(0f, 1f) * step).roundToInt().coerceIn(0, values.lastIndex)
            val cy = size.height - ((values[idx] - minV) / span) * size.height
            drawLine(Color(0x88FFFFFF), Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 1.5f)
            drawCircle(Color.White, radius = 4.dp.toPx(), center = Offset(cx, cy))
            drawCircle(lineColor, radius = 2.2.dp.toPx(), center = Offset(cx, cy))
        }
    }
}
