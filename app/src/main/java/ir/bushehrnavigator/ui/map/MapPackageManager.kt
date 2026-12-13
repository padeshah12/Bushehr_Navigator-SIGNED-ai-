package ir.bushehrnavigator.ui.map

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ir.bushehrnavigator.map.pack.AssetPackageSource
import ir.bushehrnavigator.map.pack.InstallPolicy
import ir.bushehrnavigator.map.pack.InstallResult
import ir.bushehrnavigator.map.pack.InstalledPackage
import ir.bushehrnavigator.map.pack.MapPackageStatus
import ir.bushehrnavigator.map.pack.MapPackageStore
import ir.bushehrnavigator.map.pack.VerifyLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Compose-facing owner of the offline map package. Disk work runs on the IO dispatcher and the
 * result is published as snapshot state, so the map and the settings screen stay in sync.
 */
@Stable
class MapPackageManager(private val context: Context) {

    private val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    private val store = MapPackageStore(
        root = File(context.filesDir, "map-packages"),
        policy = if (debuggable) InstallPolicy.DEVELOPMENT else InstallPolicy.PRODUCTION
    )

    /** null while the first check is running. */
    var status by mutableStateOf<MapPackageStatus?>(null)
        private set

    var busy by mutableStateOf(false)
        private set

    var message by mutableStateOf<String?>(null)
        private set

    /** The sample ships only in debug builds, so release builds never offer it. */
    val sampleAvailable: Boolean by lazy {
        runCatching { context.assets.list(SAMPLE_ROOT)?.contains(SAMPLE_ID) == true }.getOrDefault(false)
    }

    /** The full street package ships only in debug builds produced by the map CI pipeline. */
    val streetAvailable: Boolean by lazy {
        runCatching { context.assets.list(STREET_ROOT)?.contains(STREET_ID) == true }.getOrDefault(false)
    }

    val readyPackage: InstalledPackage?
        get() = (status as? MapPackageStatus.Ready)?.pkg

    suspend fun refresh(level: VerifyLevel = VerifyLevel.QUICK) {
        status = withContext(Dispatchers.IO) { store.status(level) }
        // Debug builds carry the real province package; install or upgrade it without a tap.
        // Production builds never get here with a bundled package (policy would refuse it anyway).
        if (streetAvailable && debuggable) installBundledStreet(manual = false)
    }

    suspend fun installBundledStreet(manual: Boolean = true) = runExclusive {
        val result = withContext(Dispatchers.IO) {
            store.install(AssetPackageSource(context.assets, "$STREET_ROOT/$STREET_ID"), allowReinstall = manual)
        }
        when (result) {
            is InstallResult.Success -> message = "بستهٔ نقشهٔ استان بوشهر نصب شد."
            is InstallResult.Failure ->
                if (manual || result.reason != ir.bushehrnavigator.map.pack.InstallFailureReason.DOWNGRADE) {
                    message = "نصب انجام نشد: ${describe(result)}"
                }
        }
        status = withContext(Dispatchers.IO) { store.status(VerifyLevel.QUICK) }
    }

    suspend fun installSample() = runExclusive {
        val result = withContext(Dispatchers.IO) {
            store.install(AssetPackageSource(context.assets, "$SAMPLE_ROOT/$SAMPLE_ID"))
        }
        message = when (result) {
            is InstallResult.Success -> "بستهٔ نمونه نصب شد. این بسته فقط مرز آزمایشی استان را دارد و جاده یا مکانی ندارد."
            is InstallResult.Failure -> "نصب انجام نشد: ${describe(result)}"
        }
        status = withContext(Dispatchers.IO) { store.status(VerifyLevel.QUICK) }
    }

    suspend fun verifyFully() = runExclusive {
        val result = withContext(Dispatchers.IO) { store.status(VerifyLevel.FULL) }
        status = result
        message = when (result) {
            is MapPackageStatus.Ready -> "همهٔ فایل‌های بسته سالم‌اند (درستی همهٔ فایل‌ها با SHA-256 بررسی شد)."
            is MapPackageStatus.Damaged -> "بسته مشکل دارد: ${result.issues.size} مورد."
            MapPackageStatus.NotInstalled -> "بسته‌ای برای بررسی نصب نشده است."
        }
    }

    suspend fun remove() = runExclusive {
        val current = status
        val id = when (current) {
            is MapPackageStatus.Ready -> current.pkg.manifest.packageId
            is MapPackageStatus.Damaged -> current.packageId
            else -> null
        }
        val removed = id != null && withContext(Dispatchers.IO) { store.remove(id) }
        message = if (removed) "بستهٔ نقشه حذف شد." else "چیزی برای حذف نبود."
        status = withContext(Dispatchers.IO) { store.status(VerifyLevel.QUICK) }
    }

    fun dismissMessage() {
        message = null
    }

    private suspend fun runExclusive(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        try {
            block()
        } finally {
            busy = false
        }
    }

    private fun describe(failure: InstallResult.Failure): String = when (failure.reason) {
        ir.bushehrnavigator.map.pack.InstallFailureReason.NOT_ALLOWED_BY_POLICY ->
            "این نسخه فقط بستهٔ کامل و تأییدشدهٔ استان را می‌پذیرد."
        ir.bushehrnavigator.map.pack.InstallFailureReason.DOWNGRADE -> "نسخهٔ جدیدتری نصب است."
        ir.bushehrnavigator.map.pack.InstallFailureReason.INSUFFICIENT_SPACE -> "فضای خالی کافی نیست."
        ir.bushehrnavigator.map.pack.InstallFailureReason.VALIDATION_FAILED -> "بسته اعتبارسنجی را رد کرد (${failure.detail})."
        else -> failure.detail
    }

    companion object {
        const val SAMPLE_ROOT = "map-sample"
        const val SAMPLE_ID = "bushehr-sample"
        const val STREET_ROOT = "map-bushehr"
        const val STREET_ID = "bushehr-street"
    }
}
