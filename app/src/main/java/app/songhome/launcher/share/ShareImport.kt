package app.songhome.launcher.share

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import app.songhome.launcher.R
import app.songhome.launcher.apps.Folders
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.layout.PageStore
import app.songhome.launcher.people.PeoplePhotos
import app.songhome.launcher.photos.PhotoFrames
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.SlideImporter
import app.songhome.launcher.settings.Slideshow
import app.songhome.launcher.settings.VideoFiles
import app.songhome.launcher.settings.VideoRejectedException
import app.songhome.launcher.settings.VideoRules
import app.songhome.launcher.settings.WallpaperFiles
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale

/**
 * Turns a theme or backup file from a USB stick into a staged folder `files/share/staging-<n>/` that mirrors the final files
 * (plus `prefs.json`, `manifest.json` and, for a backup, `usage.json`), ready for [ShareSwap.apply]. The source is first copied
 * to `files/share/incoming.zip` (a pulled stick can't change it while it is read), read with [ShareZipReader], and then
 * every part is checked and re-written by Song Home: prefs through [PrefsCodec], layouts with the strict per-card decode and
 * `LayoutEngine` validity (and the theme strip), pictures through the wallpaper checks, the video through [VideoFiles.install],
 * slides / night picture / people / frames decoded and re-encoded as JPEG. One failure fails the whole file and leaves no
 * staging behind. Disk and decode work: off the main thread only (the share jobs' thread).
 */
object ShareImport {
    sealed class Result
    /** A checked file, staged in [dir]. */
    class Staged(val dir: File, val kind: ShareVolumes.Kind, val name: String) : Result()
    data class Failed(@StringRes val reason: Int) : Result()

    /** What a staged folder replaces (written to its `manifest.json`). */
    const val GROUP_LOOK = "look"
    const val GROUP_LAYOUTS = "layouts"
    const val GROUP_PERSONAL = "personal"

    private const val SPACE_MARGIN = 32 * ShareZip.MIB
    private val PAGE_ENTRY = Regex("^layouts/page-(landscape|portrait)-([a-z0-9]{8})\\.json$")
    private val SLIDE_ENTRY = Regex("^media/slideshow/slide-[0-2][0-9]\\.jpg$")
    private val PEOPLE_ENTRY = Regex("^people/([a-z0-9]{8}\\.jpg)$")
    private val FRAME_ENTRY = Regex("^frames/([a-z0-9]{8})/(slide-[0-2][0-9]\\.jpg)$")
    private val json = Json { ignoreUnknownKeys = true }

    private class Fail(@StringRes val reason: Int) : Exception()

    /** Test seams; restored by [resetForTest]. [afterCopy] runs once the source has been copied to `incoming.zip`. */
    @Volatile internal var afterCopy: (() -> Unit)? = null
    @Volatile internal var usableSpace: (File) -> Long = { it.usableSpace }

    internal fun resetForTest() {
        afterCopy = null
        usableSpace = { it.usableSpace }
    }

