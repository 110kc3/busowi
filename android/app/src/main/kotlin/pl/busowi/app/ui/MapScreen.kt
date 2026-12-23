package pl.busowi.app.ui

import android.content.Context
import android.graphics.RectF
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import pl.busowi.app.R
import pl.busowi.app.data.LOCATION_PERMISSIONS
import pl.busowi.app.data.LiveVehicle
import pl.busowi.app.data.OfflineMapState
import pl.busowi.app.data.OfflineMaps
import pl.busowi.app.data.Timetable
import pl.busowi.app.data.VehicleFeed
import pl.busowi.app.data.currentLocation
import pl.busowi.app.data.hasLocationPermission
import pl.busowi.core.data.StopGroup
import pl.busowi.core.data.TripDetails
import java.io.File
import java.time.Duration
import kotlin.coroutines.resume
import pl.busowi.core.data.TripKey
import pl.busowi.core.navigation.Screen

private const val ONLINE_STYLE = "https://tiles.openfreemap.org/styles/positron"
private const val OFFLINE_STYLE_ASSET = "map/offline-style.json"
private const val LABEL_FONT = "Noto Sans Regular"
private const val STOPS_SOURCE = "busowi-stops"
private const val STOPS_LAYER = "busowi-stops-circles"
private const val STOP_LABELS_LAYER = "busowi-stops-labels"
private const val VEHICLES_SOURCE = "busowi-vehicles"
private const val VEHICLES_LAYER = "busowi-vehicles-circles"
private const val VEHICLE_LABELS_LAYER = "busowi-vehicles-labels"
private const val TRIP_LINE_SOURCE = "busowi-trip-line"
private const val TRIP_STOPS_SOURCE = "busowi-trip-stops"
private const val TRIP_LINE_LAYER = "busowi-trip-line-layer"
private const val TRIP_STOPS_LAYER = "busowi-trip-stops-layer"
private const val ME_SOURCE = "busowi-me"
private const val ME_LAYER = "busowi-me-layer"
private const val TAP_RADIUS_PX = 36f
private val DEFAULT_CENTER = LatLng(50.2649, 19.0238)
private const val DEFAULT_ZOOM = 11.5
private val VEHICLE_POLL: Duration = Duration.ofSeconds(15)
private val VEHICLE_MIN_AGE: Duration = Duration.ofSeconds(10)

private sealed interface MapSelection {
    data class Vehicle(val vehicleId: String) : MapSelection
    data class StopPlace(val group: StopGroup) : MapSelection
}

