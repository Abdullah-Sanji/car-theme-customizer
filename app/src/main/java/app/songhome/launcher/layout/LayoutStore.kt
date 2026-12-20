package app.songhome.launcher.layout

import android.util.Log
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class LayoutStore(private val dir: File, private val lookup: app.songhome.launcher.apps.AppLookup? = null) {
    private val json = Json { ignoreUnknownKeys = true }

    sealed class Strict {
        object Absent : Strict()
        data class Loaded(val layout: HomeLayout) : Strict()
        object Failed : Strict()
    }

    /** Never throws: missing, unreadable or corrupt files give the default layout. */
    fun load(o: Orientation): HomeLayout = try {
        val f = file(o)
        val decoded = if (f.isFile) decode(f.readText()) else null
        if (decoded != null && LayoutEngine.isValid(decoded, GridSpec.forOrientation(o))) decoded
        else DefaultLayouts.forOrientation(o, DefaultLayouts.dockFor(lookup))
    } catch (e: Exception) {
        DefaultLayouts.forOrientation(o, DefaultLayouts.dockFor(lookup))
    }

    /** Like [load] but says whether the file was absent, good or unusable (never substitutes a default). */
    fun loadStrict(o: Orientation): Strict = try {
        val f = file(o)
        if (!f.exists()) Strict.Absent else {
            val skipped = IntArray(1)
            val decoded = decode(f.readText(), skipped)
            // A skipped card may be a widget whose id cleanup would then delete: treat the file as unusable.
            if (skipped[0] == 0 && LayoutEngine.isValid(decoded, GridSpec.forOrientation(o))) Strict.Loaded(decoded) else Strict.Failed
        }
    } catch (e: Exception) {
        Strict.Failed
    }

    /** Each card decodes on its own: an unknown or damaged card is skipped, not fatal. */
    private fun decode(text: String, skipped: IntArray? = null): HomeLayout {
        val root = json.parseToJsonElement(text).jsonObject
        val cards = (root["cards"] as JsonArray).mapNotNull { el ->
            try {
                json.decodeFromJsonElement(Card.serializer(), el)
            } catch (e: Exception) {
                Log.w("SongHome", "skipping unreadable card", e)
                if (skipped != null) skipped[0]++
                null
            }
        }
        val dock = json.decodeFromJsonElement(
            ListSerializer(String.serializer()),
            root["dock"] ?: throw IllegalArgumentException("no dock"),
        )
        return HomeLayout(cards, dock)
    }

    /** Atomic: writes `<name>.tmp` in the same dir, then renames over the target. */
    fun save(o: Orientation, l: HomeLayout) {
        dir.mkdirs()
        val target = file(o)
        if (target.isFile) {
            val backup = File(dir, target.name + ".pre-v0.4")
            if (!backup.exists()) {
                try {
                    Files.copy(target.toPath(), backup.toPath())
                } catch (e: Exception) {
                    Log.w("SongHome", "couldn't keep ${backup.name}", e)
                }
            }
        }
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
