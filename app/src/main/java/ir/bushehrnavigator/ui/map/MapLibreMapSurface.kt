package ir.bushehrnavigator.ui.map

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ir.bushehrnavigator.map.pack.InstalledPackage
import ir.bushehrnavigator.map.pack.MapStyleBuilder
import ir.bushehrnavigator.map.pack.MapTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/**
 * Hosts the native MapLibre renderer underneath Compose overlays.
 *
 * With an installed [mapPackage] the style is built from the package and tiles are read from its
 * local PMTiles file. Without one the map shows only an empty background and the screen must say
 * the package is missing. No network source is ever configured.
 */
@Composable
fun MapLibreMapSurface(
    darkTheme: Boolean,
    mapPackage: InstalledPackage?,
    controller: MapController,
    onLoadState: (MapLoadState) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember(context) { createMapView(context) }
    val latestOnLoadState by rememberUpdatedState(onLoadState)
    // Remembers which package the camera was last framed for, so a theme change keeps the user's view.
    var framedKey by remember(mapView) { mutableStateOf<String?>(null) }
    val packageKey = mapPackage?.let { "${it.manifest.packageId}@${it.manifest.version}" } ?: NO_PACKAGE_KEY

    DisposableEffect(mapView, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        val failListener = MapView.OnDidFailLoadingMapListener { message ->
            latestOnLoadState(MapLoadState.Failed(message))
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        mapView.addOnDidFailLoadingMapListener(failListener)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.removeOnDidFailLoadingMapListener(failListener)
            controller.detach()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView, darkTheme, packageKey) {
        val theme = if (darkTheme) MapTheme.DARK else MapTheme.LIGHT
        val styleJson = try {
            withContext(Dispatchers.IO) {
                if (mapPackage != null) MapStyleBuilder.build(mapPackage, theme) else MapStyleBuilder.noPackage(theme)
            }
        } catch (error: Exception) {
            latestOnLoadState(MapLoadState.Failed(error.localizedMessage ?: "cannot read the map style"))
            return@LaunchedEffect
        }
        latestOnLoadState(MapLoadState.Loading)
        mapView.getMapAsync { map ->
            controller.attach(map)
            map.uiSettings.isCompassEnabled = false
            map.uiSettings.isAttributionEnabled = false
            map.uiSettings.isLogoEnabled = false
            applyPackageLimits(map, mapPackage, controller)
            if (framedKey != packageKey) {
                map.cameraPosition = initialCamera(mapPackage)
                framedKey = packageKey
            }
            map.setStyle(Style.Builder().fromJson(styleJson)) { style ->
                controller.onStyleLoaded(context, style)
                latestOnLoadState(MapLoadState.Ready)
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { mapView }
    )
}

private fun createMapView(context: Context): MapView =
    MapView(context).apply {
        onCreate(null)
    }

private fun initialCamera(mapPackage: InstalledPackage?): CameraPosition {
    val center = mapPackage?.manifest?.center
    return CameraPosition.Builder()
        .target(if (center != null) LatLng(center.latitude, center.longitude) else LatLng(DEFAULT_LAT, DEFAULT_LON))
        .zoom(center?.zoom ?: DEFAULT_ZOOM)
        .build()
}

/** Keeps the camera inside the package area and within the zoom range it can render. */
private fun applyPackageLimits(map: MapLibreMap, mapPackage: InstalledPackage?, controller: MapController) {
    if (mapPackage == null) {
        controller.setFitBounds(null)
        map.setLatLngBoundsForCameraTarget(null)
        map.setMinZoomPreference(0.0)
        map.setMaxZoomPreference(MAX_ZOOM)
        return
    }
    val manifest = mapPackage.manifest
    val area = manifest.bounds
    val bounds = LatLngBounds.from(area.north, area.east, area.south, area.west)
    controller.setFitBounds(area)
    map.setLatLngBoundsForCameraTarget(bounds)
    val fitZoom = map.getCameraForLatLngBounds(bounds)?.zoom
    val minZoom = if (fitZoom != null && fitZoom.isFinite() && fitZoom in 0.0..MAX_ZOOM) fitZoom - 1.0 else 0.0
    map.setMinZoomPreference(maxOf(manifest.tiles.minZoom.toDouble(), minZoom, 0.0))
    // Vector tiles over-zoom cleanly; allow a few levels past the deepest stored tile.
    map.setMaxZoomPreference(minOf(MAX_ZOOM, manifest.tiles.maxZoom + OVERZOOM_LEVELS))
}

private const val NO_PACKAGE_KEY = "none"
private const val DEFAULT_LAT = 28.9234
private const val DEFAULT_LON = 50.8203
private const val DEFAULT_ZOOM = 9.5
private const val MAX_ZOOM = 22.0
private const val OVERZOOM_LEVELS = 5.0
