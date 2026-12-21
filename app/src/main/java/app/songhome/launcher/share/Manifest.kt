package app.songhome.launcher.share

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.temporal.ChronoUnit

/** The `manifest.json` of a theme or backup file. */
object ShareManifest {
    const val FORMAT_THEME = "songhome-theme"
    const val FORMAT_BACKUP = "songhome-backup"
    const val APP_VERSION = "0.9.0"
    const val APP_VERSION_CODE = 11
    const val MAX_NAME = 40

    fun json(format: String, name: String, now: Instant): String = JsonObject(
        linkedMapOf(
            "format" to JsonPrimitive(format),
            "formatVersion" to JsonPrimitive(ShareZip.FORMAT_VERSION),
            "appVersion" to JsonPrimitive(APP_VERSION),
            "appVersionCode" to JsonPrimitive(APP_VERSION_CODE),
            "created" to JsonPrimitive(now.truncatedTo(ChronoUnit.SECONDS).toString()),
            "name" to JsonPrimitive(name.take(MAX_NAME)),
        )
    ).toString()
}

/** A checked `manifest.json` read from a theme or backup file. */
data class Manifest(val format: String, val formatVersion: Int, val name: String, val created: String)
