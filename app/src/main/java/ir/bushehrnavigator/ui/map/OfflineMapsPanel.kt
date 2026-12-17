package ir.bushehrnavigator.ui.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ir.bushehrnavigator.map.pack.BoundaryStatus
import ir.bushehrnavigator.map.pack.CoverageKind
import ir.bushehrnavigator.map.pack.InstalledPackage
import ir.bushehrnavigator.map.pack.MapPackageStatus
import ir.bushehrnavigator.map.pack.ProductionReadiness
import ir.bushehrnavigator.ui.glass.GlassInset
import ir.bushehrnavigator.ui.glass.GlassPanel
import kotlinx.coroutines.launch
import java.util.Locale

/** Install, verify and remove the offline map package. Only real actions are offered. */
@Composable
fun OfflineMapsPanel(mapPackages: MapPackageManager, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val status = mapPackages.status
    val busy = mapPackages.busy

    GlassPanel(modifier) {
        Text("نقشهٔ آفلاین", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        when (status) {
            null -> InfoLine("وضعیت", "در حال بررسی…")
            MapPackageStatus.NotInstalled -> {
                InfoLine("وضعیت", "بسته‌ای نصب نشده")
                Text(
                    "تا بستهٔ معتبر نصب نشود نقشه‌ای نمایش داده نمی‌شود؛ نقشهٔ ساختگی جایگزین نشده است.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            is MapPackageStatus.Ready -> PackageDetails(status.pkg)
            is MapPackageStatus.Damaged -> {
                InfoLine("وضعیت", "آسیب‌دیده یا ناقص")
                InfoLine("بسته", status.packageId)
                status.issues.take(MAX_ISSUES_SHOWN).forEach { InfoLine(it.code.name, it.detail) }
                if (status.issues.size > MAX_ISSUES_SHOWN) InfoLine("…", "${status.issues.size - MAX_ISSUES_SHOWN} مورد دیگر")
            }
        }

        mapPackages.message?.let { text ->
            Spacer(Modifier.height(10.dp))
            GlassInset(Modifier.fillMaxWidth(), onClick = mapPackages::dismissMessage) {
                Text(text, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
            }
        }

        Spacer(Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
            if (mapPackages.streetAvailable) {
                TextButton(onClick = { scope.launch { mapPackages.installBundledStreet() } }, enabled = !busy) {
                    Text(if (status is MapPackageStatus.Ready) "نصب مجدد بستهٔ نقشهٔ بوشهر" else "نصب بستهٔ نقشهٔ بوشهر")
                }
            }
            if (mapPackages.sampleAvailable) {
                TextButton(onClick = { scope.launch { mapPackages.installSample() } }, enabled = !busy) {
                    Text(if (status is MapPackageStatus.Ready) "نصب مجدد بستهٔ نمونه (آزمایشی)" else "نصب بستهٔ نمونه (آزمایشی)")
                }
            }
            if (status is MapPackageStatus.Ready || status is MapPackageStatus.Damaged) {
                TextButton(onClick = { scope.launch { mapPackages.verifyFully() } }, enabled = !busy) {
                    Text("بررسی کامل سلامت")
                }
                TextButton(onClick = { scope.launch { mapPackages.remove() } }, enabled = !busy) {
                    Text("حذف بسته", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun PackageDetails(pkg: InstalledPackage) {
    val manifest = pkg.manifest
    InfoLine("وضعیت", "نصب شده و سالم")
    InfoLine("نام", manifest.nameFa ?: manifest.name)
    InfoLine("نسخه / تاریخ داده", "${manifest.version} · ${manifest.dataDate}")
    InfoLine(
        "پوشش",
        when (manifest.coverageKind) {
            CoverageKind.SAMPLE -> "نمونهٔ آزمایشی؛ فقط مرز و شبکهٔ مختصات، بدون جاده و مکان"
            CoverageKind.PROVINCE -> "استان بوشهر"
        }
    )
    InfoLine(
        "مرز استان",
        when (manifest.boundary.status) {
            BoundaryStatus.UNAPPROVED_CANDIDATE -> "تأییدنشده؛ در انتظار بررسی GIS"
            BoundaryStatus.OPERATIONAL_OSM -> "مرز عملیاتی بر پایهٔ OpenStreetMap؛ رسمی یا حقوقی نیست"
            BoundaryStatus.APPROVED -> "تأییدشده"
        }
    )
    InfoLine(
        "آمادگی انتشار",
        when (manifest.readiness) {
            ProductionReadiness.READY -> "آماده"
            ProductionReadiness.SAMPLE_ONLY -> "نه؛ فقط نمونه"
            ProductionReadiness.BOUNDARY_UNAPPROVED -> "نه؛ مرز تأییدنشده"
            ProductionReadiness.LICENSE_UNREVIEWED -> "نه؛ مجوز بازبینی نشده"
        }
    )
    InfoLine("مجوز و انتساب", "${manifest.license.dataLicense} · ${manifest.license.attribution} · openstreetmap.org/copyright")
    InfoLine("حجم نقشه", formatSize(manifest.tiles.sizeBytes))
    InfoLine(
        "لایه‌های جست‌وجو و مسیریابی",
        listOf(
            "مکان‌ها" to manifest.layers.places.included,
            "جاده‌ها" to manifest.layers.roads.included,
            "گراف مسیریابی" to manifest.layers.routingGraph.included
        ).joinToString(" · ") { (name, included) -> "$name: ${if (included) "دارد" else "ندارد"}" }
    )
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(label, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

internal fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

private const val MAX_ISSUES_SHOWN = 4