    fun stage(
        ctx: Context, source: File, kind: ShareVolumes.Kind, withLayouts: Boolean,
        progress: (Int) -> Unit, cancelled: () -> Boolean,
    ): Result {
        val app = ctx.applicationContext
        val share = ShareSwap.shareDir(app)
        ShareRecovery.recoverIfNeeded(app)
        if (!ShareSwap.cleanLeftovers(app)) return Failed(R.string.share_apply_failed)
        val incoming = File(share, ShareSwap.INCOMING)
        var staging: File? = null
        try {
            if (!source.isFile) throw Fail(R.string.share_usb_removed)
            val size = source.length()
            if (size > ShareZip.MAX_SOURCE_BYTES) throw Fail(R.string.share_too_big)
            if (usableSpace(app.filesDir) < 2 * size + SPACE_MARGIN) throw Fail(R.string.share_no_space_car)
            share.mkdirs()
            progress(0)
            copySource(source, incoming, size, progress, cancelled)
            afterCopy?.invoke()
            if (cancelled()) throw Fail(R.string.share_cancelled)
            staging = ShareSwap.newStagingDir(app)
            val raw = File(staging, "raw")
            val read = when (val r = ShareZipReader(incoming, kind, raw).read(cancelled)) {
                is ShareZipReader.Read.Bad -> throw Fail(r.reason)
                is ShareZipReader.Read.Ok -> r
            }
            incoming.delete()
            progress(50)
            build(app, read, staging, kind, withLayouts || kind == ShareVolumes.Kind.BACKUP, progress, cancelled)
            raw.deleteRecursively()
            progress(100)
            return Staged(staging, kind, read.manifest.name)
        } catch (e: Fail) {
            staging?.deleteRecursively()
            incoming.delete()
            return Failed(e.reason)
        } catch (e: IOException) {
            Log.w(TAG, "import failed", e)
            staging?.deleteRecursively()
            incoming.delete()
            val msg = e.message.orEmpty()
            return Failed(if (msg.contains("ENOSPC") || msg.contains("No space", ignoreCase = true)) R.string.share_no_space_car else R.string.share_apply_failed)
        } catch (e: RuntimeException) {
            Log.w(TAG, "import failed", e)
            staging?.deleteRecursively()
            incoming.delete()
            return Failed(R.string.share_damaged)
        }
    }

    /** The source to `incoming.zip`, counting real bytes (a file that grows past the cap while copied stops). */
    private fun copySource(source: File, target: File, size: Long, progress: (Int) -> Unit, cancelled: () -> Boolean) {
        val input = try { source.inputStream() } catch (e: IOException) { throw Fail(R.string.share_usb_removed) }
        input.use { inp ->
            FileOutputStream(target).use { out ->
                val buf = ByteArray(64 * 1024)
                var n = 0L
                while (true) {
                    if (cancelled()) throw Fail(R.string.share_cancelled)
                    val r = try { inp.read(buf) } catch (e: IOException) { throw Fail(R.string.share_usb_removed) }
                    if (r < 0) break
                    n += r
                    if (n > ShareZip.MAX_SOURCE_BYTES) throw Fail(R.string.share_too_big)
                    out.write(buf, 0, r)
                    if (size > 0) progress(minOf(40L, n * 40 / size).toInt())
                }
                out.fd.sync()
            }
        }
    }

