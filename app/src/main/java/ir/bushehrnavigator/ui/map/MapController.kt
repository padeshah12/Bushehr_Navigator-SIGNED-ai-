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
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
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
        const val SELECTED_SOURCE = "selected-place"
        const val SELECTED_LAYER = "selected-place-marker"
    }
}
