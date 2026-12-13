package ir.bushehrnavigator.map.pack

import java.io.File
import java.io.IOException
import java.io.InputStream

/** Where a package is installed from: a directory, an app asset, or later a downloaded folder. */
interface PackageSource {
    val label: String

    /** Opens one top-level file of the package. Throws [IOException] if it does not exist. */
    fun open(name: String): InputStream
}

class DirectoryPackageSource(private val directory: File) : PackageSource {
    override val label: String get() = directory.path

    override fun open(name: String): InputStream {
        require(FileNames.isSafe(name)) { "unsafe file name '$name'" }
        return File(directory, name).inputStream()
    }
}

enum class InstallPolicy {
    /** Release builds: only packages that declare a complete, approved province map. */
    PRODUCTION,

    /** Debug builds: samples and unapproved boundaries may be installed for testing. */
    DEVELOPMENT
}

enum class InstallFailureReason {
    SOURCE_UNREADABLE,
    MANIFEST_INVALID,
    NOT_ALLOWED_BY_POLICY,
    DOWNGRADE,
    INSUFFICIENT_SPACE,
    VALIDATION_FAILED,
    IO_ERROR
}

sealed interface InstallResult {
    data class Success(val installed: InstalledPackage) : InstallResult
    data class Failure(
        val reason: InstallFailureReason,
        val detail: String,
        val issues: List<PackageIssue> = emptyList()
    ) : InstallResult
}

/**
 * Owns the on-device package directory: install, status, health checks and removal.
 *
 * Layout: root/<packageId>/{manifest.json, tiles, styles...}. Installs are staged in
 * root/staging-* and swapped in with a rename, so an interrupted install never leaves a
 * half-written package that looks installed.
 */
