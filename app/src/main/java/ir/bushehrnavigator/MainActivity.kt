package ir.bushehrnavigator

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ir.bushehrnavigator.data.OfflinePlace
import ir.bushehrnavigator.data.OfflinePlaceIndex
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
        setContent { BushehrNavigatorRoot() }
    }
}

@Composable
private fun BushehrNavigatorRoot() {
    var darkMode by rememberSaveable { mutableStateOf(false) }
    BushehrNavigatorTheme(darkTheme = darkMode) {
        androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            BushehrNavigatorApp(darkMode = darkMode, onDarkModeChange = { darkMode = it })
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
            GlassBottomNavigation(selectedTab = selectedTab, onSelect = { selectedTab = it })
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
                        AppTab.MAP -> OfflineMapScreen(onOpenSearch = { selectedTab = AppTab.SEARCH }, onOpenExplore = { selectedTab = AppTab.EXPLORE }, showGuidancePreview = showGuidancePreview, onToggleGuidancePreview = { showGuidancePreview = !showGuidancePreview })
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
                        AppTab.SETTINGS -> SettingsScreen(darkMode, onDarkModeChange)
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
        GlassMaterial(shape = CircleShape) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                Spacer(Modifier.width(6.dp))
                Text("OFFLINE FIRST", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun GlassMaterial(
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(28.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.975f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "glass-press-scale"
    )
    val transition = rememberInfiniteTransition(label = "glass-light")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(5200), repeatMode = RepeatMode.Reverse),
        label = "glass-light-phase"
    )
    val surface = MaterialTheme.colorScheme.surface
    val accent = MaterialTheme.colorScheme.primary
    val glassFill = Brush.linearGradient(
        colors = listOf(
            surface.copy(alpha = 0.88f),
            accent.copy(alpha = 0.105f),
            surface.copy(alpha = 0.76f),
            Color.White.copy(alpha = 0.18f)
        ),
        start = Offset(0f, 0f),
        end = Offset(760f, 980f)
    )
    val glassEdge = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.88f),
            accent.copy(alpha = 0.38f),
            MaterialTheme.colorScheme.outline.copy(alpha = 0.16f),
            Color.White.copy(alpha = 0.56f)
        ),
        start = Offset(phase * 620f, 0f),
        end = Offset(phase * 620f + 520f, 900f)
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .shadow(
                if (pressed) 10.dp else 22.dp,
                shape,
                ambientColor = accent.copy(alpha = if (pressed) 0.20f else 0.15f),
                spotColor = Color.Black.copy(alpha = if (pressed) 0.10f else 0.20f)
            )
            .clip(shape)
            .background(glassFill)
            .border(1.dp, glassEdge, shape)
            .then(
                if (onClick != null) Modifier.clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                ) else Modifier
            )
    ) {
        Box(
            Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .height(1.dp)
                .background(Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.92f), accent.copy(alpha = 0.20f), Color.Transparent)))
        )
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(150.dp)
                .background(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.25f), accent.copy(alpha = 0.07f), Color.Transparent)))
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(30.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.055f), Color.White.copy(alpha = 0.09f))))
        )
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.72f)
                .height(1.dp)
                .background(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.62f), Color.Transparent)))
        )
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .width(54.dp)
                .fillMaxSize()
                .graphicsLayer { translationX = (phase * 520f) - 260f }
                .background(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.10f), Color.Transparent)))
        )
        content()
    }
}

@Composable
private fun GlassPanel(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    GlassMaterial(modifier, RoundedCornerShape(30.dp)) {
        Column(
            Modifier
                .animateContentSize(animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow))
                .padding(16.dp),
            content = content
        )
    }
}

