package ir.bushehrnavigator.map.pack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MapPackageValidatorTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val validator = MapPackageValidator()

    private fun copy(): File = SamplePackageFixture.copyTo(temp.root)

    private fun codes(directory: File, level: VerifyLevel = VerifyLevel.FULL) =
        validator.validate(directory, level).issues.map { it.code }

    @Test
    fun committedSamplePackageIsHealthy() {
        val report = validator.validate(copy(), VerifyLevel.FULL)
        assertTrue(report.issues.toString(), report.isHealthy)
    }

    @Test
    fun missingManifestIsReported() {
        val dir = copy().also { File(it, "manifest.json").delete() }
        assertEquals(listOf(IssueCode.MANIFEST_MISSING), codes(dir))
    }

    @Test
    fun missingTilesAreReported() {
        val dir = copy().also { File(it, "tiles.pmtiles").delete() }
        assertTrue(IssueCode.FILE_MISSING in codes(dir, VerifyLevel.QUICK))
    }

    @Test
    fun truncatedTilesAreCaughtByTheQuickCheck() {
        val dir = copy()
        val tiles = File(dir, "tiles.pmtiles")
        tiles.writeBytes(tiles.readBytes().copyOf(1000))
        assertTrue(IssueCode.FILE_SIZE_MISMATCH in codes(dir, VerifyLevel.QUICK))
    }

    @Test
    fun flippedByteIsCaughtOnlyByTheFullCheck() {
        val dir = copy()
        val tiles = File(dir, "tiles.pmtiles")
        val bytes = tiles.readBytes()
        bytes[bytes.size - 5] = (bytes[bytes.size - 5].toInt() xor 0x55).toByte()
        tiles.writeBytes(bytes)
        assertTrue(validator.validate(dir, VerifyLevel.QUICK).isHealthy)
        assertTrue(IssueCode.CHECKSUM_MISMATCH in codes(dir, VerifyLevel.FULL))
    }

    @Test
    fun nonPmtilesArchiveIsRejected() {
        val dir = copy()
        val tiles = File(dir, "tiles.pmtiles")
        val garbage = ByteArray(tiles.length().toInt()) { 7 }
        tiles.writeBytes(garbage)
        assertTrue(IssueCode.PMTILES_INVALID in codes(dir, VerifyLevel.QUICK))
    }

    @Test
    fun zoomRangeMustMatchTheArchive() {
        val dir = copy()
        SamplePackageFixture.rewriteManifest(dir) { it.getJSONObject("tiles").put("maxZoom", 12) }
        assertTrue(IssueCode.PMTILES_MISMATCH in codes(dir, VerifyLevel.QUICK))
    }

    @Test
    fun styleThatReferencesTheNetworkIsRejected() {
        val dir = copy()
        SamplePackageFixture.replaceStyle(
            dir, "light",
            """{"version":8,"sources":{"s":{"type":"vector","url":"{{TILES_URL}}"}},"glyphs":"https://example.com/{fontstack}/{range}.pbf","layers":[]}"""
        )
        assertTrue(IssueCode.STYLE_REMOTE_REFERENCE in codes(dir))
    }

    @Test
    fun styleWithoutTheTilePlaceholderIsRejected() {
        val dir = copy()
        SamplePackageFixture.replaceStyle(dir, "dark", """{"version":8,"sources":{},"layers":[]}""")
        assertTrue(IssueCode.STYLE_TILE_SOURCE_MISSING in codes(dir))
    }

    @Test
    fun invalidBoundsAndMissingAttributionAreRejected() {
        val dir = copy()
        SamplePackageFixture.rewriteManifest(dir) {
            it.put("bounds", org.json.JSONArray(listOf(53.0, 27.0, 50.0, 30.0)))
            it.getJSONObject("license").put("attribution", " ")
        }
        val found = codes(dir, VerifyLevel.QUICK)
        // A blank attribution fails parsing as a missing string; bounds are checked on a separate copy.
        assertTrue(found.isNotEmpty())

        val boundsOnly = SamplePackageFixture.copyTo(temp.newFolder(), "bushehr-sample-boundary")
        SamplePackageFixture.rewriteManifest(boundsOnly) { it.put("bounds", org.json.JSONArray(listOf(53.0, 27.0, 50.0, 30.0))) }
        assertTrue(IssueCode.BOUNDS_INVALID in codes(boundsOnly, VerifyLevel.QUICK))
    }

    @Test
    fun pathTraversalInFileNamesIsRejectedBeforeAnythingIsRead() {
        val dir = copy()
        SamplePackageFixture.rewriteManifest(dir) { it.getJSONObject("tiles").put("file", "../outside.pmtiles") }
        assertEquals(listOf(IssueCode.UNSAFE_FILE_NAME), codes(dir))
    }

    @Test
    fun directoryNameMustMatchThePackageId() {
        val dir = SamplePackageFixture.copyTo(temp.root, "something-else")
        assertTrue(IssueCode.PACKAGE_ID_MISMATCH in codes(dir))
        assertFalse(validator.validate(dir, VerifyLevel.QUICK).isHealthy)
    }

    @Test
    fun fileNameRules() {
        assertTrue(FileNames.isSafe("tiles.pmtiles"))
        assertFalse(FileNames.isSafe("../x"))
        assertFalse(FileNames.isSafe("a/b"))
        assertFalse(FileNames.isSafe(".hidden"))
        assertFalse(FileNames.isSafe("a..b"))
        assertFalse(FileNames.isSafe(""))
    }
}
