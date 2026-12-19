package app.songhome.launcher.safety

import android.util.Log
import java.io.File

/**
 * Looks for `RESTORE_BYD_HOME.txt` (any letter case) at the root of a mounted USB volume under
 * [storageRoot] (`/storage`). `emulated` and `self` are internal storage, not a USB stick. This does
 * file IO: never call it on a main thread.
 */
open class RescueScanner(private val storageRoot: File = File("/storage")) {
    open fun findRescueFile(): File? {
        val volumes = try {
            storageRoot.listFiles()
        } catch (t: Throwable) {
            Log.w(GuardService.TAG, "cannot list $storageRoot", t)
            null
        } ?: return null
        for (volume in volumes) {
            if (volume.name == "emulated" || volume.name == "self") continue
            val entries = try {
                if (volume.isDirectory) volume.listFiles() else null
            } catch (t: Throwable) {
                Log.w(GuardService.TAG, "cannot list volume ${volume.name}", t)
                null
            } ?: continue // unreadable volume: skip it, keep looking
            entries.firstOrNull { it.name.equals(RESCUE_FILE_NAME, ignoreCase = true) && it.isFile }
                ?.let { return it }
        }
        return null
    }

    companion object {
        const val RESCUE_FILE_NAME = "RESTORE_BYD_HOME.txt"

        /** Seam so tests can point the guard's scanner at a temp dir. */
        @Volatile
        var factory: () -> RescueScanner = { RescueScanner() }
    }
}
