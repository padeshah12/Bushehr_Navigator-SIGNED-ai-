package ir.bushehrnavigator

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ir.bushehrnavigator.data.OfflinePlace
import ir.bushehrnavigator.data.ExploreItem
import ir.bushehrnavigator.data.OfflinePlaceIndex
import ir.bushehrnavigator.data.PlaceCategories
import ir.bushehrnavigator.data.PlaceImport
import ir.bushehrnavigator.data.SavedPlace
import ir.bushehrnavigator.data.SavedPlacesCodec
import androidx.compose.foundation.clickable
import ir.bushehrnavigator.ui.glass.GlassChip
import ir.bushehrnavigator.ui.glass.GlassDivider
import ir.bushehrnavigator.ui.glass.GlassDock
import ir.bushehrnavigator.ui.glass.GlassDockItem
import ir.bushehrnavigator.ui.glass.GlassGuidanceBanner
import ir.bushehrnavigator.ui.glass.GlassHost
import ir.bushehrnavigator.ui.glass.GlassIconButton
import ir.bushehrnavigator.ui.glass.GlassInset
import ir.bushehrnavigator.ui.glass.GlassPanel
import ir.bushehrnavigator.ui.glass.GlassSearchBar
import ir.bushehrnavigator.ui.glass.GlassSearchField
import ir.bushehrnavigator.ui.glass.GlassSheet
import ir.bushehrnavigator.ui.glass.GlassStyle
import ir.bushehrnavigator.ui.glass.GlassSurface
import ir.bushehrnavigator.ui.glass.LocalGlassQuality
import ir.bushehrnavigator.ui.map.MapPackageManager
import ir.bushehrnavigator.ui.map.OfflineMapScreen
import ir.bushehrnavigator.ui.map.OfflineMapsPanel
import ir.bushehrnavigator.ui.theme.BushehrNavigatorTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class AppTab(val label: String) {
    MAP("نقشه"), SEARCH("جست‌وجو"), EXPLORE("اکتشاف"), SAVED("ذخیره‌ها"), SETTINGS("تنظیمات")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        org.maplibre.android.MapLibre.getInstance(this)
        setContent { BushehrNavigatorRoot() }
    }
}

@Composable
private fun BushehrNavigatorRoot() {
    // null means "follow the system"; the Settings switch stores an explicit choice.
    var darkOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val darkMode = darkOverride ?: isSystemInDarkTheme()
    BushehrNavigatorTheme(darkTheme = darkMode) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            GlassHost {
                BushehrNavigatorApp(darkMode = darkMode, onDarkModeChange = { darkOverride = it })
            }
        }
    }
}

