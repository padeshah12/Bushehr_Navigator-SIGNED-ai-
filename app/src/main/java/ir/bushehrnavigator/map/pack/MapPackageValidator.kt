package ir.bushehrnavigator.map.pack

import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

object FileNames {
    private val SAFE = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,99}$")

    /** Package files live flat in one directory; no separators, no dot segments. */
    fun isSafe(name: String): Boolean = SAFE.matches(name) && !name.contains("..")
}

object Hashing {
    fun sha256(file: File): String = file.inputStream().use { sha256(it) }

    fun sha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/**
 * Checks an installed or staged package directory. Pure java.io, so it runs in plain JVM tests.
 *
 * The package must be self-contained and offline: styles may not reference any network address,
 * and tiles are read from the local PMTiles archive.
 */
class MapPackageValidator {

    fun validate(directory: File, level: VerifyLevel): ValidationReport {
        val manifestFile = File(directory, MANIFEST_FILE)
        if (!manifestFile.isFile) {
            return ValidationReport(null, listOf(PackageIssue(IssueCode.MANIFEST_MISSING, "$MANIFEST_FILE not found")))
        }
        val manifest = when (val parsed = MapPackageManifestParser.parse(manifestFile.readText(Charsets.UTF_8))) {
            is ManifestParseResult.Success -> parsed.manifest
            is ManifestParseResult.Failure ->
                return ValidationReport(null, listOf(PackageIssue(IssueCode.MANIFEST_INVALID, parsed.message)))
        }

        val issues = mutableListOf<PackageIssue>()
        checkSemantics(manifest, issues)
        if (issues.any { it.code == IssueCode.UNSAFE_FILE_NAME }) {
            // Never touch the disk using names we do not trust.
            return ValidationReport(manifest, issues)
        }
        if (directory.name != manifest.packageId && !directory.name.startsWith(STAGING_PREFIX)) {
            issues += PackageIssue(IssueCode.PACKAGE_ID_MISMATCH, "directory '${directory.name}' != '${manifest.packageId}'")
        }

        checkTiles(directory, manifest, level, issues)
        for (theme in MapTheme.entries) checkStyle(directory, manifest, theme, level, issues)
        for (layer in listOf(manifest.layers.places, manifest.layers.roads, manifest.layers.routingGraph)) {
            if (layer.included) checkFile(directory, layer.file!!, null, layer.sha256!!, level, issues)
        }
        for (glyph in manifest.glyphs) checkFile(directory, glyph.file, null, glyph.sha256, level, issues)
        return ValidationReport(manifest, issues)
    }

    private fun checkSemantics(manifest: MapPackageManifest, issues: MutableList<PackageIssue>) {
        if (!PACKAGE_ID.matches(manifest.packageId)) {
            issues += PackageIssue(IssueCode.PACKAGE_ID_INVALID, "'${manifest.packageId}'")
        }
        if (manifest.version < 1) issues += PackageIssue(IssueCode.MANIFEST_INVALID, "version must be >= 1")

        (listOf(MANIFEST_FILE) + manifest.payloadFiles()).filterNot(FileNames::isSafe).forEach {
            issues += PackageIssue(IssueCode.UNSAFE_FILE_NAME, it)
        }

        val tiles = manifest.tiles
        if (tiles.format != "pmtiles" || tiles.tileType != "mvt") {
            issues += PackageIssue(IssueCode.UNSUPPORTED_FORMAT, "${tiles.format}/${tiles.tileType}; need pmtiles/mvt")
        }
        if (tiles.sizeBytes <= 0) issues += PackageIssue(IssueCode.MANIFEST_INVALID, "tiles.sizeBytes must be positive")
        if (tiles.minZoom !in 0..MAX_ZOOM || tiles.maxZoom !in 0..MAX_ZOOM || tiles.minZoom > tiles.maxZoom) {
            issues += PackageIssue(IssueCode.ZOOM_INVALID, "${tiles.minZoom}..${tiles.maxZoom}")
        }
        if (!manifest.bounds.isValid) {
            issues += PackageIssue(IssueCode.BOUNDS_INVALID, manifest.bounds.toString())
        } else if (!manifest.bounds.contains(manifest.center.longitude, manifest.center.latitude)) {
            issues += PackageIssue(IssueCode.BOUNDS_INVALID, "center lies outside bounds")
        }
        val hashes = listOf(tiles.sha256, manifest.lightStyle.sha256, manifest.darkStyle.sha256) +
            listOf(manifest.layers.places, manifest.layers.roads, manifest.layers.routingGraph)
                .mapNotNull { if (it.included) it.sha256 else null } + manifest.glyphs.map { it.sha256 }
        if (hashes.any { !SHA256.matches(it) }) {
            issues += PackageIssue(IssueCode.MANIFEST_INVALID, "sha256 values must be 64 lowercase hex characters")
        }
        if (manifest.license.attribution.isBlank() || manifest.license.dataLicense.isBlank()) {
            issues += PackageIssue(IssueCode.LICENSE_MISSING, "attribution and data licence are required")
        }
    }

