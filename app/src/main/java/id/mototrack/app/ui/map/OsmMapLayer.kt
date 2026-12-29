package id.mototrack.app.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import id.mototrack.app.domain.analysis.ColoredPolylineSegment
import id.mototrack.app.domain.model.RoutePoint
import id.mototrack.app.domain.model.TransitStop
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.TilesOverlay
import kotlin.math.abs

enum class OsmTileVariant {
    DARK,
    LIGHT,
    SATELLITE
}

private val EsriWorldImagerySource = object : OnlineTileSourceBase(
    "EsriWorldImagery",
    0,
    19,
    256,
    ".jpg",
    arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/")
) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val z = MapTileIndex.getZoom(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        return "$baseUrl$z/$y/$x"
    }
}

/**
 * Lightweight osmdroid Overlay drawing the animated motorcycle directional arrow at 60fps
 * without recreating static route polylines or transit markers.
 */
private class RiderDirectionalOverlay(context: Context) : Overlay() {
    var riderState: RiderMarkerState? = null
    private val density = context.resources.displayMetrics.density

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        strokeJoin = Paint.Join.ROUND
        color = Color.parseColor("#0B1120")
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val reusablePoint = Point()
    private val arrowPath = Path()

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val rm = riderState ?: return
        val geo = GeoPoint(rm.latitude, rm.longitude)
        mapView.projection.toPixels(geo, reusablePoint)
        val px = reusablePoint.x.toFloat()
        val py = reusablePoint.y.toFloat()

        haloPaint.color = if (rm.isStopped) Color.parseColor("#66F59E0B") else Color.parseColor("#5538BDF8")
        fillPaint.color = if (rm.isStopped) Color.parseColor("#F59E0B") else Color.parseColor("#38BDF8")

        canvas.drawCircle(px, py, 20f * density, haloPaint)

        canvas.save()
        canvas.rotate(rm.bearing, px, py)
        val r = 11f * density
        arrowPath.reset()
        arrowPath.moveTo(px, py - r * 1.15f)
        arrowPath.lineTo(px + r * 0.85f, py + r * 0.85f)
        arrowPath.lineTo(px, py + r * 0.38f)
        arrowPath.lineTo(px - r * 0.85f, py + r * 0.85f)
        arrowPath.close()
        canvas.drawPath(arrowPath, strokePaint)
        canvas.drawPath(arrowPath, fillPaint)
        canvas.restore()
    }
}

/**
 * Native OpenStreetMap / Satellite layer backed by osmdroid (100% free, zero API key required).
 * Supports OSM Gelap (inverted night), OSM Terang, and Esri World Imagery Satellite tiles,
 * progressive trail dimming during replay, numbered transit pins, and Top Speed pin.
 */