@Composable
fun MapScreen(
    timetable: Timetable,
    vehicleFeed: VehicleFeed,
    offlineMaps: OfflineMaps,
    navigator: Navigator,
    modifier: Modifier,
    focus: Screen? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mapView = rememberMapViewWithLifecycle()
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var selection by remember { mutableStateOf<MapSelection?>(null) }
    val offlineState by offlineMaps.state.collectAsStateWithLifecycle()
    val offlineFile = (offlineState as? OfflineMapState.Ready)?.file
    val vehicleState by vehicleFeed.state.collectAsStateWithLifecycle()
    val currentVehicles by rememberUpdatedState(vehicleState.vehicles)
    val stopFeatures = remember(timetable) { stopsCollection(timetable) }
    val trip by produceState<TripDetails?>(null, focus, timetable) {
        if (focus is Screen.TripMap) {
            value = withContext(Dispatchers.IO) { timetable.repository.tripDetails(focus.trip, focus.serviceDate) }
        }
    }
    val focusTrip = (focus as? Screen.TripMap)?.trip
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results.values.any { it }) scope.launch { showMyLocation(context, map, style) }
    }

    KeepVehiclesFresh(vehicleFeed, timetable)

    LaunchedEffect(mapView) {
        val loaded = mapView.awaitMap()
        loaded.uiSettings.isRotateGesturesEnabled = false
        loaded.uiSettings.isTiltGesturesEnabled = false
        loaded.uiSettings.isLogoEnabled = false
        loaded.cameraPosition = CameraPosition.Builder().target(DEFAULT_CENTER).zoom(DEFAULT_ZOOM).build()
        loaded.addOnMapClickListener { point ->
            val screen = loaded.projection.toScreenLocation(point)
            val area = RectF(screen.x - TAP_RADIUS_PX, screen.y - TAP_RADIUS_PX, screen.x + TAP_RADIUS_PX, screen.y + TAP_RADIUS_PX)
            val vehicle = loaded.queryRenderedFeatures(area, VEHICLES_LAYER).firstOrNull()
            val stop = if (vehicle == null) loaded.queryRenderedFeatures(area, STOPS_LAYER).firstOrNull() else null
            selection = when {
                vehicle != null -> vehicle.getStringProperty("vehicle")?.let { MapSelection.Vehicle(it) }
                stop != null -> stop.getStringProperty("name")?.let(timetable.search::group)?.let { MapSelection.StopPlace(it) }
                else -> null
            }
            vehicle != null || stop != null
        }
        map = loaded
    }

    LaunchedEffect(map, offlineFile) {
        val loaded = map ?: return@LaunchedEffect
        style = null
        loaded.setStyle(styleFor(context, offlineFile)) { ready ->
            addOverlays(ready, stopFeatures)
            style = ready
        }
    }

    LaunchedEffect(style, vehicleState, focusTrip) {
        val ready = style ?: return@LaunchedEffect
        ready.getSourceAs<GeoJsonSource>(VEHICLES_SOURCE)?.setGeoJson(vehiclesCollection(vehicleState.vehicles, focusTrip))
    }

    LaunchedEffect(style, trip) {
        val ready = style ?: return@LaunchedEffect
        val details = trip ?: return@LaunchedEffect
        val points = details.stops.map { Point.fromLngLat(it.stop.lon, it.stop.lat) }
        val color = routeColor(details.route).hex()
        val line = Feature.fromGeometry(LineString.fromLngLats(points)).apply { addStringProperty("color", color) }
        ready.getSourceAs<GeoJsonSource>(TRIP_LINE_SOURCE)?.setGeoJson(FeatureCollection.fromFeature(line))
        val stops = points.map { point -> Feature.fromGeometry(point).apply { addStringProperty("color", color) } }
        ready.getSourceAs<GeoJsonSource>(TRIP_STOPS_SOURCE)?.setGeoJson(FeatureCollection.fromFeatures(stops))
        if (details.stops.size > 1) {
            val bounds = LatLngBounds.Builder().apply { details.stops.forEach { include(LatLng(it.stop.lat, it.stop.lon)) } }.build()
            map?.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, 120))
        }
    }

    LaunchedEffect(map, focus) {
        val loaded = map ?: return@LaunchedEffect
        if (focus is Screen.StopMap) {
            val group = timetable.search.group(focus.name) ?: return@LaunchedEffect
            val lat = group.stops.map { it.lat }.average()
            val lon = group.stops.map { it.lon }.average()
            loaded.cameraPosition = CameraPosition.Builder().target(LatLng(lat, lon)).zoom(16.5).build()
            selection = MapSelection.StopPlace(group)
        }
    }

    Box(modifier.fillMaxSize()) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (focus != null) {
                FilledTonalIconButton(onClick = navigator::pop) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                }
            }
            trip?.let { details ->
                Surface(shape = MaterialTheme.shapes.medium, shadowElevation = 3.dp) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RouteBadge(details.route)
                        Text("→ ${details.headsign}", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    }
                }
            }
            Box(Modifier.weight(1f))
            VehicleCountChip(vehicleState.vehicles.size, vehicleState.fetchedAt != null, vehicleState.failing)
        }
        Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FilledTonalIconButton(onClick = {
                if (hasLocationPermission(context)) scope.launch { showMyLocation(context, map, style) }
                else locationLauncher.launch(LOCATION_PERMISSIONS)
            }) { Icon(Icons.Filled.MyLocation, contentDescription = stringResource(R.string.my_location)) }
            when (val selected = selection) {
                is MapSelection.Vehicle -> vehicleState.vehicles.firstOrNull { it.position.vehicleId == selected.vehicleId }?.let { vehicle ->
                    VehicleCard(vehicle, onClose = { selection = null }) { trip ->
                        navigator.push(Screen.Trip(trip.summary.key, trip.serviceDate, null))
                    }
                }
                is MapSelection.StopPlace -> StopCard(selected.group, timetable, onClose = { selection = null }) {
                    navigator.push(Screen.StopBoard(selected.group.name))
                }
                null -> Unit
            }
        }
    }
}

