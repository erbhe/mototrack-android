package id.mototrack.app.ui.map

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import id.mototrack.app.data.preferences.BasemapStyle
import id.mototrack.app.data.preferences.MapProvider
import id.mototrack.app.domain.analysis.ColoredPolylineSegment
import id.mototrack.app.domain.model.RoutePoint
import id.mototrack.app.domain.model.TransitStop
import id.mototrack.app.ui.theme.MotoColors
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.cos

data class RiderMarkerState(
    val latitude: Double,
    val longitude: Double,
    val bearing: Float,
    val speedKmh: Float,
    val isStopped: Boolean = false
)

data class MapApiKeyConfig(
    val buildTimeKey: String,
    val runtimeKey: String
)

private const val DARK_MAP_STYLE_JSON = """
[
  {"elementType":"geometry","stylers":[{"color":"#121a2b"}]},
  {"elementType":"labels.text.stroke","stylers":[{"color":"#0b1120"}]},
  {"elementType":"labels.text.fill","stylers":[{"color":"#8b9bb8"}]},
  {"featureType":"road","elementType":"geometry","stylers":[{"color":"#24324d"}]},
  {"featureType":"road","elementType":"geometry.stroke","stylers":[{"color":"#162035"}]},
  {"featureType":"road.highway","elementType":"geometry","stylers":[{"color":"#33476b"}]},
  {"featureType":"water","elementType":"geometry","stylers":[{"color":"#091526"}]},
  {"featureType":"poi.park","elementType":"geometry","stylers":[{"color":"#132a2e"}]}
]
"""

/**
 * Unified MotoTrack map view supporting 4 render modes seamlessly:
 * 1. Native OpenStreetMap (osmdroid) — default 100% free, zero API key required.
 * 2. Native GoogleMap (maps-compose) when Google mode is active and build-time MAPS_API_KEY is set.
 * 3. Google Maps JS API v3 WebView when Google mode is active and runtime API key is entered in-app.
 * 4. Interactive pan/zoom OfflineRouteCanvas when offline mode is toggled or Google API key is missing/invalid.
 */
