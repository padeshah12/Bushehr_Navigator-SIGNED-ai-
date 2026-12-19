package ir.bushehrnavigator.ui.map

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ir.bushehrnavigator.data.NearbyCategories
import ir.bushehrnavigator.data.NearbyCategory
import ir.bushehrnavigator.data.NearbyHit
import ir.bushehrnavigator.data.NearbySearch
import ir.bushehrnavigator.data.OfflinePlace
import ir.bushehrnavigator.data.OfflinePlaceIndex
import ir.bushehrnavigator.data.PlaceCategories
import ir.bushehrnavigator.map.pack.GeoBounds
import ir.bushehrnavigator.routing.RouteFormat
import ir.bushehrnavigator.ui.glass.GlassDivider
import ir.bushehrnavigator.ui.glass.GlassIconButton
import ir.bushehrnavigator.ui.glass.GlassPanel
import ir.bushehrnavigator.ui.glass.GlassStyle
import ir.bushehrnavigator.ui.glass.GlassSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class NearbyStatus { IDLE, LOADING, READY, EMPTY, ERROR, NO_PLACES }
enum class NearbyBasis { USER, MAP_AREA }

/** State of the Nearby feature. The search itself is [runNearbySearch]; this only holds what the UI shows. */
@Stable
class NearbyState {
    var category by mutableStateOf<NearbyCategory?>(null)
    var hits by mutableStateOf<List<NearbyHit>>(emptyList())
    var total by mutableIntStateOf(0)
    var status by mutableStateOf(NearbyStatus.IDLE)
    var basis by mutableStateOf(NearbyBasis.MAP_AREA)
    /** True only when a real position inside the package area exists; distances are shown only then. */
    var showDistance by mutableStateOf(false)
    var notice by mutableStateOf<String?>(null)
    var radiusKm by mutableStateOf<Int?>(null)
    var movedSinceSearch by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    val active: Boolean get() = category != null

    fun reset() {
        category = null; hits = emptyList(); total = 0; status = NearbyStatus.IDLE; notice = null; radiusKm = null
        movedSinceSearch = false; error = null
    }
}

private const val SHOWN_LIMIT = 60
private val USER_RADII_M = listOf(3_000.0, 8_000.0, 25_000.0, 80_000.0)

/**
 * Looks the category up in the offline place index.
 * With a real position inside the map area the search is centred on the user (growing radius until results exist);
 * otherwise it uses the area visible on the map, and says so. Nothing is invented: every pin is a stored OSM place with coordinates.
 */
