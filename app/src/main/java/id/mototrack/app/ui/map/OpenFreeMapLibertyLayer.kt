package id.mototrack.app.ui.map

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import id.mototrack.app.domain.analysis.ColoredPolylineSegment
import id.mototrack.app.domain.model.RoutePoint
import id.mototrack.app.domain.model.TransitStop
import org.json.JSONArray
import org.json.JSONObject

/**
 * Hardware-accelerated WebView rendering OpenFreeMap Liberty vector basemap
 * (https://tiles.openfreemap.org/styles/liberty) via MapLibre GL JS v4.7.1.
 * 100% free, zero API key required.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun OpenFreeMapLibertyLayer(
    segments: List<ColoredPolylineSegment>,
    stops: List<TransitStop>,
    startPoint: RoutePoint?,
    endPoint: RoutePoint?,
    riderMarker: RiderMarkerState?,
    cameraFollowRider: Boolean,
    focusedLocation: Pair<Double, Double>?,
    topSpeedPoint: RoutePoint? = null,
    modifier: Modifier = Modifier
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageReady by remember { mutableStateOf(false) }

    val routePayloadJson = remember(segments, stops, startPoint, endPoint, topSpeedPoint) {
        buildLibertyPayloadJson(segments, stops, startPoint, endPoint, topSpeedPoint)
    }

    val riderJson = remember(riderMarker, cameraFollowRider) {
        if (riderMarker == null) "null"
        else JSONObject().apply {
            put("lat", riderMarker.latitude)
            put("lng", riderMarker.longitude)
            put("bearing", riderMarker.bearing.toDouble())
            put("stopped", riderMarker.isStopped)
            put("follow", cameraFollowRider)
        }.toString()
    }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.allowFileAccess = false
                    setBackgroundColor(android.graphics.Color.parseColor("#0B1120"))
                    webChromeClient = WebChromeClient()
                    addJavascriptInterface(object {
                        @JavascriptInterface
                        fun onMapReady() {
                            post { pageReady = true }
                        }
                    }, "LibertyBridge")
                    webViewClient = object : WebViewClient() {}
                    loadDataWithBaseURL(
                        "https://tiles.openfreemap.org/",
                        buildLibertyHtml(),
                        "text/html",
                        "UTF-8",
                        null
                    )
                    webViewRef = this
                }
            }
        )

        Surface(
            color = Color(0x990B1120),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 8.dp, top = 56.dp)
        ) {
            Text(
                text = "OpenFreeMap Liberty • © OSM",
                color = Color(0xCCCBD5E1),
                fontSize = 8.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    LaunchedEffect(pageReady, routePayloadJson) {
        if (pageReady) {
            webViewRef?.evaluateJavascript("window.updateRouteData && window.updateRouteData($routePayloadJson);", null)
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

private fun buildLibertyPayloadJson(
    segments: List<ColoredPolylineSegment>,
    stops: List<TransitStop>,
    startPoint: RoutePoint?,
    endPoint: RoutePoint?,
    topSpeedPoint: RoutePoint?
): String {
    val root = JSONObject()
    val features = JSONArray()
    segments.forEach { seg ->
        if (seg.points.size >= 2) {
            val coords = JSONArray()
            seg.points.forEach { pt ->
                coords.put(JSONArray().put(pt.longitude).put(pt.latitude))
            }
            val colorHex = String.format("#%06X", (0xFFFFFF and seg.colorHex.toInt()))
            features.put(
                JSONObject()
                    .put("type", "Feature")
                    .put("properties", JSONObject().put("color", colorHex))
                    .put("geometry", JSONObject().put("type", "LineString").put("coordinates", coords))
            )
        }
    }
    root.put("geojson", JSONObject().put("type", "FeatureCollection").put("features", features))

    val stopsArr = JSONArray()
    stops.forEach { st ->
        stopsArr.put(
            JSONObject()
                .put("seq", st.sequenceNumber)
                .put("lat", st.latitude)
                .put("lng", st.longitude)
                .put("label", st.label)
        )
    }
    root.put("stops", stopsArr)
    startPoint?.let {
        root.put("start", JSONObject().put("lat", it.latitude).put("lng", it.longitude))
    }
    endPoint?.let {
        root.put("end", JSONObject().put("lat", it.latitude).put("lng", it.longitude))
    }
    topSpeedPoint?.let {
        root.put("topSpeed", JSONObject().put("lat", it.latitude).put("lng", it.longitude).put("spd", it.speedKmh.toInt()))
    }
    return root.toString()
}

private fun buildLibertyHtml(): String = """
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1.0,user-scalable=no"/>
<link href="https://unpkg.com/maplibre-gl@4.7.1/dist/maplibre-gl.css" rel="stylesheet" />
<script src="https://unpkg.com/maplibre-gl@4.7.1/dist/maplibre-gl.js"></script>
<style>
  html, body, #map { margin:0; padding:0; width:100%; height:100%; background:#0B1120; overflow:hidden; }
  .pin { width:24px; height:24px; border-radius:50%; display:flex; align-items:center; justify-content:center;
         color:#fff; font:700 11px sans-serif; border:2px solid #0B1120; box-shadow:0 2px 6px rgba(0,0,0,.45); }
  .rider { width:26px; height:26px; transform-origin:center center; }
</style>
</head>
<body>
<div id="map"></div>
<script>
  var map, markers = [], riderMarker = null, riderEl = null, hasFitted = false;
  function bootMap() {
    if (typeof maplibregl === 'undefined') {
      var s = document.createElement('script');
      s.src = 'https://cdn.jsdelivr.net/npm/maplibre-gl@4.7.1/dist/maplibre-gl.js';
      s.onload = bootMap;
      document.head.appendChild(s);
      return;
    }
    map = new maplibregl.Map({
      container: 'map',
      style: 'https://tiles.openfreemap.org/styles/liberty',
      center: [107.6132, -6.8902],
      zoom: 13.5,
      attributionControl: false
    });
    map.on('load', function() {
      map.addSource('moto-route', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
      map.addLayer({
        id: 'moto-route-casing', type: 'line', source: 'moto-route',
        layout: { 'line-cap': 'round', 'line-join': 'round' },
        paint: { 'line-color': 'rgba(2,6,23,0.75)', 'line-width': 9 }
      });
      map.addLayer({
        id: 'moto-route-color', type: 'line', source: 'moto-route',
        layout: { 'line-cap': 'round', 'line-join': 'round' },
        paint: { 'line-color': ['get', 'color'], 'line-width': 5 }
      });
      if (window.LibertyBridge) window.LibertyBridge.onMapReady();
    });
  }
  bootMap();

  function makePin(bg, text) {
    var el = document.createElement('div');
    el.className = 'pin';
    el.style.background = bg;
    el.textContent = text;
    return el;
  }

  window.updateRouteData = function(data) {
    if (!map || !map.getSource('moto-route') || !data) return;
    map.getSource('moto-route').setData(data.geojson);
    markers.forEach(function(m) { m.remove(); }); markers = [];
    if (data.start) {
      markers.push(new maplibregl.Marker({ element: makePin('#10B981', 'S') })
        .setLngLat([data.start.lng, data.start.lat]).addTo(map));
    }
    if (data.end) {
      markers.push(new maplibregl.Marker({ element: makePin('#EF4444', 'F') })
        .setLngLat([data.end.lng, data.end.lat]).addTo(map));
    }
    if (data.topSpeed) {
      markers.push(new maplibregl.Marker({ element: makePin('#8B5CF6', '⚡') })
        .setLngLat([data.topSpeed.lng, data.topSpeed.lat]).addTo(map));
    }
    (data.stops || []).forEach(function(st) {
      markers.push(new maplibregl.Marker({ element: makePin('#F97316', String(st.seq)) })
        .setLngLat([st.lng, st.lat]).addTo(map));
    });
    var feats = data.geojson.features || [];
    if (!hasFitted && feats.length > 0) {
      var bounds = new maplibregl.LngLatBounds();
      feats.forEach(function(f) {
        (f.geometry.coordinates || []).forEach(function(c) { bounds.extend(c); });
      });
      hasFitted = true;
      map.fitBounds(bounds, { padding: 64, duration: 400 });
    }
  };

  window.updateRider = function(r) {
    if (!map) return;
    if (!r) { if (riderMarker) { riderMarker.remove(); riderMarker = null; } return; }
    if (!riderEl) {
      riderEl = document.createElement('div');
      riderEl.className = 'rider';
      riderEl.innerHTML = '<svg viewBox="0 0 28 28" width="26" height="26"><circle cx="14" cy="14" r="12" fill="rgba(56,189,248,0.28)"/><path d="M14 3 L22 22 L14 17 L6 22 Z" fill="#38BDF8" stroke="#0B1120" stroke-width="2" stroke-linejoin="round"/></svg>';
      riderMarker = new maplibregl.Marker({ element: riderEl, rotationAlignment: 'map' })
        .setLngLat([r.lng, r.lat]).addTo(map);
    } else {
      riderMarker.setLngLat([r.lng, r.lat]);
    }
    riderEl.style.transform = 'rotate(' + (r.bearing || 0) + 'deg)';
    var pathEl = riderEl.querySelector('path');
    if (pathEl) pathEl.setAttribute('fill', r.stopped ? '#F59E0B' : '#38BDF8');
    if (r.follow) map.easeTo({ center: [r.lng, r.lat], duration: 180 });
  };

  window.focusPoint = function(lat, lng) {
    if (!map) return;
    map.flyTo({ center: [lng, lat], zoom: 16.2, duration: 450 });
  };
</script>
</body>
</html>
""".trimIndent()