@Composable
fun MotoMapView(
    segments: List<ColoredPolylineSegment>,
    stops: List<TransitStop>,
    startPoint: RoutePoint?,
    endPoint: RoutePoint?,
    riderMarker: RiderMarkerState?,
    cameraFollowRider: Boolean,
    focusedLocation: Pair<Double, Double>?,
    apiKeyConfig: MapApiKeyConfig,
    forceOfflineCanvas: Boolean,
    onRequestSettings: () -> Unit,
    modifier: Modifier = Modifier,
    mapProvider: MapProvider = MapProvider.OSM,
    osmDarkTiles: Boolean = true,
    basemapStyle: BasemapStyle = if (osmDarkTiles) BasemapStyle.OSM_DARK else BasemapStyle.OSM_LIGHT,
    replayProgress: Float? = null,
    topSpeedPoint: RoutePoint? = null,
    showDefaultBadge: Boolean = true,
    onToggleOsmDarkTiles: (() -> Unit)? = null
) {
    val hasBuildKey = apiKeyConfig.buildTimeKey.isNotBlank()
    val hasRuntimeKey = apiKeyConfig.runtimeKey.isNotBlank()
    var jsAuthFailed by remember(apiKeyConfig.runtimeKey) { mutableStateOf(false) }

    val renderMode = when {
        forceOfflineCanvas || basemapStyle == BasemapStyle.CANVAS -> "CANVAS"
        mapProvider == MapProvider.GOOGLE && hasBuildKey -> "NATIVE_GMAPS"
        mapProvider == MapProvider.GOOGLE && hasRuntimeKey && !jsAuthFailed -> "WEBVIEW_GMAPS"
        basemapStyle == BasemapStyle.OPENFREEMAP_LIBERTY -> "OPENFREEMAP_LIBERTY"
        basemapStyle == BasemapStyle.SATELLITE -> "OSM_SATELLITE"
        basemapStyle == BasemapStyle.OSM_LIGHT -> "OSM_LIGHT"
        else -> "OSM_DARK"
    }

    Box(modifier = modifier.background(MotoColors.Background)) {
        when (renderMode) {
            "OSM_DARK", "OSM_LIGHT", "OSM_SATELLITE" -> {
                val variant = when (renderMode) {
                    "OSM_SATELLITE" -> OsmTileVariant.SATELLITE
                    "OSM_LIGHT" -> OsmTileVariant.LIGHT
                    else -> OsmTileVariant.DARK
                }
                OsmMapLayer(
                    segments = segments,
                    stops = stops,
                    startPoint = startPoint,
                    endPoint = endPoint,
                    riderMarker = riderMarker,
                    cameraFollowRider = cameraFollowRider,
                    focusedLocation = focusedLocation,
                    tileVariant = variant,
                    replayProgress = replayProgress,
                    topSpeedPoint = topSpeedPoint,
                    modifier = Modifier.fillMaxSize()
                )
            }
            "OPENFREEMAP_LIBERTY" -> {
                OpenFreeMapLibertyLayer(
                    segments = segments,
                    stops = stops,
                    startPoint = startPoint,
                    endPoint = endPoint,
                    riderMarker = riderMarker,
                    cameraFollowRider = cameraFollowRider,
                    focusedLocation = focusedLocation,
                    topSpeedPoint = topSpeedPoint,
                    modifier = Modifier.fillMaxSize()
                )
            }
            "NATIVE_GMAPS" -> {
                NativeGoogleMapLayer(
                    segments = segments,
                    stops = stops,
                    startPoint = startPoint,
                    endPoint = endPoint,
                    riderMarker = riderMarker,
                    cameraFollowRider = cameraFollowRider,
                    focusedLocation = focusedLocation,
                    modifier = Modifier.fillMaxSize()
                )
            }
            "WEBVIEW_GMAPS" -> {
                GoogleMapsWebViewLayer(
                    apiKey = apiKeyConfig.runtimeKey,
                    segments = segments,
                    stops = stops,
                    startPoint = startPoint,
                    endPoint = endPoint,
                    riderMarker = riderMarker,
                    cameraFollowRider = cameraFollowRider,
                    focusedLocation = focusedLocation,
                    onAuthFailure = { jsAuthFailed = true },
                    modifier = Modifier.fillMaxSize()
                )
            }
            else -> {
                OfflineRouteCanvas(
                    segments = segments,
                    stops = stops,
                    startPoint = startPoint,
                    endPoint = endPoint,
                    riderMarker = riderMarker,
                    cameraFollowRider = cameraFollowRider,
                    focusedLocation = focusedLocation,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Top-left status badge (hidden on OPSI 2 RideDetailScreen where the custom top bar sits)
        if (showDefaultBadge) when {
            renderMode in listOf("OSM_DARK", "OSM_LIGHT", "OSM_SATELLITE", "OPENFREEMAP_LIBERTY") -> {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                ) {
                    Surface(
                        color = Color(0xCC0B1120),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Map,
                                contentDescription = null,
                                tint = MotoColors.Emerald,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = basemapStyle.label,
                                color = MotoColors.TextPrimary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    if (onToggleOsmDarkTiles != null && renderMode in listOf("OSM_DARK", "OSM_LIGHT")) {
                        Surface(
                            color = Color(0xCC0B1120),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.clickable(onClick = onToggleOsmDarkTiles)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = if (renderMode == "OSM_DARK") Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                                    contentDescription = "Ganti tema peta OSM",
                                    tint = if (renderMode == "OSM_DARK") MotoColors.Cyan else MotoColors.Amber,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = if (renderMode == "OSM_DARK") "Gelap" else "Terang",
                                    color = MotoColors.TextPrimary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
            renderMode == "CANVAS" && !forceOfflineCanvas && basemapStyle != BasemapStyle.CANVAS -> {
                Surface(
                    color = if (jsAuthFailed) Color(0xDD7F1D1D) else Color(0xDD131C31),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clickable(onClick = onRequestSettings)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = if (jsAuthFailed) Icons.Rounded.Warning else Icons.Rounded.Key,
                            contentDescription = null,
                            tint = if (jsAuthFailed) Color(0xFFFCA5A5) else MotoColors.PrimaryOrange,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (jsAuthFailed) "API Key bermasalah • Cek Pengaturan" else "Kanvas Offline • Atur Peta di Pengaturan",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            renderMode != "CANVAS" -> {
                Surface(
                    color = Color(0xAA0B1120),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Map,
                            contentDescription = null,
                            tint = MotoColors.Emerald,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = if (renderMode == "NATIVE_GMAPS") "Google Maps SDK" else "Google Maps Live",
                            color = MotoColors.TextPrimary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NativeGoogleMapLayer(
    segments: List<ColoredPolylineSegment>,
    stops: List<TransitStop>,
    startPoint: RoutePoint?,
    endPoint: RoutePoint?,
    riderMarker: RiderMarkerState?,
    cameraFollowRider: Boolean,
    focusedLocation: Pair<Double, Double>?,
    modifier: Modifier = Modifier
) {
    val defaultLatLng = startPoint?.let { LatLng(it.latitude, it.longitude) }
        ?: riderMarker?.let { LatLng(it.latitude, it.longitude) }
        ?: LatLng(-6.8902, 107.6132)

    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(defaultLatLng, 14f)
    }

    val allPointsCount = segments.sumOf { it.points.size }
    LaunchedEffect(allPointsCount > 1, startPoint?.timestampMillis, endPoint?.timestampMillis) {
        val pts = segments.flatMap { it.points }
        if (pts.size >= 2 && !cameraFollowRider && focusedLocation == null) {
            val builder = LatLngBounds.Builder()
            pts.forEach { builder.include(LatLng(it.latitude, it.longitude)) }
            try {
                cameraPositionState.animate(CameraUpdateFactory.newLatLngBounds(builder.build(), 100), 500)
            } catch (_: Exception) {
                cameraPositionState.move(CameraUpdateFactory.newLatLngZoom(LatLng(pts.first().latitude, pts.first().longitude), 14f))
            }
        }
    }

    LaunchedEffect(riderMarker?.latitude, riderMarker?.longitude, cameraFollowRider) {
        if (cameraFollowRider && riderMarker != null) {
            cameraPositionState.move(
                CameraUpdateFactory.newLatLngZoom(
                    LatLng(riderMarker.latitude, riderMarker.longitude),
                    cameraPositionState.position.zoom.coerceAtLeast(15.2f)
                )
            )
        }
    }

    LaunchedEffect(focusedLocation) {
        if (focusedLocation != null) {
            cameraPositionState.animate(
                CameraUpdateFactory.newLatLngZoom(LatLng(focusedLocation.first, focusedLocation.second), 16.5f),
                450
            )
        }
    }

    val mapProperties = remember {
        MapProperties(
            mapStyleOptions = MapStyleOptions(DARK_MAP_STYLE_JSON)
        )
    }
    val uiSettings = remember {
        MapUiSettings(
            zoomControlsEnabled = false,
            compassEnabled = true,
            myLocationButtonEnabled = false
        )
    }

    GoogleMap(
        modifier = modifier,
        cameraPositionState = cameraPositionState,
        properties = mapProperties,
        uiSettings = uiSettings
    ) {
        // Dark casing underneath for crisp contrast
        segments.forEach { seg ->
            if (seg.points.size >= 2) {
                val latLngs = seg.points.map { LatLng(it.latitude, it.longitude) }
                Polyline(points = latLngs, color = Color(0xAA020617), width = 18f, zIndex = 1f)
                Polyline(points = latLngs, color = Color(seg.colorHex), width = 11f, zIndex = 2f)
            }
        }

        if (startPoint != null) {
            Marker(
                state = MarkerState(LatLng(startPoint.latitude, startPoint.longitude)),
                title = "Mulai",
                icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN)
            )
        }

        if (endPoint != null && (startPoint == null || endPoint.timestampMillis != startPoint.timestampMillis)) {
            Marker(
                state = MarkerState(LatLng(endPoint.latitude, endPoint.longitude)),
                title = "Selesai",
                icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED)
            )
        }

        stops.forEach { stop ->
            Marker(
                state = MarkerState(LatLng(stop.latitude, stop.longitude)),
                title = "#${stop.sequenceNumber} ${stop.label}",
                snippet = "Transit • ${stop.durationSeconds / 60}m ${stop.durationSeconds % 60}d",
                icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE)
            )
        }

        if (riderMarker != null) {
            Marker(
                state = MarkerState(LatLng(riderMarker.latitude, riderMarker.longitude)),
                title = "Motor (${riderMarker.speedKmh.toInt()} km/j)",
                rotation = riderMarker.bearing,
                flat = true,
                icon = BitmapDescriptorFactory.defaultMarker(
                    if (riderMarker.isStopped) BitmapDescriptorFactory.HUE_YELLOW
                    else BitmapDescriptorFactory.HUE_AZURE
                ),
                zIndex = 10f
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun GoogleMapsWebViewLayer(
    apiKey: String,
    segments: List<ColoredPolylineSegment>,
    stops: List<TransitStop>,
    startPoint: RoutePoint?,
    endPoint: RoutePoint?,
    riderMarker: RiderMarkerState?,
    cameraFollowRider: Boolean,
    focusedLocation: Pair<Double, Double>?,
    onAuthFailure: () -> Unit,
    modifier: Modifier = Modifier
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageReady by remember(apiKey) { mutableStateOf(false) }

    val mapDataJson = remember(segments, stops, startPoint, endPoint) {
        buildMapPayloadJson(segments, stops, startPoint, endPoint)
    }

    val riderJson = remember(riderMarker, cameraFollowRider) {
        if (riderMarker == null) "null"
        else JSONObject().apply {
            put("lat", riderMarker.latitude)
            put("lng", riderMarker.longitude)
            put("bearing", riderMarker.bearing.toDouble())
            put("speed", riderMarker.speedKmh.toDouble())
            put("stopped", riderMarker.isStopped)
            put("follow", cameraFollowRider)
        }.toString()
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                setBackgroundColor(android.graphics.Color.parseColor("#0B1120"))
                webChromeClient = WebChromeClient()
                addJavascriptInterface(object {
                    @JavascriptInterface
                    fun onAuthError() {
                        post { onAuthFailure() }
                    }

                    @JavascriptInterface
                    fun onMapReady() {
                        post { pageReady = true }
                    }
                }, "MotoBridge")
                webViewClient = object : WebViewClient() {}
                loadDataWithBaseURL(
                    "https://mototrack.local/",
                    buildGoogleMapsHtml(apiKey),
                    "text/html",
                    "UTF-8",
                    null
                )
                webViewRef = this
            }
        }
    )

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    LaunchedEffect(pageReady, mapDataJson) {
        if (pageReady) {
            webViewRef?.evaluateJavascript("window.updateMapData && window.updateMapData($mapDataJson);", null)
        }
    }

    LaunchedEffect(pageReady, riderJson) {
        if (pageReady) {
            webViewRef?.evaluateJavascript("window.updateRider && window.updateRider($riderJson);", null)
        }
    }

    LaunchedEffect(pageReady, focusedLocation) {
        if (pageReady && focusedLocation != null) {
            webViewRef?.evaluateJavascript(
                "window.focusPoint && window.focusPoint(${focusedLocation.first}, ${focusedLocation.second});",
                null
            )
        }
    }
}

private fun buildMapPayloadJson(
    segments: List<ColoredPolylineSegment>,
    stops: List<TransitStop>,
    startPoint: RoutePoint?,
    endPoint: RoutePoint?
): String {
    val root = JSONObject()
    val segArr = JSONArray()
    segments.forEach { seg ->
        if (seg.points.size >= 2) {
            val sObj = JSONObject()
            val colorHex = String.format("#%06X", (0xFFFFFF and seg.colorHex.toInt()))
            sObj.put("color", colorHex)
            val ptsArr = JSONArray()
            seg.points.forEach { pt ->
                ptsArr.put(JSONObject().put("lat", pt.latitude).put("lng", pt.longitude))
            }
            sObj.put("points", ptsArr)
            segArr.put(sObj)
        }
    }
    root.put("segments", segArr)

    val stopsArr = JSONArray()
    stops.forEach { st ->
        stopsArr.put(
            JSONObject()
                .put("seq", st.sequenceNumber)
                .put("lat", st.latitude)
                .put("lng", st.longitude)
                .put("label", st.label)
                .put("dur", "${st.durationSeconds / 60}m ${st.durationSeconds % 60}d")
        )
    }
    root.put("stops", stopsArr)

    if (startPoint != null) {
        root.put("start", JSONObject().put("lat", startPoint.latitude).put("lng", startPoint.longitude))
    }
    if (endPoint != null) {
        root.put("end", JSONObject().put("lat", endPoint.latitude).put("lng", endPoint.longitude))
    }
    return root.toString()
}

private fun buildGoogleMapsHtml(apiKey: String): String {
    val safeKey = apiKey.replace("\"", "").replace("'", "").trim()
    return """
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1.0,user-scalable=no"/>
<style>
  html, body, #map { margin:0; padding:0; width:100%; height:100%; background:#0B1120; }
</style>
<script>
  var map, polylines = [], markers = [], riderMarker = null, hasFitted = false;
  window.gm_authFailure = function() {
    if (window.MotoBridge) window.MotoBridge.onAuthError();
  };
  function initMap() {
    var darkStyle = [
      {elementType:"geometry", stylers:[{color:"#121a2b"}]},
      {elementType:"labels.text.stroke", stylers:[{color:"#0b1120"}]},
      {elementType:"labels.text.fill", stylers:[{color:"#8b9bb8"}]},
      {featureType:"road", elementType:"geometry", stylers:[{color:"#24324d"}]},
      {featureType:"road.highway", elementType:"geometry", stylers:[{color:"#33476b"}]},
      {featureType:"water", elementType:"geometry", stylers:[{color:"#091526"}]}
    ];
    map = new google.maps.Map(document.getElementById("map"), {
      center: { lat: -6.8902, lng: 107.6132 },
      zoom: 13,
      styles: darkStyle,
      disableDefaultUI: true,
      gestureHandling: "greedy"
    });
    if (window.MotoBridge) window.MotoBridge.onMapReady();
  }
  window.updateMapData = function(data) {
    if (!map || !data) return;
    polylines.forEach(function(p){ p.setMap(null); }); polylines = [];
    markers.forEach(function(m){ m.setMap(null); }); markers = [];
    var bounds = new google.maps.LatLngBounds();
    var hasPts = false;
    (data.segments || []).forEach(function(seg) {
      var casing = new google.maps.Polyline({
        path: seg.points, strokeColor: "#020617", strokeOpacity: 0.75, strokeWeight: 8, map: map, zIndex: 1
      });
      var line = new google.maps.Polyline({
        path: seg.points, strokeColor: seg.color, strokeOpacity: 1.0, strokeWeight: 5, map: map, zIndex: 2
      });
      polylines.push(casing, line);
      seg.points.forEach(function(pt){ bounds.extend(pt); hasPts = true; });
    });
    if (data.start) {
      markers.push(new google.maps.Marker({
        position: data.start, map: map, title: "Mulai",
        icon: { path: google.maps.SymbolPath.CIRCLE, scale: 7, fillColor: "#10B981", fillOpacity: 1, strokeColor: "#fff", strokeWeight: 2 }
      }));
    }
    if (data.end) {
      markers.push(new google.maps.Marker({
        position: data.end, map: map, title: "Selesai",
        icon: { path: google.maps.SymbolPath.CIRCLE, scale: 7, fillColor: "#EF4444", fillOpacity: 1, strokeColor: "#fff", strokeWeight: 2 }
      }));
    }
    (data.stops || []).forEach(function(st) {
      markers.push(new google.maps.Marker({
        position: { lat: st.lat, lng: st.lng }, map: map,
        label: { text: String(st.seq), color: "#fff", fontSize: "11px", fontWeight: "bold" },
        title: st.label + " (" + st.dur + ")",
        icon: { path: google.maps.SymbolPath.CIRCLE, scale: 12, fillColor: "#F97316", fillOpacity: 1, strokeColor: "#0B1120", strokeWeight: 2 }
      }));
    });
    if (hasPts && !hasFitted) {
      hasFitted = true;
      map.fitBounds(bounds, 48);
    }
  };
  window.updateRider = function(r) {
    if (!map) return;
    if (!r) { if (riderMarker) { riderMarker.setMap(null); riderMarker = null; } return; }
    var pos = { lat: r.lat, lng: r.lng };
    var icon = {
      path: google.maps.SymbolPath.FORWARD_CLOSED_ARROW,
      scale: 6.5,
      rotation: r.bearing || 0,
      fillColor: r.stopped ? "#F59E0B" : "#38BDF8",
      fillOpacity: 1,
      strokeColor: "#0B1120",
      strokeWeight: 2
    };
    if (!riderMarker) {
      riderMarker = new google.maps.Marker({ position: pos, map: map, icon: icon, zIndex: 99 });
    } else {
      riderMarker.setPosition(pos);
      riderMarker.setIcon(icon);
    }
    if (r.follow) map.panTo(pos);
  };
  window.focusPoint = function(lat, lng) {
    if (!map) return;
    map.panTo({ lat: lat, lng: lng });
    map.setZoom(16);
  };
</script>
</head>
<body>
<div id="map"></div>
<script async defer src="https://maps.googleapis.com/maps/api/js?key=$safeKey&callback=initMap" onerror="window.gm_authFailure()"></script>
</body>
</html>
    """.trimIndent()
}

/**
 * Interactive high-contrast Compose Canvas route map used before an API key is entered,
 * when offline, or when user toggles "Kanvas Offline". Supports pinch-to-zoom, pan,
 * asphalt casing, multi-color speed/time zones, numbered transit pins, and rotated rider arrow.
 */
@Composable
fun OfflineRouteCanvas(
    segments: List<ColoredPolylineSegment>,
    stops: List<TransitStop>,
    startPoint: RoutePoint?,
    endPoint: RoutePoint?,
    riderMarker: RiderMarkerState?,
    cameraFollowRider: Boolean,
    focusedLocation: Pair<Double, Double>?,
    modifier: Modifier = Modifier
) {
    var userScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    val allCoords = remember(segments, stops, startPoint, endPoint, riderMarker) {
        buildList {
            segments.forEach { seg -> seg.points.forEach { add(it.latitude to it.longitude) } }
            stops.forEach { add(it.latitude to it.longitude) }
            startPoint?.let { add(it.latitude to it.longitude) }
            endPoint?.let { add(it.latitude to it.longitude) }
            if (isEmpty() && riderMarker != null) add(riderMarker.latitude to riderMarker.longitude)
        }
    }

    LaunchedEffect(focusedLocation) {
        if (focusedLocation != null) {
            userScale = 2.0f
            panOffset = Offset.Zero
        }
    }

    Box(
        modifier = modifier
            .background(Color(0xFF0A1224))
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    userScale = (userScale * zoom).coerceIn(0.75f, 6.0f)
                    panOffset = Offset(panOffset.x + pan.x, panOffset.y + pan.y)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Subtle tactical radar grid
            val gridStep = 48.dp.toPx()
            val gridColor = Color(0xFF17233B)
            var gx = 0f
            while (gx < w) {
                drawLine(gridColor, Offset(gx, 0f), Offset(gx, h), strokeWidth = 1f)
                gx += gridStep
            }
            var gy = 0f
            while (gy < h) {
                drawLine(gridColor, Offset(0f, gy), Offset(w, gy), strokeWidth = 1f)
                gy += gridStep
            }

            if (allCoords.isEmpty()) {
                // Idle centered crosshair
                val c = Offset(w / 2f, h / 2f)
                drawCircle(Color(0x22F97316), radius = 46f, center = c)
                drawCircle(MotoColors.PrimaryOrange, radius = 8f, center = c)
                return@Canvas
            }

            val minLat = allCoords.minOf { it.first }
            val maxLat = allCoords.maxOf { it.first }
            val minLon = allCoords.minOf { it.second }
            val maxLon = allCoords.maxOf { it.second }
            val midLat = (minLat + maxLat) / 2.0
            val cosLat = cos(Math.toRadians(midLat)).coerceAtLeast(0.1)

            val spanLon = ((maxLon - minLon) * cosLat).coerceAtLeast(0.004)
            val spanLat = (maxLat - minLat).coerceAtLeast(0.004)
            val pad = 54.dp.toPx()
            val drawW = (w - pad * 2f).coerceAtLeast(40f)
            val drawH = (h - pad * 2f).coerceAtLeast(40f)
            val baseScale = minOf(drawW / spanLon.toFloat(), drawH / spanLat.toFloat())
            val finalScale = baseScale * userScale

            val centerLat = if (cameraFollowRider && riderMarker != null) riderMarker.latitude else midLat
            val centerLon = if (cameraFollowRider && riderMarker != null) riderMarker.longitude else (minLon + maxLon) / 2.0
            val activePan = if (cameraFollowRider && riderMarker != null) Offset.Zero else panOffset

            fun toScreen(lat: Double, lon: Double): Offset {
                val dx = ((lon - centerLon) * cosLat).toFloat() * finalScale
                val dy = ((centerLat - lat)).toFloat() * finalScale
                return Offset(w / 2f + dx + activePan.x, h / 2f + dy + activePan.y)
            }

            // Road casing pass (dark asphalt shadow)
            segments.forEach { seg ->
                if (seg.points.size >= 2) {
                    val path = Path()
                    val first = toScreen(seg.points.first().latitude, seg.points.first().longitude)
                    path.moveTo(first.x, first.y)
                    for (i in 1 until seg.points.size) {
                        val pt = toScreen(seg.points[i].latitude, seg.points[i].longitude)
                        path.lineTo(pt.x, pt.y)
                    }
                    drawPath(
                        path = path,
                        color = Color(0xFF020617),
                        style = Stroke(width = 14.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            }

            // Colored zone polyline pass
            segments.forEach { seg ->
                if (seg.points.size >= 2) {
                    val path = Path()
                    val first = toScreen(seg.points.first().latitude, seg.points.first().longitude)
                    path.moveTo(first.x, first.y)
                    for (i in 1 until seg.points.size) {
                        val pt = toScreen(seg.points[i].latitude, seg.points[i].longitude)
                        path.lineTo(pt.x, pt.y)
                    }
                    drawPath(
                        path = path,
                        color = Color(seg.colorHex),
                        style = Stroke(width = 6.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    // Subtle center dashed highlight for road feel
                    drawPath(
                        path = path,
                        color = Color(0x33FFFFFF),
                        style = Stroke(
                            width = 1.2.dp.toPx(),
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 16f))
                        )
                    )
                }
            }

            // Start & End markers
            startPoint?.let {
                val p = toScreen(it.latitude, it.longitude)
                drawCircle(Color(0xFF0B1120), radius = 10.dp.toPx(), center = p)
                drawCircle(MotoColors.Emerald, radius = 7.dp.toPx(), center = p)
            }
            endPoint?.let {
                if (startPoint == null || it.timestampMillis != startPoint.timestampMillis) {
                    val p = toScreen(it.latitude, it.longitude)
                    drawCircle(Color(0xFF0B1120), radius = 10.dp.toPx(), center = p)
                    drawCircle(MotoColors.Red, radius = 7.dp.toPx(), center = p)
                }
            }

            // Transit stop numbered badges
            val labelPaint = android.graphics.Paint().apply {
                color = android.graphics.Color.WHITE
                textSize = 11.sp.toPx()
                textAlign = android.graphics.Paint.Align.CENTER
                isFakeBoldText = true
                isAntiAlias = true
            }
            stops.forEach { stop ->
                val p = toScreen(stop.latitude, stop.longitude)
                drawCircle(Color(0x55F97316), radius = 16.dp.toPx(), center = p)
                drawCircle(Color(0xFF0B1120), radius = 11.5.dp.toPx(), center = p)
                drawCircle(MotoColors.PrimaryOrange, radius = 9.5.dp.toPx(), center = p)
                drawContext.canvas.nativeCanvas.drawText(
                    stop.sequenceNumber.toString(),
                    p.x,
                    p.y + 4.dp.toPx(),
                    labelPaint
                )
            }

            // Animated motorcycle directional arrow
            riderMarker?.let { rm ->
                val p = toScreen(rm.latitude, rm.longitude)
                val pulseColor = if (rm.isStopped) Color(0x55F59E0B) else Color(0x4438BDF8)
                val bodyColor = if (rm.isStopped) MotoColors.Amber else Color(0xFF38BDF8)
                drawCircle(pulseColor, radius = 22.dp.toPx(), center = p)
                rotate(degrees = rm.bearing, pivot = p) {
                    val r = 12.dp.toPx()
                    val arrow = Path().apply {
                        moveTo(p.x, p.y - r * 1.15f)
                        lineTo(p.x + r * 0.85f, p.y + r * 0.9f)
                        lineTo(p.x, p.y + r * 0.4f)
                        lineTo(p.x - r * 0.85f, p.y + r * 0.9f)
                        close()
                    }
                    drawPath(arrow, color = Color(0xFF0B1120), style = Stroke(width = 4.dp.toPx(), join = StrokeJoin.Round))
                    drawPath(arrow, color = bodyColor)
                }
            }
        }

        // Recenter button when user zoomed/panned
        if (userScale != 1f || panOffset != Offset.Zero) {
            Surface(
                color = Color(0xCC131C31),
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .size(36.dp)
            ) {
                IconButton(onClick = { userScale = 1f; panOffset = Offset.Zero }) {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = "Reset posisi peta",
                        tint = MotoColors.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
