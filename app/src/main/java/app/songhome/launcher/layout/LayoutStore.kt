package app.songhome.launcher.layout

import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class LayoutStore(private val dir: File, private val lookup: app.songhome.launcher.apps.AppLookup? = null) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Never throws: missing, unreadable or corrupt files give the default layout. */
    fun load(o: Orientation): HomeLayout = try {
        val f = file(o)
        val decoded = if (f.isFile) json.decodeFromString(HomeLayout.serializer(), f.readText()) else null
        if (decoded != null && LayoutEngine.isValid(decoded, GridSpec.forOrientation(o))) decoded
        else DefaultLayouts.forOrientation(o, DefaultLayouts.dockFor(lookup))
    } catch (e: Exception) {
        DefaultLayouts.forOrientation(o, DefaultLayouts.dockFor(lookup))
    }

    /** Atomic: writes `<name>.tmp` in the same dir, then renames over the target. */
    fun save(o: Orientation, l: HomeLayout) {
        dir.mkdirs()
        val target = file(o)
        val tmp = File(dir, target.name + ".tmp")
        FileOutputStream(tmp).use {
            it.write(json.encodeToString(HomeLayout.serializer(), l).toByteArray())
            it.fd.sync()
        }
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun file(o: Orientation) =
        File(dir, if (o == Orientation.LANDSCAPE) "layout-landscape.json" else "layout-portrait.json")
}