class MapPackageStore(
    private val root: File,
    private val policy: InstallPolicy,
    private val validator: MapPackageValidator = MapPackageValidator(),
    private val freeSpace: (File) -> Long = { it.usableSpace }
) {

    fun status(level: VerifyLevel = VerifyLevel.QUICK): MapPackageStatus {
        val directories = packageDirectories()
        if (directories.isEmpty()) return MapPackageStatus.NotInstalled

        val reports = directories.map { it to validator.validate(it, level) }
        val healthy = reports.filter { it.second.isHealthy }
            .maxByOrNull { it.second.manifest!!.version }
        if (healthy != null) {
            return MapPackageStatus.Ready(InstalledPackage(healthy.second.manifest!!, healthy.first))
        }
        val (directory, report) = reports.first()
        return MapPackageStatus.Damaged(directory.name, report.issues)
    }

    fun install(source: PackageSource, allowReinstall: Boolean = true): InstallResult {
        val manifest = try {
            val text = source.open(MapPackageValidator.MANIFEST_FILE).use { it.readBytes().toString(Charsets.UTF_8) }
            when (val parsed = MapPackageManifestParser.parse(text)) {
                is ManifestParseResult.Success -> parsed.manifest
                is ManifestParseResult.Failure ->
                    return InstallResult.Failure(InstallFailureReason.MANIFEST_INVALID, parsed.message)
            }
        } catch (error: IOException) {
            return InstallResult.Failure(InstallFailureReason.SOURCE_UNREADABLE, error.message.orEmpty())
        }

        val unsafe = (listOf(MapPackageValidator.MANIFEST_FILE) + manifest.payloadFiles()).filterNot(FileNames::isSafe)
        if (unsafe.isNotEmpty() || !PACKAGE_ID.matches(manifest.packageId)) {
            return InstallResult.Failure(
                InstallFailureReason.MANIFEST_INVALID,
                "unsafe package id or file names: ${unsafe.ifEmpty { listOf(manifest.packageId) }}"
            )
        }
        if (policy == InstallPolicy.PRODUCTION && manifest.readiness != ProductionReadiness.READY) {
            return InstallResult.Failure(
                InstallFailureReason.NOT_ALLOWED_BY_POLICY,
                "package readiness is ${manifest.readiness}; production builds install only READY packages"
            )
        }

        val existing = readInstalledManifest(manifest.packageId)
        if (existing != null) {
            if (existing.version > manifest.version) {
                return InstallResult.Failure(
                    InstallFailureReason.DOWNGRADE,
                    "installed version ${existing.version} is newer than ${manifest.version}"
                )
            }
            if (existing.version == manifest.version && !allowReinstall) {
                return InstallResult.Failure(InstallFailureReason.DOWNGRADE, "version ${manifest.version} is already installed")
            }
        }

        if (!root.exists() && !root.mkdirs()) {
            return InstallResult.Failure(InstallFailureReason.IO_ERROR, "cannot create ${root.path}")
        }
        val needed = manifest.tiles.sizeBytes * SPACE_MARGIN_NUMERATOR / SPACE_MARGIN_DENOMINATOR
        if (freeSpace(root) < needed) {
            return InstallResult.Failure(InstallFailureReason.INSUFFICIENT_SPACE, "need about $needed bytes free")
        }

        val staging = File(root, "${MapPackageValidator.STAGING_PREFIX}${manifest.packageId}-${System.nanoTime()}")
        try {
            if (!staging.mkdirs()) {
                return InstallResult.Failure(InstallFailureReason.IO_ERROR, "cannot create staging directory")
            }
            for (name in listOf(MapPackageValidator.MANIFEST_FILE) + manifest.payloadFiles()) {
                source.open(name).use { input -> File(staging, name).outputStream().use { input.copyTo(it) } }
            }
            val report = validator.validate(staging, VerifyLevel.FULL)
            if (!report.isHealthy) {
                return InstallResult.Failure(
                    InstallFailureReason.VALIDATION_FAILED,
                    "package failed validation: ${report.issues.joinToString { it.code.name }}",
                    report.issues
                )
            }
            return commit(staging, manifest)
        } catch (error: IOException) {
            return InstallResult.Failure(InstallFailureReason.IO_ERROR, error.message.orEmpty())
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }

    fun remove(packageId: String): Boolean {
        if (!PACKAGE_ID.matches(packageId)) return false
        val directory = File(root, packageId)
        return directory.isDirectory && directory.deleteRecursively()
    }

    private fun commit(staging: File, manifest: MapPackageManifest): InstallResult {
        val target = File(root, manifest.packageId)
        val backup = File(root, "${MapPackageValidator.STAGING_PREFIX}old-${manifest.packageId}-${System.nanoTime()}")
        val hadPrevious = target.exists()
        if (hadPrevious && !target.renameTo(backup)) {
            return InstallResult.Failure(InstallFailureReason.IO_ERROR, "cannot move the previous version aside")
        }
        if (!staging.renameTo(target)) {
            if (hadPrevious) backup.renameTo(target)
            return InstallResult.Failure(InstallFailureReason.IO_ERROR, "cannot move the new package into place")
        }
        if (hadPrevious) backup.deleteRecursively()
        return InstallResult.Success(InstalledPackage(manifest, target))
    }

    private fun readInstalledManifest(packageId: String): MapPackageManifest? {
        val file = File(File(root, packageId), MapPackageValidator.MANIFEST_FILE)
        if (!file.isFile) return null
        return (MapPackageManifestParser.parse(file.readText(Charsets.UTF_8)) as? ManifestParseResult.Success)?.manifest
    }

    /** Stale staging directories from an interrupted install are cleaned; fresh ones may be in use. */
    private fun packageDirectories(): List<File> {
        val entries = root.listFiles() ?: return emptyList()
        val now = System.currentTimeMillis()
        entries.filter { it.isDirectory && it.name.startsWith(MapPackageValidator.STAGING_PREFIX) }
            .filter { now - it.lastModified() > STALE_STAGING_MILLIS }
            .forEach { it.deleteRecursively() }
        return entries.filter { it.isDirectory && !it.name.startsWith(".") && !it.name.startsWith(MapPackageValidator.STAGING_PREFIX) }
            .sortedBy { it.name }
    }

    private companion object {
        private val PACKAGE_ID = Regex("^[a-z0-9][a-z0-9-]{1,63}$")
        private const val SPACE_MARGIN_NUMERATOR = 12L
        private const val SPACE_MARGIN_DENOMINATOR = 10L
        private const val STALE_STAGING_MILLIS = 60 * 60 * 1000L
    }
}