    private fun checkFile(
        directory: File,
        name: String,
        expectedSize: Long?,
        expectedSha256: String,
        level: VerifyLevel,
        issues: MutableList<PackageIssue>
    ): File? {
        val file = File(directory, name)
        if (!file.isFile) {
            issues += PackageIssue(IssueCode.FILE_MISSING, name)
            return null
        }
        if (expectedSize != null && file.length() != expectedSize) {
            issues += PackageIssue(IssueCode.FILE_SIZE_MISMATCH, "$name is ${file.length()} bytes, expected $expectedSize")
            return file
        }
        if (level == VerifyLevel.FULL && Hashing.sha256(file) != expectedSha256) {
            issues += PackageIssue(IssueCode.CHECKSUM_MISMATCH, name)
        }
        return file
    }

    private fun checkTiles(
        directory: File,
        manifest: MapPackageManifest,
        level: VerifyLevel,
        issues: MutableList<PackageIssue>
    ) {
        val spec = manifest.tiles
        val file = checkFile(directory, spec.file, spec.sizeBytes, spec.sha256, level, issues) ?: return
        if (file.length() != spec.sizeBytes) return

        val header = try {
            val head = ByteArray(PmtilesHeader.HEADER_SIZE)
            file.inputStream().use { input ->
                var filled = 0
                while (filled < head.size) {
                    val read = input.read(head, filled, head.size - filled)
                    if (read < 0) break
                    filled += read
                }
            }
            PmtilesHeader.parse(head, file.length())
        } catch (error: PmtilesFormatException) {
            issues += PackageIssue(IssueCode.PMTILES_INVALID, error.message.orEmpty())
            return
        }

        if (header.tileType != PmtilesHeader.TILE_TYPE_MVT) {
            issues += PackageIssue(IssueCode.PMTILES_MISMATCH, "tile type ${header.tileType} is not MVT")
        }
        if (header.tileCompression != PmtilesHeader.COMPRESSION_GZIP && header.tileCompression != PmtilesHeader.COMPRESSION_NONE) {
            issues += PackageIssue(IssueCode.PMTILES_MISMATCH, "unsupported tile compression ${header.tileCompression}")
        }
        if (header.minZoom != spec.minZoom || header.maxZoom != spec.maxZoom) {
            issues += PackageIssue(
                IssueCode.PMTILES_MISMATCH,
                "zoom ${header.minZoom}..${header.maxZoom} differs from manifest ${spec.minZoom}..${spec.maxZoom}"
            )
        }
        val declared = manifest.bounds
        val actual = header.bounds
        val drift = maxOf(
            kotlin.math.abs(declared.west - actual.west), kotlin.math.abs(declared.south - actual.south),
            kotlin.math.abs(declared.east - actual.east), kotlin.math.abs(declared.north - actual.north)
        )
        if (drift > BOUNDS_TOLERANCE_DEGREES) {
            issues += PackageIssue(IssueCode.PMTILES_MISMATCH, "archive bounds differ from manifest by $drift degrees")
        }
    }

    private fun checkStyle(
        directory: File,
        manifest: MapPackageManifest,
        theme: MapTheme,
        level: VerifyLevel,
        issues: MutableList<PackageIssue>
    ) {
        val spec = manifest.style(theme)
        val file = checkFile(directory, spec.file, null, spec.sha256, level, issues) ?: return
        val text = file.readText(Charsets.UTF_8)
        val label = "${theme.name.lowercase()} style (${spec.file})"
        if (REMOTE_REFERENCE.containsMatchIn(text)) {
            issues += PackageIssue(IssueCode.STYLE_REMOTE_REFERENCE, "$label references the network")
        }
        val json = try {
            JSONObject(text)
        } catch (error: JSONException) {
            issues += PackageIssue(IssueCode.STYLE_INVALID, "$label is not valid JSON")
            return
        }
        if (json.optInt("version") != 8) issues += PackageIssue(IssueCode.STYLE_INVALID, "$label must be a version 8 style")
        if (text.contains(MapStyleBuilder.GLYPHS_PLACEHOLDER) && manifest.glyphs.isEmpty()) {
            issues += PackageIssue(IssueCode.STYLE_GLYPHS_MISSING, "$label uses local glyphs but the manifest lists none")
        }
        val occurrences = text.split(MapStyleBuilder.TILES_PLACEHOLDER).size - 1
        if (occurrences != 1) {
            issues += PackageIssue(
                IssueCode.STYLE_TILE_SOURCE_MISSING,
                "$label must contain ${MapStyleBuilder.TILES_PLACEHOLDER} exactly once (found $occurrences)"
            )
        }
    }

    companion object {
        const val MANIFEST_FILE = "manifest.json"
        const val STAGING_PREFIX = "staging-"
        private const val MAX_ZOOM = 22
        private const val BOUNDS_TOLERANCE_DEGREES = 1e-4
        private val PACKAGE_ID = Regex("^[a-z0-9][a-z0-9-]{1,63}$")
        private val SHA256 = Regex("^[0-9a-f]{64}$")
        private val REMOTE_REFERENCE = Regex("(?i)\\b(https?|wss?|ftp)://")
    }
}
