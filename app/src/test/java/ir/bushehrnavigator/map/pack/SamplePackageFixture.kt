package ir.bushehrnavigator.map.pack

import org.json.JSONObject
import java.io.File

/** Gives tests a throw-away copy of the real sample package committed under the debug assets. */
object SamplePackageFixture {
    /** Unit tests run with the module directory (app/) as working directory. */
    val original = File("src/debug/assets/map-sample/bushehr-sample")

    fun copyTo(parent: File, directoryName: String = "bushehr-sample-boundary"): File {
        val target = File(parent, directoryName)
        original.copyRecursively(target, overwrite = true)
        return target
    }

    fun rewriteManifest(directory: File, edit: (JSONObject) -> Unit) {
        val file = File(directory, "manifest.json")
        val json = JSONObject(file.readText())
        edit(json)
        file.writeText(json.toString(2))
    }

    /** Replaces a style file and updates its recorded checksum so only the content is wrong. */
    fun replaceStyle(directory: File, theme: String, text: String) {
        val name = "style-$theme.json"
        File(directory, name).writeText(text)
        val hash = Hashing.sha256(File(directory, name))
        rewriteManifest(directory) { it.getJSONObject("styles").getJSONObject(theme).put("sha256", hash) }
    }
}
