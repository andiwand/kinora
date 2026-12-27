package at.stefl.kinora.ui

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.view.Gravity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import at.stefl.kinora.BuildConfig
import at.stefl.kinora.shared.palette
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.LatLng as GoogleLatLng
import com.google.android.gms.maps.model.LatLngBounds as GoogleBounds
import com.google.maps.android.compose.Circle
import com.google.maps.android.compose.ComposeMapColorScheme
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory as LibreCamera
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

private const val FOLLOW_ZOOM = 15.8f
private const val STYLE = "https://tiles.openfreemap.org/styles/positron"

/** What a map is for. It decides which fingers belong to it. */
enum class MapUse {
    /** A picture on a page that scrolls. It takes no finger: two that both want them do neither. */
    STILL,
    /** A page of its own, to move and to zoom. */
    FREE,
    /**
     * It moves along with the last point. Two fingers zoom, and one turns the live pages below it.
     */
    FOLLOW,
}

/**
 * The route on a map: Google's when the app was built with a key, else OpenFreeMap in the colours
 * of the shore. Until a map is there, or without one, just the route. [bottom] stays free for a
 * card. The points are latitude and longitude. Another [again] shows the whole route once more.
 */
@Composable
fun RouteMap(
    track: List<Pair<Double, Double>>,
    online: Boolean,
    modifier: Modifier,
    bottom: Int,
    use: MapUse,
    again: Int = 0,
) {
    when {
        track.size < 2 -> Unit
        !online -> PlainRoute(track, modifier, bottom, use == MapUse.FREE, again)
        BuildConfig.GOOGLE_MAPS -> GoogleRoute(track, modifier, bottom, use, again)
        else -> LibreRoute(track, modifier, bottom, use, again)
    }
}

