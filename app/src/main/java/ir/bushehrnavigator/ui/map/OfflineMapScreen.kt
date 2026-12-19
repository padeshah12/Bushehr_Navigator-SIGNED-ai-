package ir.bushehrnavigator.ui.map

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ir.bushehrnavigator.data.OfflinePlace
import kotlinx.coroutines.launch
import ir.bushehrnavigator.data.PlaceCategories
import ir.bushehrnavigator.map.pack.CoverageKind
import ir.bushehrnavigator.map.pack.InstalledPackage
import ir.bushehrnavigator.map.pack.MapPackageStatus
import ir.bushehrnavigator.ui.glass.GlassChip
import ir.bushehrnavigator.ui.glass.GlassDivider
import ir.bushehrnavigator.ui.glass.GlassGuidanceBanner
import ir.bushehrnavigator.ui.glass.GlassIconButton
import ir.bushehrnavigator.ui.glass.GlassPanel
import ir.bushehrnavigator.ui.glass.GlassSearchBar
import ir.bushehrnavigator.ui.glass.GlassSheet
import ir.bushehrnavigator.ui.glass.GlassStyle
import ir.bushehrnavigator.ui.glass.GlassSurface
import ir.bushehrnavigator.ui.glass.LocalGlassQuality
import kotlin.math.abs

/** Why the map area cannot show a map right now. Shown instead of pretending there is one. */
private sealed interface MapProblem {
    data object NotInstalled : MapProblem
    data class Damaged(val issueCount: Int) : MapProblem
    data class RenderFailed(val message: String) : MapProblem
}

