package ir.bushehrnavigator

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            BushehrNavigatorRoot()
        }
    }
}

@Composable
private fun BushehrNavigatorRoot() {
    var darkMode by rememberSaveable { mutableStateOf(false) }
    BushehrNavigatorTheme(darkTheme = darkMode) {
        androidx.compose.runtime.CompositionLocalProvider(
            LocalLayoutDirection provides LayoutDirection.Rtl
        ) {
            BushehrNavigatorApp(
                darkMode = darkMode,
                onDarkModeChange = { darkMode = it }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BushehrNavigatorApp(
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit
) {
    var selectedTab by rememberSaveable { mutableStateOf(AppTab.MAP) }
    val context = LocalContext.current
    val index = remember { OfflinePlaceIndex(context) }
    val preferences = remember { context.getSharedPreferences("bushehr_navigator", 0) }
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<OfflinePlace>>(emptyList()) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var savedNames by remember {
        mutableStateOf(preferences.getStringSet("saved_places", emptySet()).orEmpty().toSet())
    }

    DisposableEffect(index) {
        onDispose { index.close() }
    }

    LaunchedEffect(query, selectedTab) {
        if (selectedTab == AppTab.SEARCH && query.isNotBlank()) {
            try {
                val found = withContext(Dispatchers.IO) { index.search(query) }
                results = found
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

    fun savePlace(place: OfflinePlace) {
        val updated = savedNames.toMutableSet()
        if (place.name in updated) updated.remove(place.name) else updated.add(place.name)
        savedNames = updated
        preferences.edit().putStringSet("saved_places", updated).apply()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("بوشهر ناویگیتور", fontWeight = FontWeight.Bold)
                        Text(
                            "راهنمای سفر در استان بوشهر",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                AppTab.values().forEach { tab ->
                    val icon = when (tab) {
                        AppTab.MAP -> Icons.Default.Map
                        AppTab.SEARCH -> Icons.Default.Search
                        AppTab.EXPLORE -> Icons.Default.Explore
                        AppTab.SAVED -> Icons.Default.Bookmark
                        AppTab.SETTINGS -> Icons.Default.Settings
                    }
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            when (selectedTab) {
                AppTab.MAP -> OfflineMapScreen(
                    onOpenSearch = { selectedTab = AppTab.SEARCH }
                )
                AppTab.SEARCH -> SearchScreen(
                    query = query,
                    onQueryChange = { query = it },
                    results = results,
                    savedNames = savedNames,
                    error = searchError,
                    onToggleSaved = ::savePlace
                )
                AppTab.EXPLORE -> ExploreScreen(
                    onCategorySelected = {
                        query = it
                        selectedTab = AppTab.SEARCH
                    }
                )
                AppTab.SAVED -> SavedScreen(
                    names = savedNames,
                    onRemove = { name ->
                        val updated = savedNames - name
                        savedNames = updated
                        preferences.edit().putStringSet("saved_places", updated).apply()
                    }
                )
                AppTab.SETTINGS -> SettingsScreen(
                    darkMode = darkMode,
                    onDarkModeChange = onDarkModeChange
                )
            }
        }
    }
}

@Composable
private fun OfflineMapScreen(onOpenSearch: () -> Unit) {
    Spacer(Modifier.height(12.dp))
    Text("نقشه استان بوشهر", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(12.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Default.WifiOff, contentDescription = null, modifier = Modifier.size(42.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Text("بسته نقشه آفلاین نصب نشده", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(
                "در این نسخه نقشه آنلاین آزمایشی حذف شده تا برنامه نقشه‌ای را به‌عنوان نقشه آفلاین جا نزند. برای نمایش نقشه باید بسته برداری استان تولید، بررسی و به برنامه متصل شود.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onOpenSearch, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Search, contentDescription = null)
                Text("رفتن به جست‌وجوی آفلاین")
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    StatusRow("محدوده هدف", "تمام استان بوشهر")
    StatusRow("وضعیت نقشه", "بسته آفلاین هنوز آماده نیست")
    StatusRow("مسیریابی خودرو", "هنوز پیاده‌سازی نشده")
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
    Spacer(Modifier.height(12.dp))
    Text("جست‌وجوی مکان", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(10.dp))
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        placeholder = { Text("نام شهر، روستا، خیابان یا مکان را بنویس…") },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }
    )
    Spacer(Modifier.height(12.dp))
    when {
        error != null -> Text(error, color = MaterialTheme.colorScheme.error)
        query.isBlank() -> Text("جست‌وجو روی داده‌های ذخیره‌شده در گوشی انجام می‌شود.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        results.isEmpty() -> Text(
            "نتیجه‌ای پیدا نشد. پایگاه داده مکان‌های استان هنوز در این نسخه بارگذاری نشده است.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results, key = { "${it.name}|${it.category}|${it.latitude}" }) { place ->
                PlaceResultCard(place, place.name in savedNames) { onToggleSaved(place) }
            }
        }
    }
}

@Composable
private fun PlaceResultCard(place: OfflinePlace, isSaved: Boolean, onToggleSaved: () -> Unit) {
    Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(place.name, fontWeight = FontWeight.SemiBold)
                Text(
                    listOf(place.category, place.city).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onToggleSaved) {
                Icon(
                    if (isSaved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                    contentDescription = if (isSaved) "حذف از ذخیره‌ها" else "ذخیره مکان"
                )
            }
        }
    }
}

@Composable
private fun ExploreScreen(onCategorySelected: (String) -> Unit) {
    Spacer(Modifier.height(12.dp))
    Text("اکتشاف استان", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    Text(
        "یک دسته را انتخاب کن تا در داده‌های آفلاین جست‌وجو شود. نمایش نتایج به نصب داده‌های مکان وابسته است.",
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(14.dp))
    val categories = listOf(
        "سوخت و شارژ" to "fuel",
        "درمان و داروخانه" to "hospital",
        "غذا و کافه" to "restaurant",
        "اقامت" to "hotel",
        "جاذبه‌های گردشگری" to "tourism",
        "پارکینگ" to "parking"
    )
    categories.forEach { (label, query) ->
        Card(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).clickable { onCategorySelected(query) },
            shape = RoundedCornerShape(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(label, fontWeight = FontWeight.Medium)
                Text("جست‌وجو ←", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun SavedScreen(names: Set<String>, onRemove: (String) -> Unit) {
    Spacer(Modifier.height(12.dp))
    Text("مکان‌های ذخیره‌شده", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(10.dp))
    if (names.isEmpty()) {
        Text("هنوز مکانی ذخیره نکرده‌ای. از نتایج جست‌وجو می‌توانی مکان‌ها را نشان‌دار کنی.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(names.toList(), key = { it }) { name ->
                Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(name, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        IconButton(onClick = { onRemove(name) }) {
                            Icon(Icons.Default.Bookmark, contentDescription = "حذف از ذخیره‌ها")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(darkMode: Boolean, onDarkModeChange: (Boolean) -> Unit) {
    Spacer(Modifier.height(12.dp))
    Text("تنظیمات", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(12.dp))
    Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("حالت تاریک", fontWeight = FontWeight.SemiBold)
                Text("تغییر ظاهر برنامه", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = darkMode, onCheckedChange = onDarkModeChange)
        }
    }
    Spacer(Modifier.height(16.dp))
    StatusRow("نسخه", "0.1.1 آزمایشی")
    StatusRow("جست‌وجو", "زیرساخت آماده؛ داده استان هنوز وارد نشده")
    StatusRow("نقشه آفلاین", "در دست توسعه")
    StatusRow("مسیریابی", "در دست توسعه")
}

@Composable
private fun StatusRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