@Composable
private fun VehicleCountChip(count: Int, loaded: Boolean, failing: Boolean) {
    Surface(shape = MaterialTheme.shapes.medium, shadowElevation = 3.dp, color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (loaded && !failing) LiveDot()
            Text(
                when {
                    failing && count == 0 -> stringResource(R.string.vehicles_unavailable)
                    !loaded -> stringResource(R.string.live_connecting)
                    else -> stringResource(R.string.vehicles_live, count)
                },
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun VehicleCard(vehicle: LiveVehicle, onClose: () -> Unit, onOpen: (pl.busowi.core.data.VehicleTrip) -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val trip = vehicle.trip
                if (trip != null) RouteBadge(trip.summary.route, large = true)
                Column(Modifier.weight(1f)) {
                    Text(
                        trip?.let { "→ ${it.summary.headsign}" } ?: stringResource(R.string.unknown_trip),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    vehicle.position.label?.takeIf { it.isNotBlank() }?.let {
                        Text(stringResource(R.string.vehicle_number, it), style = MaterialTheme.typography.bodySmall)
                    }
                }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close)) }
            }
            vehicle.trip?.let { trip ->
                Button(onClick = { onOpen(trip) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.open_trip)) }
            }
        }
    }
}

@Composable
private fun StopCard(group: StopGroup, timetable: Timetable, onClose: () -> Unit, onOpen: () -> Unit) {
    val lines by produceState(emptyList<pl.busowi.core.data.RouteStyle>(), group) {
        value = withContext(Dispatchers.IO) { timetable.stopLines.linesAt(group.stopIds) }
    }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(group.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close)) }
            }
            LineBadges(lines, max = 14)
            Button(onClick = onOpen, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.departures)) }
        }
    }
}

@Composable
fun KeepVehiclesFresh(feed: VehicleFeed, timetable: Timetable) {
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(feed, timetable, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                feed.refreshIfOlderThan(VEHICLE_MIN_AGE, timetable)
                delay(VEHICLE_POLL.toMillis())
            }
        }
    }
}

@Composable
private fun rememberMapViewWithLifecycle(): MapView {
    val context = LocalContext.current
    val mapView = remember { MapView(context).apply { onCreate(null) } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        var started = false
        var resumed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (!started) { mapView.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> if (!resumed) { mapView.onResume(); resumed = true }
                Lifecycle.Event.ON_PAUSE -> if (resumed) { mapView.onPause(); resumed = false }
                Lifecycle.Event.ON_STOP -> if (started) { mapView.onStop(); started = false }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (resumed) mapView.onPause()
            if (started) mapView.onStop()
            mapView.onDestroy()
        }
    }
    return mapView
}

private suspend fun MapView.awaitMap(): MapLibreMap = suspendCancellableCoroutine { continuation ->
    getMapAsync { map -> if (continuation.isActive) continuation.resume(map) }
}

private suspend fun showMyLocation(context: Context, map: MapLibreMap?, style: Style?) {
    val location = currentLocation(context) ?: return
    val point = Feature.fromGeometry(Point.fromLngLat(location.longitude, location.latitude))
    style?.getSourceAs<GeoJsonSource>(ME_SOURCE)?.setGeoJson(FeatureCollection.fromFeature(point))
    map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(location.latitude, location.longitude), 15.5))
}

private fun styleFor(context: Context, offlineFile: File?): Style.Builder {
    if (offlineFile == null) return Style.Builder().fromUri(ONLINE_STYLE)
    val json = context.assets.open(OFFLINE_STYLE_ASSET).bufferedReader().use { it.readText() }
        .replace("PMTILES_FILE", "file://" + offlineFile.absolutePath)
    return Style.Builder().fromJson(json)
}

private fun Color.hex(): String = String.format("#%06X", toArgb() and 0xFFFFFF)

private fun stopsCollection(timetable: Timetable): FeatureCollection =
    FeatureCollection.fromFeatures(
        timetable.search.groups.flatMap { group ->
            group.stops.map { stop ->
                Feature.fromGeometry(Point.fromLngLat(stop.lon, stop.lat)).apply {
                    addStringProperty("name", group.name)
                    addStringProperty("label", listOfNotNull(group.name, postNumber(stop.code)).joinToString(" "))
                }
            }
        },
    )