@Composable
private fun GlassBottomNavigation(selectedTab: AppTab, onSelect: (AppTab) -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        GlassMaterial(
            Modifier.fillMaxWidth(),
            RoundedCornerShape(30.dp)
        ) {
            Row(Modifier.padding(horizontal = 5.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                AppTab.values().forEach { tab ->
                    val icon = when (tab) {
                        AppTab.MAP -> Icons.Default.Map
                        AppTab.SEARCH -> Icons.Default.Search
                        AppTab.EXPLORE -> Icons.Default.Explore
                        AppTab.SAVED -> Icons.Default.BookmarkBorder
                        AppTab.SETTINGS -> Icons.Default.Settings
                    }
                    val selected = selectedTab == tab
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.12f else 1f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                        label = "tab-icon-scale"
                    )
                    GlassMaterial(
                        Modifier.weight(1f),
                        RoundedCornerShape(23.dp),
                        onClick = { onSelect(tab) }
                    ) {
                        Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                icon,
                                tab.label,
                                modifier = Modifier.graphicsLayer { scaleX = iconScale; scaleY = iconScale }.size(21.dp),
                                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                tab.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineMapScreen(onOpenSearch: () -> Unit, onOpenExplore: () -> Unit, showGuidancePreview: Boolean, onToggleGuidancePreview: () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    GlassMaterial(
                        Modifier.weight(1f),
                        RoundedCornerShape(25.dp),
                        onClick = onOpenSearch
                    ) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Search, null, modifier = Modifier.size(21.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(10.dp))
                            Text("جست‌وجو در نقشه", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Icon(Icons.Default.Tune, "فیلترها", modifier = Modifier.size(19.dp))
                        }
                    }
                    GlassIconButton(Icons.Default.Category, "دسته‌بندی مکان‌ها", onOpenExplore)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("غذا و نوشیدنی", "پمپ بنزین", "پارکینگ").forEach { label ->
                        GlassMaterial(shape = CircleShape, onClick = onOpenExplore) {
                        Text(label, Modifier.padding(horizontal = 15.dp, vertical = 9.dp), style = MaterialTheme.typography.labelMedium)
                    }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    GlassIconButton(Icons.Default.MyLocation, "موقعیت من", {})
                    GlassIconButton(Icons.Default.Explore, "جهت‌یاب", {})
                }
            }
            GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.WifiOff, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("نقشهٔ بوشهر", fontWeight = FontWeight.Bold)
                        Text("بستهٔ نقشهٔ آفلاین نصب نشده", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = onOpenSearch) { Text("جست‌وجو") }
                }
                DividerGlass()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text("کشف مکان‌های اطراف", fontWeight = FontWeight.SemiBold)
                        Text("شهرها، روستاها و جاذبه‌های استان", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = onOpenExplore) { Text("همه") }
                }
                TextButton(onClick = onToggleGuidancePreview) {
                    Icon(Icons.Default.Navigation, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (showGuidancePreview) "بستن پیش‌نمایش مسیر" else "پیش‌نمایش نوار مسیریابی")
                }
            }
        }
        AnimatedVisibility(
            visible = showGuidancePreview,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 82.dp, start = 12.dp, end = 12.dp),
            enter = fadeIn(tween(240)) + slideInVertically(initialOffsetY = { -it / 5 }, animationSpec = tween(320)) + scaleIn(initialScale = 0.96f, animationSpec = tween(280)),
            exit = fadeOut(tween(150)) + slideOutVertically(targetOffsetY = { -it / 7 }, animationSpec = tween(180))
        ) {
            GuidancePreviewOverlay(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun GlassIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    GlassMaterial(Modifier.size(48.dp), CircleShape, onClick = onClick) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(21.dp))
        }
    }
}

@Composable
private fun DividerGlass() {
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outline.copy(alpha = 0.18f)))
}

@Composable
private fun GuidancePreviewOverlay(modifier: Modifier = Modifier) {
    GlassPanel(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassMaterial(shape = CircleShape) {
                Box(Modifier.padding(11.dp)) {
                    Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("راهنمای مانور بعدی", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Text("در تقاطع بعدی به راست بپیچید", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("نمونه نمایشی رابط؛ مسیریابی هنوز فعال نیست", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("فاصله تا مانور", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("—", fontWeight = FontWeight.Bold)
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
    Column(Modifier.fillMaxSize()) {
        GlassMaterial(Modifier.fillMaxWidth(), RoundedCornerShape(26.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth().padding(3.dp),
                singleLine = true,
                shape = RoundedCornerShape(23.dp),
                placeholder = { Text("نام شهر، روستا، خیابان یا مکان…") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQueryChange("") }) { Text("×") } }
            )
        }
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
            GlassMaterial(shape = CircleShape) {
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
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("مکان‌ها را کشف کن", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(placeCategories) { category ->
            GlassPanel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassMaterial(shape = CircleShape) {
                        Icon(Icons.Default.Category, null, modifier = Modifier.padding(10.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(category.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(10.dp))
                category.items.forEach { item ->
                    GlassMaterial(
                        Modifier.fillMaxWidth(),
                        RoundedCornerShape(17.dp),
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
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            GlassPanel(Modifier.fillMaxWidth()) {
                Icon(Icons.Default.BookmarkBorder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
                Spacer(Modifier.height(10.dp))
                Text("هنوز مکانی ذخیره نکرده‌ای", fontWeight = FontWeight.Bold)
                Text("مکان‌های موردعلاقه‌ات بعد از ذخیره در اینجا نمایش داده می‌شوند.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    } else {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
private fun SettingsScreen(darkMode: Boolean, onDarkModeChange: (Boolean) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
        item {
            GlassPanel(Modifier.fillMaxWidth()) {
                Text("نقشه و مسیریابی", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                SettingLine("نقشه آفلاین", "بسته استان هنوز آماده نیست")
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
