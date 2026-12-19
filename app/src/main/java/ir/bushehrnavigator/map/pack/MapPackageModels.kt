package ir.bushehrnavigator.map.pack

import java.io.File

/** Only street (vector) packages exist for now. Satellite/Hybrid need a licensed source first. */
enum class PackageKind(val wire: String) {
    STREET("street");

    companion object {
        fun fromWire(value: String): PackageKind? = entries.firstOrNull { it.wire == value }
    }
}

enum class CoverageKind(val wire: String) {
    /** Development sample. Never presented as a complete map of the province. */
    SAMPLE("sample"),

    /** Intended to cover the whole province. */
    PROVINCE("province");

    companion object {
        fun fromWire(value: String): CoverageKind? = entries.firstOrNull { it.wire == value }
    }
}

enum class BoundaryStatus(val wire: String) {
    /** OSM-derived candidate that has not passed the independent GIS review. */
    UNAPPROVED_CANDIDATE("unapproved-candidate"),

    /**
     * The project client decided to use the OpenStreetMap province relation as the operational
     * boundary. It is NOT an official or legal boundary and is not an approval.
     */
    OPERATIONAL_OSM("operational-osm"),

    /** A human reviewed the boundary audit and approved it. Declared by the package builder. */
    APPROVED("approved");

    companion object {
        fun fromWire(value: String): BoundaryStatus? = entries.firstOrNull { it.wire == value }
    }
}

enum class MapTheme { LIGHT, DARK }

data class GeoBounds(val west: Double, val south: Double, val east: Double, val north: Double) {
    val isValid: Boolean
        get() = west.isFinite() && south.isFinite() && east.isFinite() && north.isFinite() &&
            west >= -180.0 && east <= 180.0 && south >= -90.0 && north <= 90.0 &&
            west < east && south < north

    fun contains(longitude: Double, latitude: Double): Boolean =
        longitude in west..east && latitude in south..north
}

data class MapCenter(val longitude: Double, val latitude: Double, val zoom: Double)

data class TileArchiveSpec(
    val file: String,
    val format: String,
    val tileType: String,
    val sizeBytes: Long,
    val sha256: String,
    val minZoom: Int,
    val maxZoom: Int
)

data class StyleSpec(val file: String, val sha256: String)

/**
 * One Mapbox/MapLibre glyph range (`glyph-<fontstack>-<start>-<end>.pbf`). Text labels need local
 * glyphs: without them the renderer would ask a server for fonts, which an offline map must never do.
 */
data class GlyphFile(val file: String, val sha256: String)

data class BoundaryInfo(
    val status: BoundaryStatus,
    val source: String?,
    val auditReport: String?,
    val note: String?
)

data class LicenseInfo(
    val dataLicense: String,
    val attribution: String,
    val redistributionReviewed: Boolean
)

/** Optional data layers reserved for search and routing. Absent layers are reported, not faked. */
data class DataLayerSpec(
    val included: Boolean,
    val file: String?,
    val sha256: String?,
    /** Optional: engine that reads this layer (routing graph: "valhalla") and the exact engine version it was built with. */
    val engine: String? = null,
    val engineVersion: String? = null
) {
    companion object {
        val NotIncluded = DataLayerSpec(included = false, file = null, sha256 = null)
    }
}

data class DataLayers(
    val places: DataLayerSpec,
    val roads: DataLayerSpec,
    val routingGraph: DataLayerSpec
) {
    fun files(): List<String> = listOf(places, roads, routingGraph).mapNotNull { if (it.included) it.file else null }
}

data class MapPackageManifest(
    val schemaVersion: Int,
    val packageId: String,
    val name: String,
    val nameFa: String?,
    val version: Int,
    val dataDate: String,
    val createdAt: String,
    val kind: PackageKind,
    val coverageKind: CoverageKind,
    val coverageDescription: String,
    val bounds: GeoBounds,
    val center: MapCenter,
    val tiles: TileArchiveSpec,
    val lightStyle: StyleSpec,
    val darkStyle: StyleSpec,
    val boundary: BoundaryInfo,
    val license: LicenseInfo,
    val layers: DataLayers,
    val glyphs: List<GlyphFile> = emptyList()
) {
    fun style(theme: MapTheme): StyleSpec = if (theme == MapTheme.DARK) darkStyle else lightStyle

    /** Every file the package must contain, besides manifest.json. */
    fun payloadFiles(): List<String> =
        listOf(tiles.file, lightStyle.file, darkStyle.file) + layers.files() + glyphs.map { it.file }

    val readiness: ProductionReadiness
        get() = when {
            coverageKind == CoverageKind.SAMPLE -> ProductionReadiness.SAMPLE_ONLY
            boundary.status == BoundaryStatus.UNAPPROVED_CANDIDATE -> ProductionReadiness.BOUNDARY_UNAPPROVED
            !license.redistributionReviewed -> ProductionReadiness.LICENSE_UNREVIEWED
            else -> ProductionReadiness.READY
        }
}

/**
 * Whether a package may be shipped to users. The app never decides this: it reads what the
 * package builder recorded after the human boundary review and licence check.
 */
enum class ProductionReadiness { READY, SAMPLE_ONLY, BOUNDARY_UNAPPROVED, LICENSE_UNREVIEWED }

data class InstalledPackage(val manifest: MapPackageManifest, val directory: File) {
    val tilesFile: File get() = File(directory, manifest.tiles.file)
    fun styleFile(theme: MapTheme): File = File(directory, manifest.style(theme).file)

    /** The places.jsonl of the package, or null when the package carries no places layer. */
    val placesFile: File? get() = manifest.layers.places.takeIf { it.included }?.file?.let { File(directory, it) }

    /** The routing graph file of the package (not PMTiles: a separate engine-specific artifact), or null when absent. */
    val routingGraphFile: File? get() = manifest.layers.routingGraph.takeIf { it.included }?.file?.let { File(directory, it) }
}

enum class IssueCode {
    MANIFEST_MISSING,
    MANIFEST_INVALID,
    PACKAGE_ID_INVALID,
    PACKAGE_ID_MISMATCH,
    UNSAFE_FILE_NAME,
    FILE_MISSING,
    FILE_SIZE_MISMATCH,
    CHECKSUM_MISMATCH,
    UNSUPPORTED_FORMAT,
    BOUNDS_INVALID,
    ZOOM_INVALID,
    LICENSE_MISSING,
    PMTILES_INVALID,
    PMTILES_MISMATCH,
    STYLE_INVALID,
    STYLE_REMOTE_REFERENCE,
    STYLE_TILE_SOURCE_MISSING,
    STYLE_GLYPHS_MISSING
}

data class PackageIssue(val code: IssueCode, val detail: String)

data class ValidationReport(val manifest: MapPackageManifest?, val issues: List<PackageIssue>) {
    val isHealthy: Boolean get() = manifest != null && issues.isEmpty()
}

enum class VerifyLevel {
    /** File presence, sizes, PMTiles header and styles. Cheap enough to run every time the map opens. */
    QUICK,

    /** Quick checks plus SHA-256 of every payload file. Reads the whole package. */
    FULL
}

sealed interface MapPackageStatus {
    data object NotInstalled : MapPackageStatus
    data class Ready(val pkg: InstalledPackage) : MapPackageStatus
    data class Damaged(val packageId: String, val issues: List<PackageIssue>) : MapPackageStatus
}