suspend fun runNearbySearch(
    state: NearbyState,
    index: OfflinePlaceIndex?,
    controller: MapController,
    category: NearbyCategory,
    user: Pair<Double, Double>?,
    packageBounds: GeoBounds?,
    placesReady: Boolean,
    preferUser: Boolean
) {
    state.category = category
    state.movedSinceSearch = false
    state.error = null
    if (index == null || !placesReady) {
        state.hits = emptyList(); state.total = 0; state.status = NearbyStatus.NO_PLACES
        controller.clearNearby(); return
    }
    state.status = NearbyStatus.LOADING
    val userInside = user != null && packageBounds?.contains(user.second, user.first) == true
    try {
        var all: List<OfflinePlace>
        val reference: Pair<Double, Double>
        if (preferUser && userInside && user != null) {
            state.basis = NearbyBasis.USER
            reference = user
            var picked: List<OfflinePlace> = emptyList()
            var usedRadius = USER_RADII_M.last()
            for (r in USER_RADII_M) {
                val found = withContext(Dispatchers.IO) { index.searchCategoryInBox(category.keys, NearbySearch.boxAround(user.first, user.second, r)) }
                picked = found; usedRadius = r
                if (found.size >= 5) break
            }
            all = picked
            state.radiusKm = (usedRadius / 1000).toInt()
            state.notice = null
        } else {
            state.basis = NearbyBasis.MAP_AREA
            state.radiusKm = null
            val box = controller.visibleBounds() ?: packageBounds
            if (box == null) { state.hits = emptyList(); state.total = 0; state.status = NearbyStatus.EMPTY; controller.clearNearby(); return }
            reference = controller.centerPoint() ?: ((box.north + box.south) / 2 to (box.east + box.west) / 2)
            all = withContext(Dispatchers.IO) { index.searchCategoryInBox(category.keys, box) }
            state.notice = when {
                user == null -> "موقعیت شما در دسترس نیست؛ نتایج بر اساس محدودهٔ نمایان نقشه است."
                !userInside -> "موقعیت شما خارج از محدودهٔ نقشه است؛ نتایج بر اساس محدودهٔ نمایان نقشه است."
                else -> null
            }
        }
        var ranked = NearbySearch.rank(all, reference.first, reference.second, SHOWN_LIMIT)
        state.total = all.count { it.latitude != null && it.longitude != null }
        state.showDistance = userInside && user != null
        if (state.showDistance && user != null) {
            // order comes from the reference point; the number shown is always the distance from the user
            ranked = ranked.map { NearbyHit(it.place, NearbySearch.distanceMeters(user.first, user.second, it.place.latitude!!, it.place.longitude!!)) }
        }
        state.hits = ranked
        state.status = if (ranked.isEmpty()) NearbyStatus.EMPTY else NearbyStatus.READY
        android.util.Log.i("NEARBY", "cat=${category.id} basis=${state.basis} total=${state.total} shown=${ranked.size} distances=${state.showDistance}")
        controller.showNearby(ranked.mapIndexed { i, h -> MapController.NearbyPin(i, h.place.latitude!!, h.place.longitude!!, category.id) })
        if (state.basis == NearbyBasis.USER && ranked.isNotEmpty() && user != null) {
            controller.fitPoints(listOf(user) + ranked.take(10).map { it.place.latitude!! to it.place.longitude!! })
        }
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (e: Exception) {
        state.hits = emptyList(); state.total = 0; state.status = NearbyStatus.ERROR
        state.error = e.localizedMessage ?: "خطا در جست‌وجوی آفلاین"
        controller.clearNearby()
    }
}

// ----------------------------------------------------------------------------------------------- chips

@Composable
fun NearbyChipsRow(state: NearbyState, onPick: (NearbyCategory) -> Unit, onAll: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NearbyCategories.all.forEach { c ->
            NearbyChip(c, selected = state.category?.id == c.id, onClick = { onPick(c) })
        }
        GlassSurface(shape = CircleShape, style = GlassStyle.Regular, onClick = onAll, onClickLabel = "همهٔ دسته‌ها") {
            Text("همه", Modifier.padding(horizontal = 15.dp, vertical = 9.dp), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun NearbyChip(category: NearbyCategory, selected: Boolean, onClick: () -> Unit) {
    val visual = NearbyVisuals.of(category.id)
    GlassSurface(
        Modifier,
        CircleShape,
        if (selected) GlassStyle.Prominent else GlassStyle.Regular,
        onClick = onClick,
        onClickLabel = category.titleFa
    ) {
        Row(Modifier.padding(start = 6.dp, end = 14.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp).background(Color(visual.argb), CircleShape), contentAlignment = Alignment.Center) {
                Icon(visual.icon, null, Modifier.size(15.dp), tint = Color.White)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                category.titleFa,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

// ----------------------------------------------------------------------------------------------- results

@Composable
fun NearbyPanel(
    state: NearbyState,
    collapsed: Boolean,
    onOpenPlace: (OfflinePlace) -> Unit,
    onClose: () -> Unit,
    onUseLocation: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val category = state.category ?: return
    val visual = NearbyVisuals.of(category.id)
    GlassPanel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).background(Color(visual.argb), CircleShape), contentAlignment = Alignment.Center) {
                Icon(visual.icon, null, Modifier.size(18.dp), tint = Color.White)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(category.titleFa, fontWeight = FontWeight.Bold)
                Text(headline(state), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            GlassIconButton(Icons.Default.Close, "بستن نتایج", onClose)
        }
        val notice = state.notice
        if (notice != null && !collapsed) {
            Spacer(Modifier.size(6.dp))
            Text(notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (onUseLocation != null) TextButton(onClick = onUseLocation) { Text("استفاده از موقعیت من") }
        }
        when {
            collapsed -> Unit
            state.status == NearbyStatus.READY -> {
                GlassDivider()
                LazyColumn(Modifier.heightIn(max = 232.dp)) {
                    itemsIndexed(state.hits, key = { i, h -> "${h.place.osmId}|$i" }) { _, hit ->
                        NearbyRow(hit, state.showDistance, visual, onClick = { onOpenPlace(hit.place) })
                    }
                }
            }
            state.status == NearbyStatus.EMPTY -> Text("در داده‌های آفلاین این محدوده مکانی از این دسته ثبت نشده است. نقشه را جابه‌جا کنید و «جست‌وجو در این محدوده» را بزنید.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.status == NearbyStatus.NO_PLACES -> Text("مکان‌های بستهٔ نقشه هنوز آماده نیست یا بستهٔ نصب‌شده لایهٔ مکان‌ها ندارد.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.status == NearbyStatus.ERROR -> Text(state.error ?: "خطا", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            else -> Unit
        }
    }
}

private fun headline(state: NearbyState): String = when (state.status) {
    NearbyStatus.LOADING -> "در حال جست‌وجوی آفلاین…"
    NearbyStatus.READY -> {
        val shown = RouteFormat.digits(state.hits.size.toString())
        val total = RouteFormat.digits(state.total.toString())
        val base = if (state.total > state.hits.size) "$shown نزدیک‌ترین از $total مورد" else "$shown مورد"
        val where = when (state.basis) {
            NearbyBasis.USER -> " · اطراف شما" + (state.radiusKm?.let { " (تا ${RouteFormat.digits(it.toString())} کیلومتر)" } ?: "")
            NearbyBasis.MAP_AREA -> " · محدودهٔ نقشه"
        }
        base + where
    }
    NearbyStatus.EMPTY -> "نتیجه‌ای نیست"
    else -> "آفلاین"
}

@Composable
private fun NearbyRow(hit: NearbyHit, showDistance: Boolean, visual: NearbyStyle, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(34.dp).background(Color(visual.argb).copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(visual.icon, null, Modifier.size(18.dp), tint = Color(visual.argb))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(hit.place.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            Text(
                listOf(PlaceCategories.labelFa(hit.place.categoryKey), hit.place.city).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        if (showDistance) Text(RouteFormat.distance(hit.distanceMeters), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    }
}

/** The iOS-18-style "Search here" pill: shown after the user moves the map, never refreshes by itself. */
@Composable
fun SearchHerePill(visible: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible, modifier, enter = fadeIn(tween(160)) + scaleIn(tween(200), initialScale = 0.92f), exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.95f)) {
        GlassSurface(shape = CircleShape, style = GlassStyle.Prominent, onClick = onClick, onClickLabel = "جست‌وجو در این محدوده") {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Refresh, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("جست‌وجو در این محدوده", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

// ----------------------------------------------------------------------------------------------- profile

@Composable
fun ProfileButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    GlassIconButton(Icons.Default.Person, "پروفایل", onClick, modifier, GlassStyle.Regular, MaterialTheme.colorScheme.primary)
}

/**
 * Local profile menu. There is no account, sign-in or cloud: it only gathers entries that really exist in the app.
 */
@Composable
fun ProfileMenuLayer(
    open: Boolean,
    aboutOpen: Boolean,
    savedCount: Int,
    packageLine: String?,
    versionName: String,
    attribution: String,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
    onOfflineMaps: () -> Unit,
    onSettings: () -> Unit,
    onAbout: () -> Unit,
    onCloseAbout: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier.fillMaxSize()) {
        if (open || aboutOpen) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.22f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { if (aboutOpen) onCloseAbout() else onDismiss() }
            )
        }
        AnimatedVisibility(
            visible = open && !aboutOpen,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 76.dp, end = 12.dp, start = 12.dp),
            enter = fadeIn(tween(160)) + scaleIn(tween(220), initialScale = 0.9f, transformOrigin = TransformOrigin(0f, 0f)),
            exit = fadeOut(tween(120)) + scaleOut(tween(140), targetScale = 0.94f, transformOrigin = TransformOrigin(0f, 0f))
        ) {
            GlassPanel(Modifier.width(300.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Person, null, tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("پروفایل محلی", fontWeight = FontWeight.Bold)
                        Text("فقط روی همین گوشی · بدون حساب کاربری", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                GlassDivider()
                ProfileRow(Icons.Default.BookmarkBorder, "مکان‌های ذخیره‌شده", if (savedCount == 0) "هنوز مکانی ذخیره نشده" else "${RouteFormat.digits(savedCount.toString())} مکان", onSaved)
                ProfileRow(Icons.Default.Map, "نقشه‌های آفلاین", packageLine ?: "بستهٔ نقشه نصب نشده", onOfflineMaps)
                ProfileRow(Icons.Default.Settings, "تنظیمات", "تم، بستهٔ نقشه", onSettings)
                ProfileRow(Icons.Default.Info, "حریم خصوصی و دربارهٔ برنامه", "نسخهٔ ${RouteFormat.digits(versionName)}", onAbout)
            }
        }
        AnimatedVisibility(
            visible = aboutOpen,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 20.dp),
            enter = fadeIn(tween(160)) + scaleIn(tween(220), initialScale = 0.94f),
            exit = fadeOut(tween(120))
        ) {
            GlassPanel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("حریم خصوصی و دربارهٔ برنامه", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    GlassIconButton(Icons.Default.Close, "بستن", onCloseAbout)
                }
                Spacer(Modifier.size(8.dp))
                listOf(
                    "نقشه، جست‌وجو و مسیریابی از داده‌های ذخیره‌شده روی گوشی کار می‌کنند و برای کار اینترنت لازم ندارند.",
                    "حساب کاربری، ورود یا همگام‌سازی ابری وجود ندارد؛ مکان‌های ذخیره‌شده فقط روی همین گوشی می‌مانند.",
                    "موقعیت شما فقط روی گوشی خوانده می‌شود و جایی ارسال نمی‌شود.",
                    "داده‌های نقشه: $attribution. بررسی مجوز توزیع داده هنوز کامل نشده؛ این نسخه فقط برای آزمایش داخلی است.",
                    "نسخهٔ برنامه: ${RouteFormat.digits(versionName)}"
                ).forEach { line ->
                    Text("• $line", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 3.dp))
                }
            }
        }
    }
}

@Composable
private fun ProfileRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
