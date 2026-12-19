package ir.bushehrnavigator.ui.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import ir.bushehrnavigator.map.pack.GeoBounds
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

enum class LocationStatus { OFF, TRACKING, PERMISSION_DENIED, UNAVAILABLE }

sealed interface MapLoadState {
    data object Loading : MapLoadState
    data object Ready : MapLoadState
    data class Failed(val message: String) : MapLoadState
}

/**
 * Bridge between Compose controls and the native MapLibreMap. The map is attached by
 * [MapLibreMapSurface]; before that every command is a harmless no-op.
 */
@Stable
class MapController {
    private var map: MapLibreMap? = null
    private var attachedMap: MapLibreMap? = null
    private var fitBounds: LatLngBounds? = null
    private var locationWanted = false
    private var selectedPoint: LatLng? = null
    private var routePoints: List<LatLng> = emptyList()
    private var routeOrigin: LatLng? = null
    private var routeDestination: LatLng? = null

    /** Set by the screen: a long press on the map picks a point (origin or destination, decided by the route planner). */
    var onMapLongPress: ((latitude: Double, longitude: Double) -> Unit)? = null

    /** One pin of the Nearby search; [index] is the position in the result list, [categoryId] picks the pin icon. */
    data class NearbyPin(val index: Int, val latitude: Double, val longitude: Double, val categoryId: String)

    private var nearbyPins: List<NearbyPin> = emptyList()
    private val nearbyImages = HashMap<String, android.graphics.Bitmap>()

    /** A tap on a single Nearby pin (index into the result list). */
    var onNearbyTap: ((Int) -> Unit)? = null

    /** The user moved the map with a gesture (not an animation started by the app). */
    var onUserMovedMap: (() -> Unit)? = null

    var bearing by mutableDoubleStateOf(0.0)
        private set

    var zoom by mutableDoubleStateOf(0.0)
        private set

    var locationStatus by mutableStateOf(LocationStatus.OFF)
        private set

