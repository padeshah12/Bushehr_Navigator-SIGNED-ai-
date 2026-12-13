package ir.bushehrnavigator.map.pack

import java.io.File

/**
 * Turns a package style template into the style JSON handed to MapLibre.
 *
 * Package styles carry a single {{TILES_URL}} placeholder. It is replaced with a local
 * pmtiles://file:// URL, so a style can never point the renderer at the network.
 */
object MapStyleBuilder {
    const val TILES_PLACEHOLDER = "{{TILES_URL}}"

    /** Replaced with a local glyph URL template; `{fontstack}` and `{range}` stay for the renderer. */
    const val GLYPHS_PLACEHOLDER = "{{GLYPHS_URL}}"

    fun tilesUrl(tilesFile: File): String = "pmtiles://file://" + tilesFile.absolutePath

    /** Glyph files are flat in the package directory, so one template covers every font and range. */
    fun glyphsUrl(directory: File): String = "file://" + directory.absolutePath + "/glyph-{fontstack}-{range}.pbf"

    fun build(template: String, tilesFile: File, glyphsDirectory: File? = tilesFile.absoluteFile.parentFile): String {
        require(template.contains(TILES_PLACEHOLDER)) { "style has no $TILES_PLACEHOLDER placeholder" }
        var result = template.replace(TILES_PLACEHOLDER, escapeForJsonString(tilesUrl(tilesFile)))
        if (result.contains(GLYPHS_PLACEHOLDER)) {
            requireNotNull(glyphsDirectory) { "style needs glyphs but no directory was given" }
            result = result.replace(GLYPHS_PLACEHOLDER, escapeForJsonString(glyphsUrl(glyphsDirectory)))
        }
        return result
    }

    fun build(pkg: InstalledPackage, theme: MapTheme): String =
        build(pkg.styleFile(theme).readText(Charsets.UTF_8), pkg.tilesFile)

    /**
     * Background-only style shown when no package is installed. It contains no map data on purpose:
     * the UI must say the package is missing instead of pretending there is a map.
     */
    fun noPackage(theme: MapTheme): String {
        val color = if (theme == MapTheme.DARK) "#101A20" else "#E8EEF0"
        return """{"version":8,"name":"Bushehr Navigator · no map package","sources":{},""" +
            """"layers":[{"id":"background","type":"background","paint":{"background-color":"$color"}}]}"""
    }

    private fun escapeForJsonString(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")
}
