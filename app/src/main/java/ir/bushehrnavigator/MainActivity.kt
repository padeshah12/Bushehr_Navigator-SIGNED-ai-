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
import ir.bushehrnavigator.data.OfflinePlaceIndex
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

private data class PlaceCategory(val title: String, val items: List<String>)

private val placeCategories = listOf(
    PlaceCategory("Shopping", listOf("Groceries", "Shopping Centers", "Electronics", "Beauty Supplies", "Sporting Goods", "Convenience Stores", "Home & Garden", "Apparel")),
    PlaceCategory("Things to do", listOf("Parks", "Gyms", "Arts & Attractions", "Nightlife", "Libraries", "Museums", "Movies", "Live Music")),
    PlaceCategory("Food & Drink", listOf("Restaurants", "Cafés", "Takeout", "Delivery")),
    PlaceCategory("Services", listOf("Hotels", "Gas Stations", "Beauty Salons", "Hospitals & Clinics", "Car Rental", "Car Wash", "Dry Cleaning", "EV Charging Stations", "Pharmacies", "Parking", "Mail & Shipping"))
)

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
    var savedNames by remember { mutableStateOf(preferences.getStringSet("saved_places", emptySet()).orEmpty().toSet()) }

    val mapPackages = remember { MapPackageManager(context) }
    LaunchedEffect(mapPackages) { mapPackages.refresh() }

    DisposableEffect(index) { onDispose { index.close() } }

    LaunchedEffect(query, selectedTab) {
        if (selectedTab == AppTab.SEARCH && query.isNotBlank()) {
            try {
                results = withContext(Dispatchers.IO) { index.search(query) }
                searchError = null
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
        val updated = savedNames.toMutableSet()
        if (place.name in updated) updated.remove(place.name) else updated.add(place.name)
        savedNames = updated
        preferences.edit().putStringSet("saved_places", updated).apply()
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
                            onToggleGuidancePreview = { showGuidancePreview = !showGuidancePreview }
                        )
                        AppTab.SEARCH -> SearchScreen(query, { query = it }, results, savedNames, searchError, ::toggleSaved)
                        AppTab.EXPLORE -> ExploreScreen { selected ->
                            query = selected
                            selectedTab = AppTab.SEARCH
                        }
                        AppTab.SAVED -> SavedScreen(savedNames) { name ->
                            val updated = savedNames - name
                            savedNames = updated
                            preferences.edit().putStringSet("saved_places", updated).apply()
                        }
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
    results: List<OfflinePlace>,
    savedNames: Set<String>,
    error: String?,
    onToggleSaved: (OfflinePlace) -> Unit
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        GlassSearchField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = "نام شهر، روستا، خیابان یا مکان…",
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(14.dp))
        when {
            error != null -> GlassPanel(Modifier.fillMaxWidth()) { Text(error, color = MaterialTheme.colorScheme.error) }
            query.isBlank() -> GlassPanel(Modifier.fillMaxWidth()) {
                Text("جست‌وجوی آفلاین", fontWeight = FontWeight.Bold)
                Text("جست‌وجو روی داده‌های ذخیره‌شده در گوشی انجام می‌شود.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            results.isEmpty() -> GlassPanel(Modifier.fillMaxWidth()) {
                Text("نتیجه‌ای پیدا نشد", fontWeight = FontWeight.Bold)
                Text("داده‌های واقعی مکان‌های استان هنوز به این نسخه وارد نشده‌اند.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(results, key = { "${it.name}|${it.category}|${it.latitude}" }) { place ->
                    PlaceResultCard(place, place.name in savedNames) { onToggleSaved(place) }
                }
            }
        }
    }
}

@Composable
private fun PlaceResultCard(place: OfflinePlace, isSaved: Boolean, onToggleSaved: () -> Unit) {
    GlassPanel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassSurface(shape = CircleShape, style = GlassStyle.Clear) {
                Icon(Icons.Default.Navigation, null, modifier = Modifier.padding(12.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(place.name, fontWeight = FontWeight.SemiBold)
                Text(listOf(place.category, place.city).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onToggleSaved) {
                Icon(if (isSaved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder, contentDescription = if (isSaved) "حذف از ذخیره‌ها" else "ذخیره مکان")
            }
        }
    }
}

@Composable
private fun ExploreScreen(onCategorySelected: (String) -> Unit) {
    LazyColumn(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("مکان‌ها را کشف کن", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(placeCategories) { category ->
            GlassPanel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassSurface(shape = CircleShape, style = GlassStyle.Clear) {
                        Icon(Icons.Default.Category, null, modifier = Modifier.padding(10.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(category.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(10.dp))
                category.items.forEach { item ->
                    GlassInset(
                        Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        onClick = { onCategorySelected(item) }
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 11.dp, horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Explore, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(item, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                            Text("‹", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedScreen(names: Set<String>, onRemove: (String) -> Unit) {
    if (names.isEmpty()) {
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
            items(names.toList(), key = { it }) { name ->
                GlassPanel(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Bookmark, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text(name, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        TextButton(onClick = { onRemove(name) }) { Text("حذف") }
                    }
                }
            }
        }
    }
}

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
