package ir.bushehrnavigator.map.pack

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

sealed interface ManifestParseResult {
    data class Success(val manifest: MapPackageManifest) : ManifestParseResult
    data class Failure(val message: String) : ManifestParseResult
}

private class ManifestFormatException(message: String) : Exception(message)

/**
 * Strict reader for manifest.json. It checks structure and types only; whether the values make
 * sense (bounds, zoom range, checksums, files) is the validator's job.
 */
object MapPackageManifestParser {
    const val SUPPORTED_SCHEMA_VERSION = 1

    fun parse(text: String): ManifestParseResult = try {
        ManifestParseResult.Success(read(JSONObject(text)))
    } catch (error: ManifestFormatException) {
        ManifestParseResult.Failure(error.message ?: "manifest is malformed")
    } catch (error: JSONException) {
        ManifestParseResult.Failure("manifest is not valid JSON: ${error.message}")
    }

    private fun read(root: JSONObject): MapPackageManifest {
        val schema = root.int("schemaVersion")
        if (schema != SUPPORTED_SCHEMA_VERSION) {
            throw ManifestFormatException("unsupported schemaVersion $schema (supported: $SUPPORTED_SCHEMA_VERSION)")
        }
        val kindWire = root.string("kind")
        val kind = PackageKind.fromWire(kindWire) ?: throw ManifestFormatException("unsupported package kind '$kindWire'")

        val coverage = root.obj("coverage")
        val coverageWire = coverage.string("kind")
        val coverageKind = CoverageKind.fromWire(coverageWire)
            ?: throw ManifestFormatException("unknown coverage kind '$coverageWire'")

        val boundary = root.obj("boundary")
        val boundaryWire = boundary.string("status")
        val boundaryStatus = BoundaryStatus.fromWire(boundaryWire)
            ?: throw ManifestFormatException("unknown boundary status '$boundaryWire'")

        val bounds = root.array("bounds").doubles("bounds", 4)
        val center = root.array("center").doubles("center", 3)

        val tiles = root.obj("tiles")
        val styles = root.obj("styles")
        val license = root.obj("license")
        val layers = root.obj("layers")

        return MapPackageManifest(
            schemaVersion = schema,
            packageId = root.string("packageId"),
            name = root.string("name"),
            nameFa = root.optionalString("nameFa"),
            version = root.int("version"),
            dataDate = root.string("dataDate"),
            createdAt = root.string("createdAt"),
            kind = kind,
            coverageKind = coverageKind,
            coverageDescription = coverage.optionalString("description").orEmpty(),
            bounds = GeoBounds(bounds[0], bounds[1], bounds[2], bounds[3]),
            center = MapCenter(longitude = center[0], latitude = center[1], zoom = center[2]),
            tiles = TileArchiveSpec(
                file = tiles.string("file"),
                format = tiles.string("format"),
                tileType = tiles.string("tileType"),
                sizeBytes = tiles.long("sizeBytes"),
                sha256 = tiles.string("sha256"),
                minZoom = tiles.int("minZoom"),
                maxZoom = tiles.int("maxZoom")
            ),
            lightStyle = styles.obj("light").style(),
            darkStyle = styles.obj("dark").style(),
            boundary = BoundaryInfo(
                status = boundaryStatus,
                source = boundary.optionalString("source"),
                auditReport = boundary.optionalString("auditReport"),
                note = boundary.optionalString("note")
            ),
            license = LicenseInfo(
                dataLicense = license.string("dataLicense"),
                attribution = license.string("attribution"),
                redistributionReviewed = license.bool("redistributionReviewed")
            ),
            layers = DataLayers(
                places = layers.layer("places"),
                roads = layers.layer("roads"),
                routingGraph = layers.layer("routingGraph")
            ),
            glyphs = readGlyphs(root)
        )
    }

    private fun readGlyphs(root: JSONObject): List<GlyphFile> {
        if (!root.has("glyphs") || root.isNull("glyphs")) return emptyList()
        val files = root.obj("glyphs").array("files")
        return List(files.length()) { index ->
            val entry = files.get(index) as? JSONObject
                ?: throw ManifestFormatException("glyphs.files[$index] must be an object")
            GlyphFile(file = entry.string("file"), sha256 = entry.string("sha256"))
        }
    }

    private fun JSONObject.style() = StyleSpec(file = string("file"), sha256 = string("sha256"))

    private fun JSONObject.layer(key: String): DataLayerSpec {
        val layer = obj(key)
        return when (val status = layer.string("status")) {
            "not-included" -> DataLayerSpec.NotIncluded
            "included" -> DataLayerSpec(
                included = true,
                file = layer.string("file"),
                sha256 = layer.string("sha256"),
                engine = layer.optionalString("engine"),
                engineVersion = layer.optionalString("engineVersion")
            )
            else -> throw ManifestFormatException("layers.$key.status '$status' is not 'included' or 'not-included'")
        }
    }

    private fun JSONObject.value(key: String): Any {
        if (!has(key) || isNull(key)) throw ManifestFormatException("missing field '$key'")
        return get(key)
    }

    private fun JSONObject.string(key: String): String {
        val value = value(key)
        if (value !is String || value.isBlank()) throw ManifestFormatException("field '$key' must be a non-empty string")
        return value
    }

    private fun JSONObject.optionalString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = get(key)
        return (value as? String)?.takeIf { it.isNotBlank() }
            ?: throw ManifestFormatException("field '$key' must be a string")
    }

    private fun JSONObject.int(key: String): Int {
        val value = value(key)
        if (value !is Int) throw ManifestFormatException("field '$key' must be an integer")
        return value
    }

    private fun JSONObject.long(key: String): Long {
        val value = value(key)
        return when (value) {
            is Int -> value.toLong()
            is Long -> value
            else -> throw ManifestFormatException("field '$key' must be an integer")
        }
    }

    private fun JSONObject.bool(key: String): Boolean {
        val value = value(key)
        if (value !is Boolean) throw ManifestFormatException("field '$key' must be true or false")
        return value
    }

    private fun JSONObject.obj(key: String): JSONObject {
        val value = value(key)
        if (value !is JSONObject) throw ManifestFormatException("field '$key' must be an object")
        return value
    }

    private fun JSONObject.array(key: String): JSONArray {
        val value = value(key)
        if (value !is JSONArray) throw ManifestFormatException("field '$key' must be an array")
        return value
    }

    private fun JSONArray.doubles(name: String, size: Int): DoubleArray {
        if (length() != size) throw ManifestFormatException("field '$name' must have $size numbers")
        return DoubleArray(size) { index ->
            val value = get(index)
            (value as? Number)?.toDouble() ?: throw ManifestFormatException("field '$name' must contain only numbers")
        }
    }
}