@Composable
private fun PlainRoute(
    track: List<Pair<Double, Double>>,
    modifier: Modifier,
    bottom: Int,
    free: Boolean = false,
    again: Int = 0,
) {
    val p = palette
    var zoom by remember(again) { mutableFloatStateOf(1f) }
    var moved by remember(again) { mutableStateOf(Offset.Zero) }
    val fingers =
        if (!free) Modifier
        else
            Modifier.pointerInput(again) {
                detectTransformGestures { center, pan, by, _ ->
                    val next = (zoom * by).coerceIn(1f, 20f)
                    // What is between the fingers stays there.
                    moved = center + pan - (center - moved) * (next / zoom)
                    zoom = next
                }
            }
    Canvas(modifier.background(p.pale).clipToBounds().then(fingers)) {
        val shrink = cos(Math.toRadians(track.first().first))
        val xs = track.map { it.second * shrink }
        val ys = track.map { -it.first }
        val west = xs.min()
        val north = ys.min()
        val wide = xs.max() - west
        val high = ys.max() - north
        val edge = 48.dp.toPx()
        val room = size.height - bottom.dp.toPx() - edge
        val scale = min((size.width - 2 * edge) / max(1e-9, wide), (room - edge) / max(1e-9, high))
        val left = (size.width - wide * scale) / 2
        val top = edge + (room - edge - high * scale) / 2
        val points =
            track.indices.map {
                Offset(
                    (left + (xs[it] - west) * scale).toFloat(),
                    (top + (ys[it] - north) * scale).toFloat(),
                ) * zoom + moved
            }
        val path = smooth(points)
        drawPath(
            path,
            p.card,
            style = Stroke(13.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path,
            p.lake,
            style = Stroke(6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawCircle(p.card, 11.dp.toPx(), points.last())
        drawCircle(p.sun, 7.5.dp.toPx(), points.last())
    }
}

@Composable
private fun GoogleRoute(
    track: List<Pair<Double, Double>>,
    modifier: Modifier,
    bottom: Int,
    use: MapUse,
    again: Int,
) {
    val points = remember(track) { track.map { GoogleLatLng(it.first, it.second) } }
    val camera = rememberCameraPositionState()
    val edge = with(LocalDensity.current) { 48.dp.roundToPx() }
    var loaded by remember { mutableStateOf(false) }
    val p = palette
    GoogleMap(
        modifier,
        cameraPositionState = camera,
        uiSettings =
            MapUiSettings(
                zoomControlsEnabled = false,
                mapToolbarEnabled = false,
                scrollGesturesEnabled = use == MapUse.FREE,
                scrollGesturesEnabledDuringRotateOrZoom = use == MapUse.FREE,
                zoomGesturesEnabled = use != MapUse.STILL,
                rotationGesturesEnabled = false,
                tiltGesturesEnabled = false,
            ),
        mapColorScheme = if (p.dark) ComposeMapColorScheme.DARK else ComposeMapColorScheme.LIGHT,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = bottom.dp),
        onMapLoaded = { loaded = true },
    ) {
        Polyline(points, color = Color.White, width = 26f)
        Polyline(points, color = p.lake, width = 13f)
        Circle(points.last(), fillColor = p.sun, strokeColor = Color.White, radius = 7.0)
    }
    var near by remember { mutableStateOf(false) }
    LaunchedEffect(loaded, again, if (use == MapUse.FOLLOW) points else null) {
        if (!loaded) return@LaunchedEffect
        if (use == MapUse.FOLLOW) {
            // After the first time the zoom is the one of the user.
            camera.animate(
                if (near) CameraUpdateFactory.newLatLng(points.last())
                else CameraUpdateFactory.newLatLngZoom(points.last(), FOLLOW_ZOOM)
            )
            near = true
            return@LaunchedEffect
        }
        val bounds = GoogleBounds.builder().apply { points.forEach(::include) }.build()
        camera.move(CameraUpdateFactory.newLatLngBounds(bounds, edge))
    }
}

// The listener only looks on and takes no touch, so clicks go their usual way.
@SuppressLint("ClickableViewAccessibility")
@Composable
private fun LibreRoute(
    track: List<Pair<Double, Double>>,
    modifier: Modifier,
    bottom: Int,
    use: MapUse,
    again: Int,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val p = palette
    // Before anything else of the library.
    remember { MapLibre.getInstance(context) }
    // The map itself stays while the route grows.
    var map by remember(p) { mutableStateOf<MapLibreMap?>(null) }
    val way = remember(p) { GeoJsonSource("route") }
    val here = remember(p) { GeoJsonSource("here") }
    val edge = with(density) { 48.dp.roundToPx() }
    val under = with(density) { bottom.dp.roundToPx() }
    val view =
        remember(p) {
            MapView(context).apply {
                onCreate(null)
                // Two fingers are for the map, and the page around it must not take one of them.
                if (use == MapUse.FOLLOW)
                    setOnTouchListener { view, event ->
                        if (event.pointerCount > 1)
                            view.parent.requestDisallowInterceptTouchEvent(true)
                        false
                    }
                getMapAsync { new ->
                    new.uiSettings.isLogoEnabled = false
                    // At the top of a workout are the buttons, so there it stands above the card.
                    if (use == MapUse.FOLLOW) {
                        new.uiSettings.attributionGravity = Gravity.TOP or Gravity.END
                        new.uiSettings.setAttributionMargins(0, edge / 3, edge / 3, 0)
                    } else {
                        new.uiSettings.attributionGravity = Gravity.BOTTOM or Gravity.END
                        new.uiSettings.setAttributionMargins(0, 0, edge / 3, under)
                    }
                    new.uiSettings.isRotateGesturesEnabled = false
                    new.uiSettings.isTiltGesturesEnabled = false
                    new.uiSettings.isScrollGesturesEnabled = use == MapUse.FREE
                    new.uiSettings.isZoomGesturesEnabled = use != MapUse.STILL
                    new.uiSettings.isDoubleTapGesturesEnabled = use == MapUse.FREE
                    new.uiSettings.isQuickZoomGesturesEnabled = use == MapUse.FREE
                    new.setStyle(Style.Builder().fromUri(STYLE)) { style ->
                        paint(style, p)
                        style.addSource(way)
                        style.addSource(here)
                        val rim = if (p.dark) p.background else Color.White
                        style.addLayer(line("edge", rim, 10f))
                        style.addLayer(line("way", p.lake, 5f))
                        style.addLayer(
                            CircleLayer("spot", "here")
                                .withProperties(
                                    PropertyFactory.circleRadius(6.5f),
                                    PropertyFactory.circleColor(p.sun.toArgb()),
                                    PropertyFactory.circleStrokeColor(Color.White.toArgb()),
                                    PropertyFactory.circleStrokeWidth(3f),
                                )
                        )
                        map = new
                    }
                }
            }
        }
    var near by remember(p) { mutableStateOf(false) }
    LaunchedEffect(map, track, again) {
        val shown = map ?: return@LaunchedEffect
        way.setGeoJson(LineString.fromLngLats(track.map { Point.fromLngLat(it.second, it.first) }))
        here.setGeoJson(track.last().let { Point.fromLngLat(it.second, it.first) })
        if (use == MapUse.FOLLOW) {
            val spot = track.last().let { LatLng(it.first, it.second) }
            // After the first time the zoom is the one of the user.
            if (near) shown.easeCamera(LibreCamera.newLatLng(spot), 900)
            else shown.easeCamera(LibreCamera.newLatLngZoom(spot, FOLLOW_ZOOM.toDouble()), 900)
            near = true
        } else {
            val bounds =
                LatLngBounds.Builder().includes(track.map { LatLng(it.first, it.second) }).build()
            shown.moveCamera(
                LibreCamera.newLatLngBounds(bounds, edge, edge * 2, edge, under + edge / 2)
            )
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(view, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            view.onStop()
            view.onDestroy()
        }
    }
    androidx.compose.foundation.layout.Box(modifier) {
        AndroidView({ view }, Modifier.fillMaxSize())
        if (map == null) PlainRoute(track, Modifier.fillMaxSize(), bottom)
    }
}

/** Gives the map the colours of the shore, so that the route stands out. */
private fun paint(style: Style, p: at.stefl.kinora.shared.Palette) {
    val land = if (p.dark) AndroidColor.rgb(16, 41, 46) else AndroidColor.rgb(240, 243, 236)
    val water = if (p.dark) AndroidColor.rgb(11, 60, 68) else AndroidColor.rgb(166, 205, 204)
    val green = if (p.dark) AndroidColor.rgb(20, 52, 52) else AndroidColor.rgb(218, 232, 222)
    val built = if (p.dark) AndroidColor.rgb(26, 55, 61) else AndroidColor.rgb(231, 235, 228)
    val road = if (p.dark) AndroidColor.rgb(43, 78, 84) else AndroidColor.WHITE
    for (layer in style.layers) {
        val id = layer.id
        when (layer) {
            is BackgroundLayer -> layer.setProperties(PropertyFactory.backgroundColor(land))
            is FillLayer ->
                layer.setProperties(
                    PropertyFactory.fillColor(
                        when {
                            "water" in id -> water
                            "park" in id || "wood" in id || "grass" in id || "landcover" in id ->
                                green
                            else -> built
                        }
                    )
                )
            is LineLayer ->
                layer.setProperties(
                    PropertyFactory.lineColor(
                        if ("water" in id) water
                        else if ("casing" in id || "boundary" in id) built else road
                    )
                )
            is SymbolLayer ->
                layer.setProperties(
                    PropertyFactory.textColor(p.quiet.toArgb()),
                    PropertyFactory.textHaloColor(land),
                )
        }
    }
}

private fun line(name: String, colour: Color, width: Float) =
    LineLayer(name, "route")
        .withProperties(
            PropertyFactory.lineColor(colour.toArgb()),
            PropertyFactory.lineWidth(width),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        )