private fun vehiclesCollection(vehicles: List<LiveVehicle>, focusTrip: TripKey?): FeatureCollection =
    FeatureCollection.fromFeatures(
        vehicles.map { vehicle ->
            val route = vehicle.trip?.summary?.route
            Feature.fromGeometry(Point.fromLngLat(vehicle.position.lon, vehicle.position.lat)).apply {
                addStringProperty("vehicle", vehicle.position.vehicleId)
                addStringProperty("route", route?.shortName ?: "?")
                addStringProperty("color", route?.let { routeColor(it).hex() } ?: "#78909C")
                addStringProperty("textColor", route?.let { routeTextColor(it).hex() } ?: "#FFFFFF")
                addBooleanProperty("focus", focusTrip != null && vehicle.trip?.summary?.key == focusTrip)
            }
        },
    )

private fun addOverlays(style: Style, stops: FeatureCollection) {
    val empty = FeatureCollection.fromFeatures(emptyList())
    style.addSource(GeoJsonSource(TRIP_LINE_SOURCE, empty))
    style.addSource(GeoJsonSource(TRIP_STOPS_SOURCE, empty))
    style.addSource(GeoJsonSource(STOPS_SOURCE, stops))
    style.addSource(GeoJsonSource(VEHICLES_SOURCE, empty))
    style.addSource(GeoJsonSource(ME_SOURCE, empty))
    style.addLayer(
        LineLayer(TRIP_LINE_LAYER, TRIP_LINE_SOURCE).withProperties(
            PropertyFactory.lineColor(Expression.toColor(Expression.get("color"))),
            PropertyFactory.lineWidth(5f),
            PropertyFactory.lineOpacity(0.85f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        ),
    )
    style.addLayer(
        CircleLayer(STOPS_LAYER, STOPS_SOURCE).withProperties(
            PropertyFactory.circleRadius(
                Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(12, 2.5f), Expression.stop(17, 7f)),
            ),
            PropertyFactory.circleColor("#FFFFFF"),
            PropertyFactory.circleStrokeColor("#0B6E4F"),
            PropertyFactory.circleStrokeWidth(2f),
        ).apply { minZoom = 12.5f },
    )
    style.addLayer(
        CircleLayer(TRIP_STOPS_LAYER, TRIP_STOPS_SOURCE).withProperties(
            PropertyFactory.circleRadius(5f),
            PropertyFactory.circleColor("#FFFFFF"),
            PropertyFactory.circleStrokeColor(Expression.toColor(Expression.get("color"))),
            PropertyFactory.circleStrokeWidth(3f),
        ),
    )
    style.addLayer(
        SymbolLayer(STOP_LABELS_LAYER, STOPS_SOURCE).withProperties(
            PropertyFactory.textField(Expression.get("label")),
            PropertyFactory.textFont(arrayOf(LABEL_FONT)),
            PropertyFactory.textSize(11f),
            PropertyFactory.textOffset(arrayOf(0f, 1.3f)),
            PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
            PropertyFactory.textColor("#2E3B36"),
            PropertyFactory.textHaloColor("#FFFFFF"),
            PropertyFactory.textHaloWidth(1.5f),
            PropertyFactory.textOptional(true),
        ).apply { minZoom = 15.5f },
    )
    style.addLayer(
        CircleLayer(VEHICLES_LAYER, VEHICLES_SOURCE).withProperties(
            PropertyFactory.circleRadius(
                Expression.switchCase(Expression.get("focus"), Expression.literal(15f), Expression.literal(11.5f)),
            ),
            PropertyFactory.circleColor(Expression.toColor(Expression.get("color"))),
            PropertyFactory.circleStrokeColor("#FFFFFF"),
            PropertyFactory.circleStrokeWidth(2f),
        ),
    )
    style.addLayer(
        SymbolLayer(VEHICLE_LABELS_LAYER, VEHICLES_SOURCE).withProperties(
            PropertyFactory.textField(Expression.get("route")),
            PropertyFactory.textFont(arrayOf(LABEL_FONT)),
            PropertyFactory.textSize(10.5f),
            PropertyFactory.textColor(Expression.toColor(Expression.get("textColor"))),
            PropertyFactory.textAllowOverlap(true),
            PropertyFactory.textIgnorePlacement(true),
        ),
    )
    style.addLayer(
        CircleLayer(ME_LAYER, ME_SOURCE).withProperties(
            PropertyFactory.circleRadius(8f),
            PropertyFactory.circleColor("#1E88E5"),
            PropertyFactory.circleStrokeColor("#FFFFFF"),
            PropertyFactory.circleStrokeWidth(3f),
        ),
    )
}