    private fun build(
        app: Context, read: ShareZipReader.Read.Ok, staging: File, kind: ShareVolumes.Kind, layouts: Boolean,
        progress: (Int) -> Unit, cancelled: () -> Boolean,
    ) {
        val backup = kind == ShareVolumes.Kind.BACKUP
        val scope = if (backup) PrefsCodec.Scope.BACKUP else PrefsCodec.Scope.THEME
        val prefsObj = read.json["prefs.json"]?.let { parseObject(it) } ?: JsonObject(emptyMap())
        val decoded = PrefsCodec.decode(prefsObj, scope)
        val wallpaperKind = decoded[PrefsCodec.WALLPAPER_KIND] as? String ?: "none"

        // ---- personal files of a backup (the folders first: the layouts need their ids) ----
        var folderIds: Set<String>
        if (backup) {
            val folders = read.json["folders.json"]?.let { Folders.decodeForImport(it) ?: throw Fail(R.string.share_damaged) }
            if (folders != null) File(staging, "folders.json").writeText(Folders.encode(folders))
            folderIds = folders.orEmpty().map { it.id }.toSet()
            read.json["language.json"]?.let { File(staging, "language.json").writeText(language(it)) }
            File(staging, ShareSwap.USAGE_FILE).writeText(usage(read.json["usage.json"]))
        } else {
            folderIds = if (layouts) Folders.ensureLoaded(app).map { it.id }.toSet() else emptySet()
        }
        if (cancelled()) throw Fail(R.string.share_cancelled)

        // ---- layouts ----
        if (layouts) stageLayouts(read.json, staging, theme = !backup, folderIds = folderIds)
        progress(60)

        // ---- wallpaper media ----
        val dm = app.resources.displayMetrics
        when (wallpaperKind) {
            "picture" -> {
                val src = listOf("jpg", "png", "webp").firstNotNullOfOrNull { read.media["media/wallpaper.$it"] } ?: throw Fail(R.string.share_damaged)
                try {
                    WallpaperFiles.installFile(app, src, WallpaperFiles.STORED_NAME, null, null, null, dir = staging) { tmp ->
                        if (WallpaperFiles.plan(tmp.path, dm.widthPixels, dm.heightPixels) == null) throw IOException("not a usable image")
                    }
                } catch (e: Exception) {
                    throw Fail(R.string.share_picture_bad)
                }
            }
            "video" -> {
                val src = read.media["media/wallpaper.mp4"] ?: throw Fail(R.string.share_damaged)
                val r = VideoFiles.install(app, src, dir = staging)
                r.exceptionOrNull()?.let { e -> throw Fail((e as? VideoRejectedException)?.reason ?: VideoRules.UNREADABLE) }
            }
            "slideshow" -> {
                val slides = read.media.keys.filter { SLIDE_ENTRY.matches(it) }.sorted().take(Slideshow.MAX_SLIDES)
                if (slides.size < 2) throw Fail(R.string.share_damaged)
                val dir = File(staging, Slideshow.DIR).apply { mkdirs() }
                slides.forEachIndexed { i, name ->
                    if (cancelled()) throw Fail(R.string.share_cancelled)
                    reencode(read.media.getValue(name), File(dir, "slide-%02d.jpg".format(Locale.ROOT, i)), Slideshow.SLIDE_MAX_SIDE)
                }
            }
        }
        val night = read.media["media/night.jpg"]
        if (night != null) reencode(night, File(staging, WallpaperFiles.NIGHT_NAME), Slideshow.SLIDE_MAX_SIDE)
        progress(80)

        if (backup) {
            for ((name, f) in read.media) {
                if (cancelled()) throw Fail(R.string.share_cancelled)
                PEOPLE_ENTRY.matchEntire(name)?.let { m ->
                    reencode(f, File(File(staging, PeoplePhotos.DIR).apply { mkdirs() }, m.groupValues[1]), PeoplePhotos.SIZE)
                }
                FRAME_ENTRY.matchEntire(name)?.let { m ->
                    val dir = File(File(staging, PhotoFrames.DIR), m.groupValues[1]).apply { mkdirs() }
                    reencode(f, File(dir, m.groupValues[2]), PhotoFrames.MAX_SIDE)
                }
            }
        }

        // ---- prefs and what this file replaces ----
        val sp = app.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
        val current = try { sp.all } catch (e: RuntimeException) { emptyMap<String, Any?>() }
        val values = LinkedHashMap<String, Any?>()
        for (k in PrefsCodec.keyNames(scope)) {
            values[k] = when {
                decoded.containsKey(k) -> decoded[k]
                prefsObj.containsKey(k) -> current[k] // present but not acceptable: the car keeps its own value
                else -> null // absent: the default
            }
        }
        val files = app.filesDir
        val (path, video, mode) = when {
            wallpaperKind == "picture" -> Triple(File(files, WallpaperFiles.STORED_NAME).path, false, null)
            wallpaperKind == "video" -> Triple(File(files, VideoFiles.STORED_NAME).path, true, null)
            wallpaperKind == "slideshow" -> Triple(null, null, "slideshow")
            wallpaperKind.startsWith("scene:") -> Triple(null, null, wallpaperKind)
            else -> Triple(null, null, null)
        }
        values["wallpaperPath"] = path
        values["wallpaperIsVideo"] = video
        values["wallpaperMode"] = mode
        values["nightWallpaperPath"] = if (night != null) File(files, WallpaperFiles.NIGHT_NAME).path else null
        values["videoFailures"] = null
        values["videoDisabled"] = null
        values["videoDeaths"] = null
        if (backup) values["valetOn"] = false
        File(staging, ShareSwap.PREFS_FILE).writeText(PrefValues.encode(values))
        val groups = listOfNotNull(GROUP_LOOK, if (layouts) GROUP_LAYOUTS else null, if (backup) GROUP_PERSONAL else null)
        File(staging, ShareSwap.MANIFEST_FILE).writeText(ShareSwap.stagedManifest(if (backup) "restore" else "apply", groups, usage = backup))
    }