@Composable
fun OsmMapLayer(
    segments: List<ColoredPolylineSegment>,
    stops: List<TransitStop>,
    startPoint: RoutePoint?,
    endPoint: RoutePoint?,
    riderMarker: RiderMarkerState?,
    cameraFollowRider: Boolean,
    focusedLocation: Pair<Double, Double>?,
    tileVariant: OsmTileVariant,
    replayProgress: Float? = null,
    topSpeedPoint: RoutePoint? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            minZoomLevel = 4.0
            maxZoomLevel = 20.0
            isTilesScaledToDpi = true
            controller.setZoom(14.0)
            controller.setCenter(GeoPoint(-6.8902, 107.6132))
        }
    }

    val riderOverlay = remember { RiderDirectionalOverlay(context) }
    val staticOverlays = remember { mutableListOf<Overlay>() }
    var hasFittedRoute by remember { mutableStateOf(false) }
    var lastRouteSignature by remember { mutableStateOf("") }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDetach()
        }
    }

    // Apply tile source and dark/light/satellite filter
    LaunchedEffect(tileVariant, mapView) {
        when (tileVariant) {
            OsmTileVariant.DARK -> {
                mapView.setTileSource(TileSourceFactory.MAPNIK)
                mapView.overlayManager.tilesOverlay.setColorFilter(TilesOverlay.INVERT_COLORS)
                mapView.overlayManager.tilesOverlay.loadingBackgroundColor = Color.parseColor("#0B1120")
                mapView.overlayManager.tilesOverlay.loadingLineColor = Color.parseColor("#1E293B")
                mapView.setBackgroundColor(Color.parseColor("#0B1120"))
            }
            OsmTileVariant.LIGHT -> {
                mapView.setTileSource(TileSourceFactory.MAPNIK)
                mapView.overlayManager.tilesOverlay.setColorFilter(null)
                mapView.overlayManager.tilesOverlay.loadingBackgroundColor = Color.parseColor("#E2E8F0")
                mapView.overlayManager.tilesOverlay.loadingLineColor = Color.parseColor("#CBD5E1")
                mapView.setBackgroundColor(Color.parseColor("#E2E8F0"))
            }
            OsmTileVariant.SATELLITE -> {
                mapView.setTileSource(EsriWorldImagerySource)
                mapView.overlayManager.tilesOverlay.setColorFilter(null)
                mapView.overlayManager.tilesOverlay.loadingBackgroundColor = Color.parseColor("#0F172A")
                mapView.overlayManager.tilesOverlay.loadingLineColor = Color.parseColor("#1E293B")
                mapView.setBackgroundColor(Color.parseColor("#0F172A"))
            }
        }
        mapView.invalidate()
    }

    // Bucket progress into 2% steps so polylines don't rebuild every frame at 60fps
    val quantizedProgress = replayProgress?.let { (it * 50f).toInt() / 50f }

    LaunchedEffect(segments, stops, startPoint, endPoint, topSpeedPoint, tileVariant, quantizedProgress) {
        mapView.overlays.removeAll(staticOverlays)
        staticOverlays.clear()

        val casingColor = if (tileVariant == OsmTileVariant.LIGHT) Color.parseColor("#BB0F172A") else Color.parseColor("#CC020617")
        val density = context.resources.displayMetrics.density
        val startMs = startPoint?.timestampMillis ?: segments.firstOrNull()?.points?.firstOrNull()?.timestampMillis ?: 0L
        val endMs = endPoint?.timestampMillis ?: segments.lastOrNull()?.points?.lastOrNull()?.timestampMillis ?: startMs
        val spanMs = (endMs - startMs).coerceAtLeast(1L)
        val cutoffMs = quantizedProgress?.let { startMs + (it * spanMs).toLong() }

        // 1. Dark road casing pass
        for (seg in segments) {
            if (seg.points.size < 2) continue
            val casing = Polyline(mapView).apply {
                setPoints(seg.points.map { GeoPoint(it.latitude, it.longitude) })
                outlinePaint.color = casingColor
                outlinePaint.strokeWidth = 10f * density
                outlinePaint.strokeCap = Paint.Cap.ROUND
                outlinePaint.strokeJoin = Paint.Join.ROUND
                infoWindow = null
            }
            staticOverlays.add(casing)
        }

        // 2. Colored speed/time zone pass (dim upcoming trail during replay)
        for (seg in segments) {
            if (seg.points.size < 2) continue
            val baseColor = seg.colorHex.toInt()
            val segMidMs = (seg.points.first().timestampMillis + seg.points.last().timestampMillis) / 2L
            val isFuture = cutoffMs != null && segMidMs > cutoffMs
            val drawColor = if (isFuture) {
                Color.argb(95, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
            } else {
                baseColor
            }
            val line = Polyline(mapView).apply {
                setPoints(seg.points.map { GeoPoint(it.latitude, it.longitude) })
                outlinePaint.color = drawColor
                outlinePaint.strokeWidth = if (isFuture) 4.2f * density else 5.8f * density
                outlinePaint.strokeCap = Paint.Cap.ROUND
                outlinePaint.strokeJoin = Paint.Join.ROUND
                infoWindow = null
            }
            staticOverlays.add(line)
        }

        // 3. Start & End markers
        startPoint?.let {
            val marker = Marker(mapView).apply {
                position = GeoPoint(it.latitude, it.longitude)
                title = "Mulai"
                icon = createCircleBadgeDrawable(context, Color.parseColor("#10B981"), "S", 24)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            }
            staticOverlays.add(marker)
        }
        endPoint?.let {
            if (startPoint == null || it.timestampMillis != startPoint.timestampMillis) {
                val marker = Marker(mapView).apply {
                    position = GeoPoint(it.latitude, it.longitude)
                    title = "Selesai"
                    icon = createCircleBadgeDrawable(context, Color.parseColor("#EF4444"), "F", 24)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                }
                staticOverlays.add(marker)
            }
        }

        // 4. Optional Top Speed pin (violet)
        topSpeedPoint?.let {
            val marker = Marker(mapView).apply {
                position = GeoPoint(it.latitude, it.longitude)
                title = "Top Speed ${it.speedKmh.toInt()} km/j"
                icon = createCircleBadgeDrawable(context, Color.parseColor("#8B5CF6"), "⚡", 24)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            }
            staticOverlays.add(marker)
        }

        // 5. Numbered Orange Transit stop markers
        for (stop in stops) {
            val durMin = stop.durationSeconds / 60
            val durSec = stop.durationSeconds % 60
            val marker = Marker(mapView).apply {
                position = GeoPoint(stop.latitude, stop.longitude)
                title = "#${stop.sequenceNumber} ${stop.label}"
                snippet = "Transit • ${durMin}m ${durSec}d"
                icon = createCircleBadgeDrawable(context, Color.parseColor("#F97316"), stop.sequenceNumber.toString(), 28)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            }
            staticOverlays.add(marker)
        }

        mapView.overlays.addAll(staticOverlays)
        mapView.overlays.remove(riderOverlay)
        mapView.overlays.add(riderOverlay)

        val allPoints = segments.flatMap { it.points }
        val signature = "${startPoint?.timestampMillis}_${endPoint?.timestampMillis}_${allPoints.size > 1}"
        if (allPoints.size >= 2 && (!hasFittedRoute || signature != lastRouteSignature) && !cameraFollowRider && focusedLocation == null) {
            hasFittedRoute = true
            lastRouteSignature = signature
            val minLat = allPoints.minOf { it.latitude }
            val maxLat = allPoints.maxOf { it.latitude }
            val minLon = allPoints.minOf { it.longitude }
            val maxLon = allPoints.maxOf { it.longitude }
            mapView.post {
                if (abs(maxLat - minLat) > 0.0005 || abs(maxLon - minLon) > 0.0005) {
                    val bbox = BoundingBox(maxLat, maxLon, minLat, minLon)
                    try {
                        mapView.zoomToBoundingBox(bbox, true, (76 * density).toInt())
                    } catch (_: Exception) {
                        mapView.controller.setZoom(14.5)
                        mapView.controller.setCenter(GeoPoint((minLat + maxLat) / 2.0, (minLon + maxLon) / 2.0))
                    }
                } else {
                    mapView.controller.setZoom(16.0)
                    mapView.controller.setCenter(GeoPoint(minLat, minLon))
                }
            }
        }
        mapView.invalidate()
    }

    LaunchedEffect(riderMarker, cameraFollowRider) {
        riderOverlay.riderState = riderMarker
        if (!mapView.overlays.contains(riderOverlay)) {
            mapView.overlays.add(riderOverlay)
        }
        if (cameraFollowRider && riderMarker != null) {
            if (mapView.zoomLevelDouble < 15.0) {
                mapView.controller.setZoom(15.5)
            }
            mapView.controller.setCenter(GeoPoint(riderMarker.latitude, riderMarker.longitude))
        }
        mapView.invalidate()
    }

    LaunchedEffect(focusedLocation) {
        if (focusedLocation != null) {
            mapView.controller.animateTo(
                GeoPoint(focusedLocation.first, focusedLocation.second),
                16.5,
                450L
            )
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize()
        )

        Surface(
            color = androidx.compose.ui.graphics.Color(0x990B1120),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 8.dp, top = 56.dp)
        ) {
            Text(
                text = if (tileVariant == OsmTileVariant.SATELLITE) "© Esri World Imagery" else "© OpenStreetMap",
                color = androidx.compose.ui.graphics.Color(0xCCCBD5E1),
                fontSize = 8.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }
    }
}

private fun createCircleBadgeDrawable(
    context: Context,
    fillColor: Int,
    label: String,
    sizeDp: Int
): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val px = (sizeDp * density).toInt().coerceAtLeast(24)
    val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val cx = px / 2f
    val cy = px / 2f

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0B1120")
        style = Paint.Style.FILL
    }
    val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fillColor
        style = Paint.Style.FILL
    }
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = (sizeDp * 0.42f) * density
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    canvas.drawCircle(cx, cy, cx, borderPaint)
    canvas.drawCircle(cx, cy, cx - 2f * density, circlePaint)
    val textY = cy - (textPaint.descent() + textPaint.ascent()) / 2f
    canvas.drawText(label, cx, textY, textPaint)
    return BitmapDrawable(context.resources, bitmap)
}
