package ir.bushehrnavigator.ui.map

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/**
 * Hosts the native MapLibre renderer underneath Compose overlays.
 *
 * The bundled styles intentionally contain no remote sources: the map remains network-free
 * until a reviewed, licensed offline region package is installed.
 */
@Composable
fun MapLibreMapSurface(
    darkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember(context) { createMapView(context) }
    var cameraInitialized by remember(mapView) { mutableStateOf(false) }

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
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView, darkTheme) {
        mapView.getMapAsync { map ->
            map.uiSettings.isCompassEnabled = false
            if (!cameraInitialized) {
                map.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(28.9234, 50.8203))
                    .zoom(9.5)
                    .build()
                cameraInitialized = true
            }
            map.setStyle(
                Style.Builder().fromJson(
                    if (darkTheme) DARK_EMPTY_STYLE else LIGHT_EMPTY_STYLE
                )
            )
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

private const val LIGHT_EMPTY_STYLE = """{
  "version": 8,
  "name": "Bushehr Navigator · Offline Base (Light)",
  "sources": {},
  "layers": [
    {
      "id": "bushehr-background",
      "type": "background",
      "paint": { "background-color": "#E8EEF0" }
    }
  ]
}"""

private const val DARK_EMPTY_STYLE = """{
  "version": 8,
  "name": "Bushehr Navigator · Offline Base (Dark)",
  "sources": {},
  "layers": [
    {
      "id": "bushehr-background",
      "type": "background",
      "paint": { "background-color": "#101A20" }
    }
  ]
}"""
