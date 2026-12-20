package app.songhome.launcher.settings

import java.io.File

/** What Home shows behind the cards. */
sealed class BackgroundChoice {
    object Plain : BackgroundChoice()
    data class Picture(val path: String) : BackgroundChoice()
    data class Video(val path: String) : BackgroundChoice()
    data class Scene(val id: String) : BackgroundChoice()
    data class Slideshow(val dir: File, val minutes: Int) : BackgroundChoice()
}

object BackgroundResolver {
    /** Safe mode: plain. A known `scene:<id>` mode: that scene. Otherwise the v0.4 rules. Pure: no disk access. */
    fun resolve(prefs: Prefs, nowMs: Long, safeMode: Boolean, filesDir: File): BackgroundChoice {
        if (safeMode) return BackgroundChoice.Plain
        val mode = prefs.wallpaperMode
        if (mode.startsWith("scene:")) {
            val id = mode.removePrefix("scene:")
            return if (id in app.songhome.launcher.ui.scenes.Scenes.IDS) BackgroundChoice.Scene(id) else BackgroundChoice.Plain
        }
        val path = prefs.wallpaperPath ?: return BackgroundChoice.Plain
        if (prefs.wallpaperIsVideo) {
            return if (prefs.videoDisabled) BackgroundChoice.Plain else BackgroundChoice.Video(path)
        }
        return BackgroundChoice.Picture(path)
    }
}
