package ir.bushehrnavigator.map.pack

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MapStyleBuilderTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun tilesUrlIsALocalPmtilesFileUrl() {
        assertEquals("pmtiles://file:///data/pkg/tiles.pmtiles", MapStyleBuilder.tilesUrl(File("/data/pkg/tiles.pmtiles")))
    }

    @Test
    fun builtStyleIsValidJsonPointingAtTheLocalFileOnly() {
        val dir = SamplePackageFixture.copyTo(temp.root)
        val manifest = (MapPackageManifestParser.parse(File(dir, "manifest.json").readText()) as ManifestParseResult.Success).manifest
        val installed = InstalledPackage(manifest, dir)

        for (theme in MapTheme.entries) {
            val text = MapStyleBuilder.build(installed, theme)
            val json = JSONObject(text)
            val url = json.getJSONObject("sources").getJSONObject("bushehr-sample").getString("url")
            assertTrue(url.startsWith("pmtiles://file://"))
            assertTrue(url.endsWith("/tiles.pmtiles"))
            assertFalse(text.contains(MapStyleBuilder.TILES_PLACEHOLDER))
            assertFalse("no remote address may remain", Regex("(?i)https?://").containsMatchIn(text))
        }
    }

    @Test
    fun pathsWithQuotesStayValidJson() {
        val style = MapStyleBuilder.build("""{"url":"{{TILES_URL}}"}""", File("/odd\"dir/t.pmtiles"))
        assertTrue(JSONObject(style).getString("url").contains("odd\"dir"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun templateWithoutPlaceholderIsRejected() {
        MapStyleBuilder.build("""{"version":8}""", File("/x"))
    }

    @Test
    fun noPackageStyleHasNoSourcesAndNoNetwork() {
        for (theme in MapTheme.entries) {
            val text = MapStyleBuilder.noPackage(theme)
            val json = JSONObject(text)
            assertEquals(0, json.getJSONObject("sources").length())
            assertEquals(1, json.getJSONArray("layers").length())
            assertFalse(text.contains("http"))
        }
    }
}
