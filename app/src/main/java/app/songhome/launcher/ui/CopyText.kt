package app.songhome.launcher.ui

import android.app.Activity
import android.widget.Toast
import app.songhome.launcher.Background
import app.songhome.launcher.SettingsActivity

/** Copies a command to the clipboard. Clipboard access is a binder call: off the main thread. */
object CopyText {
    fun copy(activity: Activity, text: String) {
        val ctx = activity.applicationContext
        fun toast(s: String) = Toast.makeText(activity, s, Toast.LENGTH_SHORT).show()
        Background.run(onError = { if (!activity.isDestroyed) toast(SettingsActivity.COPY_FAILED) }) {
            SettingsActivity.clipboardWriter(ctx, text)
            Background.post { if (!activity.isDestroyed) toast(SettingsActivity.COPIED) }
        }
    }
}
