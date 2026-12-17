package ir.bushehrnavigator.map.pack

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MapPackageManifestParserTest {
    private val sampleText = File(SamplePackageFixture.original, "manifest.json").readText()

    private fun parse(edit: (JSONObject) -> Unit): ManifestParseResult {
        val json = JSONObject(sampleText)
        edit(json)
        return MapPackageManifestParser.parse(json.toString())
    }

    private fun failure(edit: (JSONObject) -> Unit): String =
        (parse(edit) as ManifestParseResult.Failure).message

    @Test
    fun parsesTheCommittedSampleManifest() {
        val manifest = (MapPackageManifestParser.parse(sampleText) as ManifestParseResult.Success).manifest
        assertEquals("bushehr-sample-boundary", manifest.packageId)
        assertEquals(PackageKind.STREET, manifest.kind)
        assertEquals(CoverageKind.SAMPLE, manifest.coverageKind)
        assertEquals(BoundaryStatus.UNAPPROVED_CANDIDATE, manifest.boundary.status)
        assertEquals("pmtiles", manifest.tiles.format)
        assertTrue(manifest.bounds.isValid)
        assertTrue(manifest.bounds.contains(manifest.center.longitude, manifest.center.latitude))
    }

    @Test
    fun sampleIsNeverProductionReady() {
        val manifest = (MapPackageManifestParser.parse(sampleText) as ManifestParseResult.Success).manifest
        assertEquals(ProductionReadiness.SAMPLE_ONLY, manifest.readiness)
        assertTrue(manifest.layers.files().isEmpty())
    }

    @Test
    fun provinceWithUnapprovedBoundaryIsNotReady() {
        val manifest = (parse { it.getJSONObject("coverage").put("kind", "province") } as ManifestParseResult.Success).manifest
        assertEquals(ProductionReadiness.BOUNDARY_UNAPPROVED, manifest.readiness)
    }

    @Test
    fun operationalOsmBoundaryIsParsedButNeverMeansApprovedOrLicenceReviewed() {
        val operational = (parse {
            it.getJSONObject("coverage").put("kind", "province")
            it.getJSONObject("boundary").put("status", "operational-osm")
        } as ManifestParseResult.Success).manifest
        assertEquals(BoundaryStatus.OPERATIONAL_OSM, operational.boundary.status)
        // the boundary decision does not replace the ODbL review: still not ready for production
        assertEquals(ProductionReadiness.LICENSE_UNREVIEWED, operational.readiness)

        val reviewed = (parse {
            it.getJSONObject("coverage").put("kind", "province")
            it.getJSONObject("boundary").put("status", "operational-osm")
            it.getJSONObject("license").put("redistributionReviewed", true)
        } as ManifestParseResult.Success).manifest
        assertEquals(ProductionReadiness.READY, reviewed.readiness)

        val sample = (parse { it.getJSONObject("boundary").put("status", "operational-osm") } as ManifestParseResult.Success).manifest
        assertEquals(ProductionReadiness.SAMPLE_ONLY, sample.readiness)
    }

    @Test
    fun provinceNeedsApprovedBoundaryAndReviewedLicenceToBeReady() {
        val approved = (parse {
            it.getJSONObject("coverage").put("kind", "province")
            it.getJSONObject("boundary").put("status", "approved")
        } as ManifestParseResult.Success).manifest
        assertEquals(ProductionReadiness.LICENSE_UNREVIEWED, approved.readiness)

        val ready = (parse {
            it.getJSONObject("coverage").put("kind", "province")
            it.getJSONObject("boundary").put("status", "approved")
            it.getJSONObject("license").put("redistributionReviewed", true)
        } as ManifestParseResult.Success).manifest
        assertEquals(ProductionReadiness.READY, ready.readiness)
    }

    @Test
    fun rejectsUnsupportedSchemaVersion() {
        assertTrue(failure { it.put("schemaVersion", 2) }.contains("schemaVersion"))
    }

    @Test
    fun rejectsSatelliteUntilALicensedSourceExists() {
        assertTrue(failure { it.put("kind", "satellite") }.contains("kind"))
    }

    @Test
    fun rejectsMissingAndMistypedFields() {
        assertTrue(failure { it.remove("packageId") }.contains("packageId"))
        assertTrue(failure { it.put("version", "one") }.contains("version"))
        assertTrue(failure { it.put("bounds", org.json.JSONArray(listOf(1, 2, 3))) }.contains("bounds"))
        assertTrue(failure { it.getJSONObject("layers").getJSONObject("roads").put("status", "maybe") }.contains("roads"))
    }

    @Test
    fun rejectsInvalidJson() {
        assertTrue(MapPackageManifestParser.parse("{not json") is ManifestParseResult.Failure)
    }

    @Test
    fun includedLayerRequiresFileAndChecksum() {
        assertTrue(failure { it.getJSONObject("layers").getJSONObject("places").put("status", "included") }.contains("file"))
    }
}