    internal fun attach(newMap: MapLibreMap) {
        map = newMap
        if (attachedMap !== newMap) {
            attachedMap = newMap
            newMap.addOnCameraMoveListener {
                val position = newMap.cameraPosition
                bearing = position.bearing
                zoom = position.zoom
            }
            newMap.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) onUserMovedMap?.invoke()
            }
            newMap.addOnMapClickListener { point ->
                val handler = onNearbyTap
                if (nearbyPins.isEmpty()) return@addOnMapClickListener false
                val screen = newMap.projection.toScreenLocation(point)
                val box = android.graphics.RectF(screen.x - 28f, screen.y - 28f, screen.x + 28f, screen.y + 28f)
                val hits = newMap.queryRenderedFeatures(box, NEARBY_PIN_LAYER, NEARBY_CLUSTER_LAYER)
                val hit = hits.firstOrNull() ?: return@addOnMapClickListener false
                if (hit.hasProperty("point_count")) {
                    newMap.animateCamera(CameraUpdateFactory.newLatLngZoom(point, newMap.cameraPosition.zoom + 2.0))
                    true
                } else if (handler != null && hit.hasProperty("i")) {
                    handler(hit.getNumberProperty("i").toInt()); true
                } else false
            }
            newMap.addOnMapLongClickListener { point ->
                val handler = onMapLongPress
                if (handler != null) handler(point.latitude, point.longitude)
                handler != null
            }
        }
    }

    internal fun detach() {
        map = null
        attachedMap = null
        locationStatus = LocationStatus.OFF
    }

    internal fun setFitBounds(bounds: GeoBounds?) {
        fitBounds = bounds?.let { LatLngBounds.from(it.north, it.east, it.south, it.west) }
    }

    fun zoomIn() {
        map?.animateCamera(CameraUpdateFactory.zoomIn())
    }

    fun zoomOut() {
        map?.animateCamera(CameraUpdateFactory.zoomOut())
    }

    fun resetNorth() {
        map?.animateCamera(CameraUpdateFactory.bearingTo(0.0))
    }

    /** Moves the camera without animation. Used by the debug-only camera hook for emulator checks. */
    fun jumpTo(latitude: Double, longitude: Double, zoom: Double) {
        map?.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(latitude, longitude), zoom))
    }

    /** Debug-only: where the camera really is, so emulator checks can prove which place a screenshot shows. */
    fun cameraDescription(): String =
        map?.cameraPosition?.let { "lat=${it.target?.latitude} lon=${it.target?.longitude} zoom=${it.zoom}" } ?: "no-map"

    fun cameraAt(latitude: Double, longitude: Double, zoom: Double): Boolean {
        val c = map?.cameraPosition ?: return false
        val t = c.target ?: return false
        return Math.abs(t.latitude - latitude) < 1e-3 && Math.abs(t.longitude - longitude) < 1e-3 && Math.abs(c.zoom - zoom) < 0.05
    }

    /** Marks a place on the map and moves the camera to it (the marker survives a style reload). */
    fun showPlace(latitude: Double, longitude: Double, zoom: Double = PLACE_ZOOM) {
        val point = LatLng(latitude, longitude)
        selectedPoint = point
        val current = map ?: return
        applySelected(current.style)
        current.animateCamera(CameraUpdateFactory.newLatLngZoom(point, zoom))
    }

    fun clearPlace() {
        selectedPoint = null
        applySelected(map?.style)
    }

    /** Draws the route line and its two end markers and frames them. Survives a style reload. */
    fun showRoute(shape: List<Pair<Double, Double>>, origin: Pair<Double, Double>?, destination: Pair<Double, Double>?, fit: Boolean = true) {
        routePoints = shape.map { LatLng(it.first, it.second) }
        routeOrigin = origin?.let { LatLng(it.first, it.second) }
        routeDestination = destination?.let { LatLng(it.first, it.second) }
        val current = map ?: return
        applyRoute(current.style)
        if (fit && routePoints.size >= 2) {
            val bounds = LatLngBounds.Builder().includes(routePoints).build()
            current.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, ROUTE_FIT_PADDING_PX))
        }
    }

    fun clearRoute() {
        routePoints = emptyList()
        routeOrigin = null
        routeDestination = null
        applyRoute(map?.style)
    }

    /** Shows the chosen endpoints before (or without) a computed route. */
    fun showEndpoints(origin: Pair<Double, Double>?, destination: Pair<Double, Double>?) {
        routeOrigin = origin?.let { LatLng(it.first, it.second) }
        routeDestination = destination?.let { LatLng(it.first, it.second) }
        applyRoute(map?.style)
    }

    private fun applyRoute(style: Style?) {
        style ?: return
        val line = if (routePoints.size >= 2) {
            FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(routePoints.map { Point.fromLngLat(it.longitude, it.latitude) })))
        } else {
            FeatureCollection.fromFeatures(emptyList<Feature>())
        }
        val ends = FeatureCollection.fromFeatures(
            listOfNotNull(
                routeOrigin?.let { Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude)).also { f -> f.addStringProperty("role", "origin") } },
                routeDestination?.let { Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude)).also { f -> f.addStringProperty("role", "destination") } }
            )
        )
        val lineSource = style.getSourceAs<GeoJsonSource>(ROUTE_SOURCE)
        if (lineSource == null) {
            style.addSource(GeoJsonSource(ROUTE_SOURCE, line))
            style.addSource(GeoJsonSource(ROUTE_ENDS_SOURCE, ends))
            val casing = LineLayer(ROUTE_CASING_LAYER, ROUTE_SOURCE).withProperties(
                PropertyFactory.lineColor("#FFFFFF"), PropertyFactory.lineWidth(9f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
            val main = LineLayer(ROUTE_LAYER, ROUTE_SOURCE).withProperties(
                PropertyFactory.lineColor("#1E6BFF"), PropertyFactory.lineWidth(5.5f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
            fun dot(id: String, role: String, color: String) = CircleLayer(id, ROUTE_ENDS_SOURCE)
                .withFilter(Expression.eq(Expression.get("role"), Expression.literal(role)))
                .withProperties(
                    PropertyFactory.circleRadius(8f), PropertyFactory.circleColor(color),
                    PropertyFactory.circleStrokeColor("#FFFFFF"), PropertyFactory.circleStrokeWidth(3f)
                )
            val below = if (style.getLayer(SELECTED_LAYER) != null) SELECTED_LAYER else null
            for (layer in listOf(casing, main, dot(ROUTE_ENDS_LAYER + "-origin", "origin", "#1E6BFF"), dot(ROUTE_ENDS_LAYER + "-destination", "destination", "#E53935"))) if (below != null) style.addLayerBelow(layer, below) else style.addLayer(layer)
        } else {
            lineSource.setGeoJson(line)
            style.getSourceAs<GeoJsonSource>(ROUTE_ENDS_SOURCE)?.setGeoJson(ends)
        }
    }

    private fun applySelected(style: Style?) {
        style ?: return
        val point = selectedPoint
        val data = if (point == null) {
            FeatureCollection.fromFeatures(emptyList<Feature>())
        } else {
            FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(point.longitude, point.latitude)))
        }
        val source = style.getSourceAs<GeoJsonSource>(SELECTED_SOURCE)
        if (source == null) {
            style.addSource(GeoJsonSource(SELECTED_SOURCE, data))
            style.addLayer(
                CircleLayer(SELECTED_LAYER, SELECTED_SOURCE).withProperties(
                    PropertyFactory.circleRadius(9f),
                    PropertyFactory.circleColor("#E53935"),
                    PropertyFactory.circleStrokeColor("#FFFFFF"),
                    PropertyFactory.circleStrokeWidth(3f)
                )
            )
        } else {
            source.setGeoJson(data)
        }
    }

    /** The map area currently on screen, or null before the map exists. */
    fun visibleBounds(): GeoBounds? {
        val b = map?.projection?.visibleRegion?.latLngBounds ?: return null
        val out = GeoBounds(b.longitudeWest, b.latitudeSouth, b.longitudeEast, b.latitudeNorth)
        return if (out.isValid) out else null
    }

    fun centerPoint(): Pair<Double, Double>? = map?.cameraPosition?.target?.let { it.latitude to it.longitude }

    /** Shows (or replaces) the Nearby pins. Survives a style reload. */
    fun showNearby(pins: List<NearbyPin>) {
        nearbyPins = pins
        applyNearby(map?.style)
    }

    fun clearNearby() = showNearby(emptyList())

    /** Frames the given points (e.g. the user and the closest results) with a comfortable padding. */
    fun fitPoints(points: List<Pair<Double, Double>>, maxZoom: Double = 16.0) {
        val current = map ?: return
        if (points.isEmpty()) return
        if (points.size == 1) { current.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(points[0].first, points[0].second), 15.0)); return }
        val bounds = LatLngBounds.Builder().includes(points.map { LatLng(it.first, it.second) }).build()
        current.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, NEARBY_FIT_PADDING_PX))
        if (current.cameraPosition.zoom > maxZoom) current.animateCamera(CameraUpdateFactory.zoomTo(maxZoom))
    }

    private fun applyNearby(style: Style?) {
        style ?: return
        val data = FeatureCollection.fromFeatures(nearbyPins.map { pin ->
            Feature.fromGeometry(Point.fromLngLat(pin.longitude, pin.latitude)).also {
                it.addNumberProperty("i", pin.index)
                it.addStringProperty("icon", ir.bushehrnavigator.ui.map.NearbyVisuals.imageName(pin.categoryId))
            }
        })
        val source = style.getSourceAs<GeoJsonSource>(NEARBY_SOURCE)
        if (source != null) { source.setGeoJson(data); return }
        for (cat in ir.bushehrnavigator.data.NearbyCategories.all) {
            val name = ir.bushehrnavigator.ui.map.NearbyVisuals.imageName(cat.id)
            style.addImage(name, nearbyImages.getOrPut(name) { ir.bushehrnavigator.ui.map.NearbyVisuals.pinBitmap(cat.id) })
        }
        // Overlapping points of interest collapse into one numbered cluster that opens as the user zooms in.
        style.addSource(GeoJsonSource(NEARBY_SOURCE, data, GeoJsonOptions().withCluster(true).withClusterRadius(46).withClusterMaxZoom(15)))
        val clusters = CircleLayer(NEARBY_CLUSTER_LAYER, NEARBY_SOURCE)
            .withFilter(Expression.has("point_count"))
            .withProperties(
                PropertyFactory.circleRadius(16f), PropertyFactory.circleColor("#344054"),
                PropertyFactory.circleStrokeColor("#FFFFFF"), PropertyFactory.circleStrokeWidth(2.5f)
            )
        val counts = SymbolLayer(NEARBY_COUNT_LAYER, NEARBY_SOURCE)
            .withFilter(Expression.has("point_count"))
            .withProperties(
                PropertyFactory.textField(Expression.toString(Expression.get("point_count"))),
                PropertyFactory.textFont(arrayOf("Vazirmatn-Bold")), PropertyFactory.textSize(13f),
                PropertyFactory.textColor("#FFFFFF"), PropertyFactory.textAllowOverlap(true), PropertyFactory.textIgnorePlacement(true)
            )
        val pins = SymbolLayer(NEARBY_PIN_LAYER, NEARBY_SOURCE)
            .withFilter(Expression.not(Expression.has("point_count")))
            .withProperties(
                PropertyFactory.iconImage(Expression.get("icon")), PropertyFactory.iconSize(0.62f),
                PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true)
            )
        val below = listOf(ROUTE_CASING_LAYER, SELECTED_LAYER).firstOrNull { style.getLayer(it) != null }
        for (layer in listOf(clusters, counts, pins)) if (below != null) style.addLayerBelow(layer, below) else style.addLayer(layer)
    }

    /** Frames the whole package area. */
    fun fitPackage() {
        val bounds = fitBounds ?: return
        map?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, FIT_PADDING_PX))
    }

    fun hasLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun onPermissionDenied() {
        locationWanted = false
        locationStatus = LocationStatus.PERMISSION_DENIED
    }

    /** Starts (or re-centres) the user location. Call only after permission is granted. */
    fun startLocation(context: Context) {
        locationWanted = true
        val current = map ?: return
        val style = current.style ?: return
        locationStatus = if (activateLocation(context, current, style)) LocationStatus.TRACKING else LocationStatus.UNAVAILABLE
    }

    /** The style was replaced (theme change or new package); restore the location layer. */
    internal fun onStyleLoaded(context: Context, style: Style) {
        applyNearby(style)
        applyRoute(style)
        applySelected(style)
        val current = map ?: return
        if (locationWanted && hasLocationPermission(context)) {
            locationStatus = if (activateLocation(context, current, style)) LocationStatus.TRACKING else LocationStatus.UNAVAILABLE
        }
    }

    @SuppressLint("MissingPermission")
    private fun activateLocation(context: Context, map: MapLibreMap, style: Style): Boolean = try {
        val component = map.locationComponent
        if (!component.isLocationComponentActivated) {
            component.activateLocationComponent(
                LocationComponentActivationOptions.builder(context, style)
                    .useDefaultLocationEngine(true)
                    .build()
            )
        }
        component.isLocationComponentEnabled = true
        component.cameraMode = CameraMode.TRACKING
        component.renderMode = RenderMode.COMPASS
        true
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalStateException) {
        false
    }

    private companion object {
        const val FIT_PADDING_PX = 64
        const val PLACE_ZOOM = 15.0
        const val ROUTE_FIT_PADDING_PX = 120
        const val ROUTE_SOURCE = "route-line"
        const val ROUTE_ENDS_SOURCE = "route-ends"
        const val ROUTE_CASING_LAYER = "route-casing"
        const val ROUTE_LAYER = "route-line-layer"
        const val ROUTE_ENDS_LAYER = "route-ends-layer"
        const val NEARBY_FIT_PADDING_PX = 110
        const val NEARBY_SOURCE = "nearby-places"
        const val NEARBY_CLUSTER_LAYER = "nearby-clusters"
        const val NEARBY_COUNT_LAYER = "nearby-cluster-count"
        const val NEARBY_PIN_LAYER = "nearby-pins"
        const val SELECTED_SOURCE = "selected-place"
        const val SELECTED_LAYER = "selected-place-marker"
    }
}