@Composable
fun OfflineMapScreen(
    darkTheme: Boolean,
    mapPackages: MapPackageManager,
    onOpenSearch: () -> Unit,
    onOpenExplore: () -> Unit,
    onOpenMapSettings: () -> Unit,
    showGuidancePreview: Boolean,
    onToggleGuidancePreview: () -> Unit,
    selectedPlace: OfflinePlace? = null,
    isSelectedSaved: Boolean = false,
    onToggleSelectedSaved: () -> Unit = {},
    onClearSelected: () -> Unit = {},
    routePlanner: ir.bushehrnavigator.routing.RoutePlanner? = null,
    placeIndex: ir.bushehrnavigator.data.OfflinePlaceIndex? = null,
    placesReady: Boolean = false,
    savedCount: Int = 0,
    onOpenSaved: () -> Unit = {},
    onSelectPlace: (OfflinePlace) -> Unit = {}
) {
    val quality = LocalGlassQuality.current
    val context = LocalContext.current
    val controller = remember { MapController() }
    var loadState by remember { mutableStateOf<MapLoadState>(MapLoadState.Loading) }
    var sheetExpanded by rememberSaveable { mutableStateOf(false) }
    val nearby = remember { NearbyState() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var nearbyJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var profileOpen by remember { mutableStateOf(false) }
    var aboutOpen by remember { mutableStateOf(false) }

    val status = mapPackages.status
    val mapPackage = (status as? MapPackageStatus.Ready)?.pkg
    val problem: MapProblem? = when {
        status == null -> null
        status is MapPackageStatus.NotInstalled -> MapProblem.NotInstalled
        status is MapPackageStatus.Damaged -> MapProblem.Damaged(status.issues.size)
        loadState is MapLoadState.Failed -> MapProblem.RenderFailed((loadState as MapLoadState.Failed).message)
        else -> null
    }

    // Debug builds only: `am start --ed dbg_lat .. --ed dbg_lon .. --ed dbg_zoom ..` frames a place for
    // the emulator screenshots. Release builds ignore it.
    val debuggable = remember { (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0 }
    LaunchedEffect(loadState, mapPackage) {
        val intent = (context as? android.app.Activity)?.intent
        if (debuggable && mapPackage != null && loadState is MapLoadState.Ready && intent != null && intent.hasExtra("dbg_zoom")) {
            val lat = intent.getDoubleExtra("dbg_lat", 0.0)
            val lon = intent.getDoubleExtra("dbg_lon", 0.0)
            val zoom = intent.getDoubleExtra("dbg_zoom", 0.0)
            // A slow device can still be running the initial fit-to-package animation; keep jumping
            // until the camera really stays where it was asked to be (the log below reports the truth).
            for (attempt in 1..10) {
                kotlinx.coroutines.delay(1500)
                controller.jumpTo(lat, lon, zoom)
                kotlinx.coroutines.delay(1500)
                // debug builds only: shows in logcat why a jump did not stick (clamped by bounds / zoom limits?)
                android.util.Log.i("BushehrDbg", "attempt $attempt " + controller.cameraDescription() + " wanted $lat,$lon,$zoom")
                // The map surface re-applies the package's initial camera and style once the package appears
                // after the first (no-package) style; require the camera to still be right 3 s later.
                if (controller.cameraAt(lat, lon, zoom)) {
                    kotlinx.coroutines.delay(3000)
                    android.util.Log.i("BushehrDbg", "recheck $attempt " + controller.cameraDescription())
                    if (controller.cameraAt(lat, lon, zoom)) break
                }
            }
            kotlinx.coroutines.delay(1500) // let tiles for the final view draw before the "final" line
            android.util.Log.i("BushehrDbg", "final " + controller.cameraDescription())
        }
    }

    LaunchedEffect(selectedPlace, loadState) {
        val place = selectedPlace
        if (place?.latitude != null && place.longitude != null && loadState is MapLoadState.Ready) {
            controller.showPlace(place.latitude, place.longitude)
        } else if (place == null) {
            controller.clearPlace()
        }
    }

    // Route drawing: the planner owns the data, the controller only draws it (and re-draws it after a style reload).
    if (routePlanner != null) {
        DisposableEffect(routePlanner, controller) {
            controller.onMapLongPress = { lat, lon ->
                routePlanner.setPicked("نقطهٔ انتخاب‌شده روی نقشه", ir.bushehrnavigator.routing.RoutePoint(lat, lon))
            }
            onDispose { controller.onMapLongPress = null }
        }
        val routeState = routePlanner.state
        LaunchedEffect(routeState, routePlanner.origin, routePlanner.destination, loadState) {
            if (loadState !is MapLoadState.Ready) return@LaunchedEffect
            val o = routePlanner.origin?.point?.let { it.latitude to it.longitude }
            val d = routePlanner.destination?.point?.let { it.latitude to it.longitude }
            if (routeState is ir.bushehrnavigator.routing.RouteUiState.Ready) {
                controller.showRoute(routeState.route.shape.map { it.latitude to it.longitude }, o, d)
            } else {
                controller.clearRoute()
                controller.showEndpoints(o, d)
            }
        }
    }

    fun searchNearby(category: ir.bushehrnavigator.data.NearbyCategory, preferUser: Boolean) {
        nearbyJob?.cancel()
        val fix = lastKnownLocation(context)
        nearbyJob = scope.launch {
            runNearbySearch(
                nearby, placeIndex, controller, category,
                user = fix?.let { it.latitude to it.longitude },
                packageBounds = mapPackage?.manifest?.bounds,
                placesReady = placesReady,
                preferUser = preferUser
            )
        }
    }
    var rerunAfterPermission by remember { mutableStateOf(0) }
    LaunchedEffect(rerunAfterPermission) {
        val c = nearby.category
        if (rerunAfterPermission > 0 && c != null) searchNearby(c, true)
    }
    DisposableEffect(controller) {
        controller.onNearbyTap = { i -> nearby.hits.getOrNull(i)?.let { onSelectPlace(it.place) } }
        controller.onUserMovedMap = { if (nearby.active) nearby.movedSinceSearch = true }
        onDispose { controller.onNearbyTap = null; controller.onUserMovedMap = null }
    }
    // a package change invalidates the pins
    LaunchedEffect(mapPackage?.manifest?.version) { if (nearby.active) { nearby.reset(); controller.clearNearby() } }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it }) { controller.startLocation(context); rerunAfterPermission++ } else controller.onPermissionDenied()
    }
    val onLocate = {
        if (controller.hasLocationPermission(context)) {
            controller.startLocation(context)
        } else {
            permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        MapLibreMapSurface(
            darkTheme = darkTheme,
            mapPackage = if (status is MapPackageStatus.Damaged) null else mapPackage,
            controller = controller,
            onLoadState = { loadState = it },
            modifier = Modifier.fillMaxSize()
        )
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    GlassSearchBar("جست‌وجو در نقشه", onOpenSearch, Modifier.weight(1f))
                    ProfileButton({ profileOpen = true })
                }
                Spacer(Modifier.height(10.dp))
                NearbyChipsRow(
                    nearby,
                    onPick = { c ->
                        if (nearby.category?.id == c.id) { nearbyJob?.cancel(); nearby.reset(); controller.clearNearby() }
                        else searchNearby(c, true)
                    },
                    onAll = onOpenExplore
                )
                SearchHerePill(
                    visible = nearby.active && nearby.movedSinceSearch && nearby.status != NearbyStatus.LOADING,
                    onClick = { nearby.category?.let { searchNearby(it, false) } },
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp)
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LocationNotice(controller.locationStatus)
                    if (mapPackage != null) AttributionChip(mapPackage)
                }
                if (mapPackage != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        GlassIconButton(Icons.Default.Add, "بزرگ‌نمایی", controller::zoomIn)
                        GlassIconButton(Icons.Default.Remove, "کوچک‌نمایی", controller::zoomOut)
                        CompassButton(controller)
                        GlassIconButton(Icons.Default.ZoomOutMap, "نمایش کل محدودهٔ نقشه", controller::fitPackage)
                        GlassIconButton(
                            Icons.Default.MyLocation,
                            "موقعیت من",
                            onLocate,
                            tint = if (controller.locationStatus == LocationStatus.TRACKING) MaterialTheme.colorScheme.primary else null
                        )
                    }
                }
            }
            if (selectedPlace != null) {
                SelectedPlaceCard(
                    place = selectedPlace,
                    saved = isSelectedSaved,
                    onToggleSaved = onToggleSelectedSaved,
                    onClose = onClearSelected,
                    onSetOrigin = routePlanner?.let { planner ->
                        { selectedPlace.latitude?.let { lat -> selectedPlace.longitude?.let { lon -> planner.setOrigin(selectedPlace.name, ir.bushehrnavigator.routing.RoutePoint(lat, lon)) } } }
                    },
                    onSetDestination = routePlanner?.let { planner ->
                        { selectedPlace.latitude?.let { lat -> selectedPlace.longitude?.let { lon -> planner.setDestination(selectedPlace.name, ir.bushehrnavigator.routing.RoutePoint(lat, lon)) } } }
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp)
                )
            }
            if (nearby.active && !(routePlanner != null && routePlanner.active)) {
                NearbyPanel(
                    nearby,
                    collapsed = selectedPlace != null,
                    onOpenPlace = onSelectPlace,
                    onClose = { nearbyJob?.cancel(); nearby.reset(); controller.clearNearby() },
                    onUseLocation = if (!controller.hasLocationPermission(context) || lastKnownLocation(context) == null) onLocate else null,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp)
                )
            }
            if (routePlanner != null && routePlanner.active) {
                RoutePanel(routePlanner, Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp))
            }
            Spacer(Modifier.height(10.dp))
            GlassSheet(
                expanded = sheetExpanded,
                onExpandedChange = { sheetExpanded = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 8.dp),
                peek = { SheetPeek(mapPackage, status, onOpenSearch) },
                detail = {
                    GlassDivider()
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("کشف مکان‌های اطراف", fontWeight = FontWeight.SemiBold)
                            Text("نیازمند لایهٔ مکان‌ها در بستهٔ نقشه", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = onOpenExplore) { Text("همه") }
                    }
                    TextButton(onClick = onOpenMapSettings) { Text("مدیریت نقشهٔ آفلاین") }
                    TextButton(onClick = onToggleGuidancePreview) {
                        Icon(Icons.Default.Navigation, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (showGuidancePreview) "بستن پیش‌نمایش مسیر" else "پیش‌نمایش نوار مسیریابی")
                    }
                }
            )
        }

        val versionName = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "؟" }
        ProfileMenuLayer(
            open = profileOpen, aboutOpen = aboutOpen, savedCount = savedCount,
            packageLine = mapPackage?.manifest?.let { (it.nameFa ?: it.name) + " · نسخهٔ " + it.version },
            versionName = versionName,
            attribution = mapPackage?.manifest?.license?.attribution ?: "OpenStreetMap contributors",
            onDismiss = { profileOpen = false },
            onSaved = { profileOpen = false; onOpenSaved() },
            onOfflineMaps = { profileOpen = false; onOpenMapSettings() },
            onSettings = { profileOpen = false; onOpenMapSettings() },
            onAbout = { aboutOpen = true },
            onCloseAbout = { aboutOpen = false; profileOpen = false }
        )

        if (problem != null) {
            ProblemCard(
                problem = problem,
                onOpenMapSettings = onOpenMapSettings,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp)
            )
        }

        AnimatedVisibility(
            visible = showGuidancePreview,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 82.dp, start = 12.dp, end = 12.dp),
            enter = if (quality.reduceMotion) {
                fadeIn(tween(120))
            } else {
                fadeIn(tween(240)) + slideInVertically(initialOffsetY = { -it / 5 }, animationSpec = tween(320)) + scaleIn(initialScale = 0.96f, animationSpec = tween(280))
            },
            exit = if (quality.reduceMotion) {
                fadeOut(tween(100))
            } else {
                fadeOut(tween(150)) + slideOutVertically(targetOffsetY = { -it / 7 }, animationSpec = tween(180))
            }
        ) {
            GlassGuidanceBanner(
                caption = "راهنمای مانور بعدی",
                instruction = "در تقاطع بعدی به راست بپیچید",
                detail = "نمونه نمایشی رابط؛ مسیریابی هنوز فعال نیست",
                distanceLabel = "فاصله تا مانور",
                distanceValue = "—",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SelectedPlaceCard(
    place: OfflinePlace,
    saved: Boolean,
    onToggleSaved: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onSetOrigin: (() -> Unit)? = null,
    onSetDestination: (() -> Unit)? = null
) {
    GlassPanel(modifier) {
        if (onSetOrigin != null && onSetDestination != null && place.latitude != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip("مسیر به اینجا", onSetDestination)
                GlassChip("شروع از اینجا", onSetOrigin)
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(place.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(
                    listOf(PlaceCategories.labelFa(place.categoryKey), place.city).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            GlassIconButton(
                if (saved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                if (saved) "حذف از ذخیره‌ها" else "ذخیرهٔ مکان",
                onToggleSaved
            )
            Spacer(Modifier.width(8.dp))
            GlassIconButton(Icons.Default.Close, "بستن", onClose)
        }
    }
}

@Composable
private fun SheetPeek(mapPackage: InstalledPackage?, status: MapPackageStatus?, onOpenSearch: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val (title, subtitle) = when {
        mapPackage != null -> {
            val manifest = mapPackage.manifest
            val coverage = when {
                manifest.coverageKind == CoverageKind.SAMPLE -> "نمونهٔ آزمایشی، بدون جاده و مکان"
                manifest.readiness == ir.bushehrnavigator.map.pack.ProductionReadiness.READY -> "پوشش استان"
                manifest.boundary.status == ir.bushehrnavigator.map.pack.BoundaryStatus.OPERATIONAL_OSM ->
                    "پوشش استان · مرز عملیاتی OSM"
                else -> "پوشش استان · مرز در انتظار تأیید GIS"
            }
            (manifest.nameFa ?: manifest.name) to "نسخهٔ ${manifest.version} · داده ${manifest.dataDate} · $coverage"
        }
        status is MapPackageStatus.Damaged -> "بستهٔ نقشه آسیب دیده است" to "از تنظیمات بررسی یا دوباره نصب کنید"
        status == null -> "در حال بررسی بستهٔ نقشه…" to "نقشهٔ آفلاین"
        else -> "بستهٔ نقشهٔ آفلاین نصب نشده" to "نقشه تا نصب بستهٔ معتبر نمایش داده نمی‌شود"
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (mapPackage != null) Icons.Default.Map else Icons.Default.WifiOff,
            null,
            tint = colors.primary,
            modifier = Modifier.size(28.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        TextButton(onClick = onOpenSearch) { Text("جست‌وجو") }
    }
}

@Composable
private fun AttributionChip(mapPackage: InstalledPackage) {
    val manifest = mapPackage.manifest
    val sample = if (manifest.coverageKind == CoverageKind.SAMPLE) " · نمونهٔ آزمایشی" else ""
    GlassSurface(shape = CircleShape, style = GlassStyle.Clear) {
        Text(
            manifest.license.attribution + sample,
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1
        )
    }
}

@Composable
private fun LocationNotice(status: LocationStatus) {
    val text = when (status) {
        LocationStatus.PERMISSION_DENIED -> "دسترسی به موقعیت داده نشد"
        LocationStatus.UNAVAILABLE -> "موقعیت در دسترس نیست؛ GPS را روشن کنید"
        else -> null
    } ?: return
    GlassSurface(shape = CircleShape, style = GlassStyle.Regular) {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelSmall)
    }
}

/** Separate composable so only the compass recomposes while the map rotates. */
@Composable
private fun CompassButton(controller: MapController) {
    val rotated = abs(controller.bearing) > 0.5
    AnimatedVisibility(visible = rotated, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
        GlassSurface(Modifier.size(48.dp), CircleShape, GlassStyle.Clear, onClick = controller::resetNorth, onClickLabel = "جهت شمال") {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Default.Explore,
                    contentDescription = "قطب‌نما",
                    modifier = Modifier.size(21.dp).graphicsLayer { rotationZ = -controller.bearing.toFloat() }
                )
            }
        }
    }
}

@Composable
private fun ProblemCard(problem: MapProblem, onOpenMapSettings: () -> Unit, modifier: Modifier = Modifier) {
    val (title, body) = when (problem) {
        MapProblem.NotInstalled -> "بستهٔ نقشهٔ آفلاین نصب نشده" to
            "برای دیدن نقشه یک بستهٔ معتبر لازم است. به‌جای نقشه، داده‌ای ساختگی نشان داده نمی‌شود."
        is MapProblem.Damaged -> "بستهٔ نقشه آسیب دیده است" to
            "${problem.issueCount} مشکل در بسته پیدا شد. بسته را بررسی یا دوباره نصب کنید."
        is MapProblem.RenderFailed -> "نمایش نقشه ناموفق بود" to problem.message
    }
    GlassPanel(modifier.fillMaxWidth(), GlassStyle.Prominent) {
        Icon(Icons.Default.WifiOff, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
        Spacer(Modifier.height(8.dp))
        Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onOpenMapSettings) { Text("مدیریت نقشهٔ آفلاین") }
    }
}


@Composable
private fun RoutePanel(planner: ir.bushehrnavigator.routing.RoutePlanner, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var notice by remember { mutableStateOf<String?>(null) }
    val state = planner.state
    GlassPanel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("مسیریابی آفلاین", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            GlassIconButton(Icons.Default.SwapVert, "جابه‌جایی مبدأ و مقصد", planner::swap)
            Spacer(Modifier.width(8.dp))
            GlassIconButton(Icons.Default.Close, "بستن مسیر", planner::clear)
        }
        Spacer(Modifier.height(6.dp))
        Text("مبدأ: ${planner.origin?.label ?: "انتخاب نشده"}", style = MaterialTheme.typography.bodyMedium)
        Text("مقصد: ${planner.destination?.label ?: "انتخاب نشده"}", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassChip(
                if (planner.pickMode == ir.bushehrnavigator.routing.PickMode.ORIGIN) "نگه‌داشتن روی نقشه: مبدأ ✓" else "انتخاب مبدأ از نقشه",
                { planner.pickMode = ir.bushehrnavigator.routing.PickMode.ORIGIN }
            )
            GlassChip(
                if (planner.pickMode == ir.bushehrnavigator.routing.PickMode.DESTINATION) "نگه‌داشتن روی نقشه: مقصد ✓" else "انتخاب مقصد از نقشه",
                { planner.pickMode = ir.bushehrnavigator.routing.PickMode.DESTINATION }
            )
            GlassChip("آخرین موقعیت من", onClick = {
                val fix = lastKnownLocation(context)
                if (fix == null) notice = "موقعیتی در دسترس نیست؛ دسترسی موقعیت و GPS را بررسی کنید."
                else { notice = null; planner.setOrigin("آخرین موقعیت من", ir.bushehrnavigator.routing.RoutePoint(fix.latitude, fix.longitude)) }
            })
        }
        notice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(8.dp))
        when (state) {
            ir.bushehrnavigator.routing.RouteUiState.Idle ->
                Text("مبدأ و مقصد را انتخاب کنید؛ روی نقشه نگه دارید یا از کارت مکان استفاده کنید.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ir.bushehrnavigator.routing.RouteUiState.Computing -> Text("در حال محاسبهٔ مسیر روی گوشی…", fontWeight = FontWeight.SemiBold)
            is ir.bushehrnavigator.routing.RouteUiState.Failed ->
                Text(ir.bushehrnavigator.routing.RouteFormat.failure(state.failure), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
            is ir.bushehrnavigator.routing.RouteUiState.Ready -> {
                val route = state.route
                Text(
                    ir.bushehrnavigator.routing.RouteFormat.distance(route.distanceMeters) + " · " + ir.bushehrnavigator.routing.RouteFormat.duration(route.durationSeconds),
                    fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium
                )
                Text("محاسبه روی گوشی، بدون اینترنت · ${ir.bushehrnavigator.routing.RouteFormat.digits(state.elapsedMs.toInt().toString())} میلی‌ثانیه", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.heightIn(max = 190.dp).verticalScroll(rememberScrollState()).padding(top = 6.dp)) {
                    route.maneuvers.forEachIndexed { i, m ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Text(ir.bushehrnavigator.routing.RouteFormat.digits("${i + 1}"), Modifier.width(30.dp), color = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f)) {
                                Text(ir.bushehrnavigator.routing.RouteFormat.maneuver(m), style = MaterialTheme.typography.bodyMedium)
                                if (m.lengthMeters > 0) Text(ir.bushehrnavigator.routing.RouteFormat.distance(m.lengthMeters), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One-shot last known position from the platform (no live tracking, no Play Services). Null without permission or a fix. */
@android.annotation.SuppressLint("MissingPermission")
internal fun lastKnownLocation(context: android.content.Context): android.location.Location? {
    val granted = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
        androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
    if (!granted) return null
    val manager = context.getSystemService(android.content.Context.LOCATION_SERVICE) as? android.location.LocationManager ?: return null
    return listOf(android.location.LocationManager.GPS_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER, android.location.LocationManager.PASSIVE_PROVIDER)
        .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
}
