package app.songhome.launcher.settings

import app.songhome.launcher.look.DayNight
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
    /**
     * Safe mode: plain. At night with "change look at sunset" on and a night picture that exists: that picture.
     * A known `scene:<id>` mode: that scene. Mode "slideshow" with at least two stored slides: the slideshow.
     * Otherwise the v0.4 rules. Looks at files (the night picture, the slides): call it off the main thread.
     */
    fun resolve(prefs: Prefs, nowMs: Long, safeMode: Boolean, filesDir: File): BackgroundChoice {
        if (safeMode) return BackgroundChoice.Plain
        if (prefs.dayNight && DayNight.phase(nowMs) == DayNight.Phase.NIGHT) {
            val night = prefs.nightWallpaperPath
            if (night != null && File(night).isFile) return BackgroundChoice.Picture(night)
        }
        val mode = prefs.wallpaperMode
        if (mode == "slideshow") {
            val dir = File(filesDir, Slideshow.DIR)
            if (Slideshow.slides(dir).size >= 2) return BackgroundChoice.Slideshow(dir, prefs.slideshowMinutes)
        }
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
