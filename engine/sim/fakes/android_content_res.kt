package android.content.res

import java.io.File
import java.io.InputStream

/** The app's own assets, read from the repository. */
class AssetManager {
    fun open(name: String): InputStream = File(System.getProperty("sim.assets"), name).inputStream()
}
