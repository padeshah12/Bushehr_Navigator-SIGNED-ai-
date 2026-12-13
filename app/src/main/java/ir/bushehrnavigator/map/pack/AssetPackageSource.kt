package ir.bushehrnavigator.map.pack

import android.content.res.AssetManager
import java.io.InputStream

/** Installs a package that ships inside the APK. Used only for the debug sample package. */
class AssetPackageSource(
    private val assets: AssetManager,
    private val basePath: String
) : PackageSource {
    override val label: String get() = "asset:$basePath"

    override fun open(name: String): InputStream {
        require(FileNames.isSafe(name)) { "unsafe file name '$name'" }
        return assets.open("$basePath/$name")
    }
}