@Composable
private fun BushehrNavigatorApp(darkMode: Boolean, onDarkModeChange: (Boolean) -> Unit) {
    var selectedTab by rememberSaveable { mutableStateOf(AppTab.MAP) }
    val context = LocalContext.current
    val index = remember { OfflinePlaceIndex(context) }
    val preferences = remember { context.getSharedPreferences("bushehr_navigator", 0) }
    var query by rememberSaveable { mutableStateOf("") }
    var showGuidancePreview by rememberSaveable { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<OfflinePlace>>(emptyList()) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(SavedPlacesCodec.decode(preferences.getString(SAVED_KEY, null))) }
    var selectedPlace by remember { mutableStateOf<OfflinePlace?>(null) }
    var categoryTitle by rememberSaveable { mutableStateOf<String?>(null) }
    // null while the package's places are being read into the index
    var placeCount by remember { mutableStateOf<Int?>(null) }
    var categoryCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }

    val mapPackages = remember { MapPackageManager(context) }
    LaunchedEffect(mapPackages) { mapPackages.refresh() }
    val routePlanner = remember { ir.bushehrnavigator.routing.RoutePlanner(context) }
    DisposableEffect(routePlanner) { onDispose { routePlanner.close() } }

    // Debug builds only: `am start --es dbg_query <text>` opens the search tab with that query
    // (adb cannot type Persian). Release builds ignore it.
    LaunchedEffect(Unit) {
        val debuggable = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val intent = (context as? android.app.Activity)?.intent
        if (debuggable && intent?.hasExtra("dbg_query") == true) {
            query = intent.getStringExtra("dbg_query").orEmpty()
            selectedTab = AppTab.SEARCH
        }
    }

    val readyPackage = mapPackages.readyPackage
    // Recompute the route whenever the endpoints or the installed package change (all on the device, no network).
    LaunchedEffect(routePlanner.origin, routePlanner.destination, readyPackage?.manifest?.version, readyPackage?.manifest?.layers?.routingGraph?.sha256) {
        routePlanner.compute(readyPackage)
    }
    LaunchedEffect(routePlanner.state) {
        val state = routePlanner.state
        val intent = (context as? android.app.Activity)?.intent
        val debuggable = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (debuggable && intent?.hasExtra("dbg_route_dump") == true) {
            when (state) {
                is ir.bushehrnavigator.routing.RouteUiState.Ready -> android.util.Log.i(
                    "ROUTE_RESULT",
                    "OK km=${state.route.distanceMeters / 1000.0} min=${state.route.durationSeconds / 60.0} maneuvers=${state.route.maneuvers.size} ms=${state.elapsedMs} " +
                        "first=${state.route.maneuvers.firstOrNull()?.type} last=${state.route.maneuvers.lastOrNull()?.type}"
                )
                is ir.bushehrnavigator.routing.RouteUiState.Failed -> android.util.Log.i("ROUTE_RESULT", "FAILED kind=${state.failure.kind} detail=${state.failure.detail}")
                else -> Unit
            }
        }
    }
    // Debug builds only: route endpoints from intent extras (adb cannot type Persian): dbg_route_from_q / dbg_route_to_q resolve the
    // first search result; dbg_route_from_ll / dbg_route_to_ll take "lat,lon". dbg_route_batch runs files/route-batch.json.
    LaunchedEffect(placeCount, readyPackage?.manifest?.version) {
        val debuggable = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val intent = (context as? android.app.Activity)?.intent ?: return@LaunchedEffect
        if (!debuggable) return@LaunchedEffect
        fun ll(key: String): ir.bushehrnavigator.routing.RoutePoint? = intent.getStringExtra(key)?.split(',')?.let {
            if (it.size == 2) ir.bushehrnavigator.routing.RoutePoint(it[0].trim().toDouble(), it[1].trim().toDouble()) else null
        }
        suspend fun resolve(qKey: String): ir.bushehrnavigator.routing.RouteEndpoint? {
            val q = intent.getStringExtra(qKey) ?: return null
            val hit = withContext(Dispatchers.IO) { index.search(q).firstOrNull { it.latitude != null && it.longitude != null } } ?: return null
            return ir.bushehrnavigator.routing.RouteEndpoint(hit.name, ir.bushehrnavigator.routing.RoutePoint(hit.latitude!!, hit.longitude!!))
        }
        if ((placeCount ?: 0) > 0) {
            val from = resolve("dbg_route_from_q") ?: ll("dbg_route_from_ll")?.let { ir.bushehrnavigator.routing.RouteEndpoint("نقطهٔ ${it.latitude},${it.longitude}", it) }
            val to = resolve("dbg_route_to_q") ?: ll("dbg_route_to_ll")?.let { ir.bushehrnavigator.routing.RouteEndpoint("نقطهٔ ${it.latitude},${it.longitude}", it) }
            if (from != null) routePlanner.setOrigin(from.label, from.point)
            if (to != null) routePlanner.setDestination(to.label, to.point)
            if (from != null || to != null) selectedTab = AppTab.MAP
        }
    }
    // Debug only, its own effect: the effect above restarts whenever placeCount changes, which would cancel a running batch.
    LaunchedEffect(readyPackage?.manifest?.version) {
        val debuggable = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val intent = (context as? android.app.Activity)?.intent ?: return@LaunchedEffect
        val pkg = readyPackage ?: return@LaunchedEffect
        if (debuggable && intent.hasExtra("dbg_route_batch") && !intent.getBooleanExtra("dbg_batch_started", false)) {
            intent.putExtra("dbg_batch_started", true)
            ir.bushehrnavigator.routing.debug.RouteBatchRunner.run(context, routePlanner, pkg)
        }
    }
    LaunchedEffect(readyPackage?.manifest?.version, readyPackage?.manifest?.layers?.places?.sha256) {
        placeCount = null
        try {
            withContext(Dispatchers.IO) {
                placeCount = PlaceImport.ensureImported(context, index, readyPackage)
                categoryCounts = index.countsByCategory()
            }
        } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            placeCount = 0
            searchError = error.localizedMessage ?: "خطا در خواندن مکان‌های بسته"
        }
    }

    DisposableEffect(index) { onDispose { index.close() } }

    LaunchedEffect(query, selectedTab, categoryTitle, placeCount) {
        val item = categoryTitle?.let { title -> PlaceCategories.groups.flatMap { it.items }.firstOrNull { it.titleFa == title } }
        if (selectedTab == AppTab.SEARCH && (query.isNotBlank() || item != null) && (placeCount ?: 0) > 0) {
            try {
                results = withContext(Dispatchers.IO) {
                    if (item != null && query.isBlank()) index.searchCategory(item.keys) else index.search(query)
                }
                searchError = null
            } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
                throw cancelled // a newer query replaced this one: not an error to show
            } catch (error: Exception) {
                results = emptyList()
                searchError = error.localizedMessage ?: "خطا در جست‌وجوی آفلاین"
            }
        } else {
            results = emptyList()
            searchError = null
        }
    }

    fun toggleSaved(place: OfflinePlace) {
        val item = SavedPlace.from(place) ?: return
        saved = SavedPlacesCodec.toggle(saved, item)
        preferences.edit().putString(SAVED_KEY, SavedPlacesCodec.encode(saved)).apply()
    }

    fun openOnMap(place: OfflinePlace) {
        selectedPlace = place
        selectedTab = AppTab.MAP
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)) {
                GlassDock(Modifier.fillMaxWidth()) {
                    AppTab.entries.forEach { tab ->
                        val icon = when (tab) {
                            AppTab.MAP -> Icons.Default.Map
                            AppTab.SEARCH -> Icons.Default.Search
                            AppTab.EXPLORE -> Icons.Default.Explore
                            AppTab.SAVED -> Icons.Default.BookmarkBorder
                            AppTab.SETTINGS -> Icons.Default.Settings
                        }
                        GlassDockItem(
                            selected = selectedTab == tab,
                            label = tab.label,
                            icon = icon,
                            onClick = { selectedTab = tab }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))))
                .padding(padding)
        ) {
            Column(Modifier.fillMaxSize()) {
                if (selectedTab != AppTab.MAP) {
                    Column(Modifier.padding(horizontal = 20.dp)) { AppHeader(selectedTab) }
                }
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        (fadeIn(tween(230)) + scaleIn(initialScale = 0.985f, animationSpec = tween(230)))
                            .togetherWith(fadeOut(tween(130)))
                    },
                    label = "maps-tab-transition"
                ) { tab ->
                    when (tab) {
                        AppTab.MAP -> OfflineMapScreen(
                            darkTheme = darkMode,
                            mapPackages = mapPackages,
                            onOpenSearch = { selectedTab = AppTab.SEARCH },
                            onOpenExplore = { selectedTab = AppTab.EXPLORE },
                            onOpenMapSettings = { selectedTab = AppTab.SETTINGS },
                            showGuidancePreview = showGuidancePreview,
                            onToggleGuidancePreview = { showGuidancePreview = !showGuidancePreview },
                            selectedPlace = selectedPlace,
                            isSelectedSaved = selectedPlace?.let { sel -> SavedPlace.from(sel)?.let { s -> saved.any { it.id == s.id } } } == true,
                            onToggleSelectedSaved = { selectedPlace?.let(::toggleSaved) },
                            onClearSelected = { selectedPlace = null },
                            routePlanner = routePlanner,
                            placeIndex = index,
                            placesReady = (placeCount ?: 0) > 0,
                            savedCount = saved.size,
                            onOpenSaved = { selectedTab = AppTab.SAVED },
                            onSelectPlace = { selectedPlace = it }
                        )
                        AppTab.SEARCH -> SearchScreen(
                            query = query,
                            onQueryChange = { query = it; categoryTitle = null },
                            categoryTitle = categoryTitle,
                            onClearCategory = { categoryTitle = null },
                            results = results,
                            savedIds = saved.map { it.id }.toSet(),
                            placeCount = placeCount,
                            error = searchError,
                            onOpen = ::openOnMap,
                            onToggleSaved = ::toggleSaved
                        )
                        AppTab.EXPLORE -> ExploreScreen(placeCount, categoryCounts) { item ->
                            query = ""
                            categoryTitle = item.titleFa
                            selectedTab = AppTab.SEARCH
                        }
                        AppTab.SAVED -> SavedScreen(
                            saved = saved,
                            onOpen = { openOnMap(it.toPlace()) },
                            onRemove = { item ->
                                saved = saved.filterNot { it.id == item.id }
                                preferences.edit().putString(SAVED_KEY, SavedPlacesCodec.encode(saved)).apply()
                            }
                        )
                        AppTab.SETTINGS -> SettingsScreen(darkMode, onDarkModeChange, mapPackages)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppHeader(tab: AppTab) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Text("BUSHEHR NAVIGATOR", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(tab.label, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        GlassSurface(shape = CircleShape, style = GlassStyle.Clear) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                Spacer(Modifier.width(6.dp))
                Text("OFFLINE FIRST", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SearchScreen(
    query: String,
    onQueryChange: (String) -> Unit,
    categoryTitle: String?,
    onClearCategory: () -> Unit,
    results: List<OfflinePlace>,
    savedIds: Set<String>,
    placeCount: Int?,
    error: String?,
    onOpen: (OfflinePlace) -> Unit,
    onToggleSaved: (OfflinePlace) -> Unit
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        GlassSearchField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = "نام شهر، روستا، خیابان یا مکان…",
            modifier = Modifier.fillMaxWidth()
        )
        if (categoryTitle != null) {
            Spacer(Modifier.height(8.dp))
            GlassChip("اکتشاف: $categoryTitle  ✕", onClearCategory)
        }
        Spacer(Modifier.height(14.dp))
        when {
            error != null -> GlassPanel(Modifier.fillMaxWidth()) { Text(error, color = MaterialTheme.colorScheme.error) }
            placeCount == null -> GlassPanel(Modifier.fillMaxWidth()) {
                Text("در حال آماده‌سازی مکان‌ها…", fontWeight = FontWeight.Bold)
                Text("برای نخستین اجرا چند ثانیه طول می‌کشد.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            placeCount == 0 -> GlassPanel(Modifier.fillMaxWidth()) {
                Text("مکان‌ها در بستهٔ نقشه نیست", fontWeight = FontWeight.Bold)
                Text("بستهٔ نصب‌شده لایهٔ مکان‌ها ندارد؛ جست‌وجو بدون آن ممکن نیست.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            query.isBlank() && categoryTitle == null -> GlassPanel(Modifier.fillMaxWidth()) {
                Text("جست‌وجوی آفلاین", fontWeight = FontWeight.Bold)
                Text("$placeCount مکان نام‌دار از OpenStreetMap روی گوشی ذخیره شده است؛ جست‌وجو اینترنت نمی‌خواهد.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            results.isEmpty() -> GlassPanel(Modifier.fillMaxWidth()) {
                Text("نتیجه‌ای پیدا نشد", fontWeight = FontWeight.Bold)
                Text("در داده‌های OpenStreetMap این استان مکانی با این نام ثبت نشده است.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(results, key = { "${it.osmId}|${it.name}|${it.categoryKey}|${it.latitude}" }) { place ->
                    val savedHere = SavedPlace.from(place)?.id in savedIds
                    PlaceResultCard(place, savedHere, { onOpen(place) }) { onToggleSaved(place) }
                }
            }
        }
    }
}

@Composable
private fun PlaceResultCard(place: OfflinePlace, isSaved: Boolean, onOpen: () -> Unit, onToggleSaved: () -> Unit) {
    GlassPanel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable(onClick = onOpen), verticalAlignment = Alignment.CenterVertically) {
                GlassSurface(shape = CircleShape, style = GlassStyle.Clear) {
                    Icon(Icons.Default.Navigation, null, modifier = Modifier.padding(12.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(place.name, fontWeight = FontWeight.SemiBold)
                    Text(
                        listOf(PlaceCategories.labelFa(place.categoryKey), place.city).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(onClick = onToggleSaved) {
                Icon(if (isSaved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder, contentDescription = if (isSaved) "حذف از ذخیره‌ها" else "ذخیره مکان")
            }
        }
    }
}

@Composable
private fun ExploreScreen(placeCount: Int?, counts: Map<String, Int>, onItemSelected: (ExploreItem) -> Unit) {
    LazyColumn(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                if (placeCount == null) "در حال آماده‌سازی مکان‌ها…" else "مکان‌ها را کشف کن؛ عدد کنار هر مورد تعداد مکان‌های ثبت‌شده در داده‌های آفلاین است.",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(PlaceCategories.groups) { group ->
            GlassPanel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassSurface(shape = CircleShape, style = GlassStyle.Clear) {
                        Icon(Icons.Default.Category, null, modifier = Modifier.padding(10.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(group.titleFa, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(10.dp))
                group.items.forEach { item ->
                    val count = item.keys.sumOf { counts[it] ?: 0 }
                    GlassInset(
                        Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        onClick = { if (count > 0) onItemSelected(item) }
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 11.dp, horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Explore, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(item.titleFa, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                            Text(
                                if (count > 0) "$count" else "بدون داده",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedScreen(saved: List<SavedPlace>, onOpen: (SavedPlace) -> Unit, onRemove: (SavedPlace) -> Unit) {
    if (saved.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            GlassPanel(Modifier.fillMaxWidth()) {
                Icon(Icons.Default.BookmarkBorder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
                Spacer(Modifier.height(10.dp))
                Text("هنوز مکانی ذخیره نکرده‌ای", fontWeight = FontWeight.Bold)
                Text("مکان‌های موردعلاقه‌ات بعد از ذخیره در اینجا نمایش داده می‌شوند.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(saved, key = { it.id }) { item ->
                GlassPanel(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).clickable { onOpen(item) }, verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Bookmark, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.name, fontWeight = FontWeight.Medium)
                                Text(
                                    listOf(PlaceCategories.labelFa(item.categoryKey), item.city).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        TextButton(onClick = { onRemove(item) }) { Text("حذف") }
                    }
                }
            }
        }
    }
}

private const val SAVED_KEY = "saved_places_v2"

@Composable
private fun SettingsScreen(darkMode: Boolean, onDarkModeChange: (Boolean) -> Unit, mapPackages: MapPackageManager) {
    LazyColumn(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GlassPanel(Modifier.fillMaxWidth()) {
                Text("ظاهر برنامه", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("حالت تاریک", fontWeight = FontWeight.SemiBold)
                        Text("تغییر ظاهر برنامه", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = darkMode, onCheckedChange = onDarkModeChange)
                }
            }
        }
        item { OfflineMapsPanel(mapPackages, Modifier.fillMaxWidth()) }
        item {
            GlassPanel(Modifier.fillMaxWidth()) {
                Text("مسیریابی", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                SettingLine("مسیریابی خودرو", "در دست توسعه")
                SettingLine("راهنمای صوتی", "زبان هدف: انگلیسی")
            }
        }
        item {
            GlassPanel(Modifier.fillMaxWidth()) {
                Text("درباره برنامه", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                SettingLine("نسخه", "0.1.1 آزمایشی")
                SettingLine("جست‌وجو", "زیرساخت آماده؛ داده استان در انتظار ورود")
            }
        }
    }
}

@Composable
private fun SettingLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