    private fun parseObject(text: String): JsonObject =
        try { json.parseToJsonElement(text) as? JsonObject } catch (e: Exception) { null } ?: throw Fail(R.string.share_damaged)

    /** Page 1, the page manifest and every listed page of both orientations: all must read cleanly, or the file is damaged. */
    private fun stageLayouts(entries: Map<String, String>, staging: File, theme: Boolean, folderIds: Set<String>) {
        val check = File(staging, "check").apply { mkdirs() }
        for ((name, text) in entries) {
            when {
                name == "layouts/landscape.json" -> File(check, "layout-landscape.json").writeText(text)
                name == "layouts/portrait.json" -> File(check, "layout-portrait.json").writeText(text)
                name == "layouts/pages-landscape.json" || name == "layouts/pages-portrait.json" -> File(check, name.removePrefix("layouts/")).writeText(text)
                PAGE_ENTRY.matches(name) -> File(check, name.removePrefix("layouts/")).writeText(text)
            }
        }
        val store = LayoutStore(check)
        val pages = PageStore(check)
        val out = File(staging, "layouts").apply { mkdirs() }
        val outStore = LayoutStore(out)
        val outPages = PageStore(out)
        fun fix(l: HomeLayout): HomeLayout {
            val stripped = if (theme) LayoutCodec.forTheme(l) else LayoutCodec.forExport(l)
            fun keep(entry: String) = Folders.idOf(entry)?.let { it in folderIds } ?: true
            return stripped.copy(
                cards = stripped.cards.map { c -> if (c.apps.isEmpty()) c else c.copy(apps = c.apps.filter(::keep)) }
                    .map { c -> if (c.type == CardType.WIDGET) c.copy(widgetId = 0) else c },
                dock = stripped.dock.filter(::keep),
            )
        }
        for (o in Orientation.values()) {
            val n = if (o == Orientation.LANDSCAPE) "landscape" else "portrait"
            val page1 = (store.loadStrict(o) as? LayoutStore.Strict.Loaded)?.layout ?: throw Fail(R.string.share_damaged)
            val ids = pages.manifestIds(o) ?: throw Fail(R.string.share_damaged)
            val extras = ids.map { id -> id to ((pages.loadPageStrict(o, id) as? LayoutStore.Strict.Loaded)?.layout ?: throw Fail(R.string.share_damaged)) }
            outStore.saveFile(File(out, "layout-$n.json"), fix(page1))
            if (ids.isNotEmpty()) outPages.saveManifest(o, ids)
            for ((id, l) in extras) outPages.savePage(o, id, fix(l))
        }
        check.deleteRecursively()
    }

    /** Decodes [src] (checked like a wallpaper) and writes it as an upright JPEG no longer than [maxSide]; else the file fails. */
    private fun reencode(src: File, out: File, maxSide: Int) {
        out.parentFile?.mkdirs()
        if (!SlideImporter.convert(src, out, maxSide)) throw Fail(R.string.share_picture_bad)
    }

    /** `language.json` rewritten from its two known fields; anything else is damage. */
    private fun language(text: String): String {
        val o = try { JSONObject(text) } catch (e: Exception) { throw Fail(R.string.share_damaged) }
        val lang = o.optString("lang")
        val digits = o.optString("digits")
        if (lang !in setOf("system", "en", "ar") || digits !in setOf("latn", "arab")) throw Fail(R.string.share_damaged)
        return "{\"lang\":\"$lang\",\"digits\":\"$digits\"}"
    }

    /** Launch counts: component → positive count, at most 500, rewritten. */
    private fun usage(text: String?): String {
        if (text == null) return "{}"
        val o = parseObject(text)
        val out = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
        for ((k, v) in o) {
            val n = (v as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull ?: continue
            if (n > 0 && k.length in 1..400 && out.size < app.songhome.launcher.apps.UsageCounts.MAX_USAGE_ENTRIES) out[k] = JsonPrimitive(n)
        }
        return JsonObject(out).toString()
    }

    private const val TAG = "SongHome"
}
