package app.songhome.launcher.share

import android.content.SharedPreferences
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.ui.Corner
import app.songhome.launcher.ui.Font
import app.songhome.launcher.ui.IconShape
import app.songhome.launcher.ui.IconSize
import app.songhome.launcher.ui.TextSize
import app.songhome.launcher.ui.scenes.Scenes
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Which preference keys go into a theme or a backup, and how an incoming value is checked. A key's [Scope] is the smallest file
 * that carries it: THEME keys are in themes and backups, BACKUP keys only in backups, NEVER keys in neither (device paths, the
 * PIN, the lock, valet mode and runtime or safety state). Values coming from a file are validated exactly like `Prefs` clamps
 * them on read; an invalid value is skipped, an unknown key ignored.
 */
object PrefsCodec {
    enum class Scope { THEME, BACKUP, NEVER }
    enum class Type { BOOL, INT, STRING, STRING_SET }

    /** [validate] returns the normalised value, or null when [raw] is not acceptable. */
    class Key(val name: String, val type: Type, val scope: Scope, val validate: (Any) -> Any?)

    /** The synthetic key written for the wallpaper kind (none / picture / video / scene:<id> / slideshow). */
    const val WALLPAPER_KIND = "wallpaper.kind"

    private val PACKAGE = Regex("^[A-Za-z0-9_.]{1,200}$")
    private val KIND = Regex("^(none|picture|video|slideshow|scene:(" + Scenes.IDS.joinToString("|") + "))$")
    private val MODES = setOf("", "slideshow") + Scenes.IDS.map { "scene:$it" }

    private fun bool(): (Any) -> Any? = { it as? Boolean }
    private fun int(range: IntRange): (Any) -> Any? = { (it as? Int)?.takeIf { v -> v in range } }
    private fun anyInt(): (Any) -> Any? = { it as? Int }
    private fun oneOf(values: Collection<String>): (Any) -> Any? = { (it as? String)?.takeIf { v -> v in values } }
    private fun ints(values: Set<Int>): (Any) -> Any? = { (it as? Int)?.takeIf { v -> v in values } }
    private fun never(): (Any) -> Any? = { null }
    private fun strings(max: Int, itemOk: (String) -> Boolean): (Any) -> Any? = { raw ->
        (raw as? Set<*>)?.filterIsInstance<String>()?.filter(itemOk)?.take(max)?.toSet()
    }

    val KEYS: List<Key> = listOf(
        // ---- THEME ----
        Key("accent", Type.INT, Scope.THEME, anyInt()),
        Key("cardTransparency", Type.INT, Scope.THEME, int(0..90)),
        Key("cardCorner", Type.STRING, Scope.THEME, oneOf(Corner.values().map { it.key })),
        Key("cardGlow", Type.BOOL, Scope.THEME, bool()),
        Key("cardShadow", Type.BOOL, Scope.THEME, bool()),
        Key("cardFont", Type.STRING, Scope.THEME, oneOf(Font.values().map { it.key })),
        Key("cardTextSize", Type.STRING, Scope.THEME, oneOf(TextSize.values().map { it.key })),
        Key("iconSize", Type.STRING, Scope.THEME, oneOf(IconSize.values().map { it.key })),
        Key("iconShape", Type.STRING, Scope.THEME, oneOf(IconShape.values().map { it.key })),
        Key("iconLabels", Type.BOOL, Scope.THEME, bool()),
        Key("iconPack", Type.STRING, Scope.THEME) { (it as? String)?.takeIf { s -> s.isEmpty() || PACKAGE.matches(s) } },
        Key("wallpaperMode", Type.STRING, Scope.THEME, oneOf(MODES)),
        Key("slideshowMinutes", Type.INT, Scope.THEME, ints(setOf(1, 5, 15, 60))),
        Key("dayNight", Type.BOOL, Scope.THEME, bool()),
        Key("nightAccent", Type.INT, Scope.THEME, anyInt()),
        Key("dockSlots", Type.INT, Scope.THEME, int(4..8)),
        Key("dockLabels", Type.BOOL, Scope.THEME, bool()),
        Key("dockPortraitPosition", Type.STRING, Scope.THEME, oneOf(listOf("bottom", "left"))),
        Key(WALLPAPER_KIND, Type.STRING, Scope.THEME) { (it as? String)?.takeIf { s -> KIND.matches(s) } },
        // ---- BACKUP only ----
        Key("smootherVideo", Type.BOOL, Scope.BACKUP, bool()),
        Key("showHijri", Type.BOOL, Scope.BACKUP, bool()),
        Key("hijriAdjust", Type.INT, Scope.BACKUP, int(-1..1)),
        Key("swipeUpApps", Type.BOOL, Scope.BACKUP, bool()),
        Key("doubleTapDim", Type.BOOL, Scope.BACKUP, bool()),
        Key("cardQuickOptions", Type.BOOL, Scope.BACKUP, bool()),
        Key("appSort", Type.STRING, Scope.BACKUP, oneOf(listOf("az", "used"))),
        Key("hiddenApps", Type.STRING_SET, Scope.BACKUP, strings(2000) { it.length in 1..400 }),
        Key("greetingName", Type.STRING, Scope.BACKUP) { (it as? String)?.trim()?.take(24)?.trim() },
        Key("greetingLine", Type.STRING, Scope.BACKUP, oneOf(listOf("none", "date", "prayer"))),
        Key("quoteSet", Type.STRING, Scope.BACKUP, oneOf(listOf("all", "en", "ar", "quran"))),
        Key("timerBeep", Type.BOOL, Scope.BACKUP, bool()),
        Key("idleMinutes", Type.INT, Scope.BACKUP, ints(setOf(0, 1, 5, 10, 30))),
        Key("valetApps", Type.STRING_SET, Scope.BACKUP, strings(500) { PACKAGE.matches(it) }),
        Key("valetCards", Type.STRING_SET, Scope.BACKUP, strings(CardType.values().size) { n -> CardType.values().any { it.name == n } }),
        // ---- NEVER ----
        Key("wallpaperPath", Type.STRING, Scope.NEVER, never()),
        Key("wallpaperIsVideo", Type.BOOL, Scope.NEVER, never()),
        Key("nightWallpaperPath", Type.STRING, Scope.NEVER, never()),
        Key("lockPinHash", Type.STRING, Scope.NEVER, never()),
        Key("lockPinSalt", Type.STRING, Scope.NEVER, never()),
        Key("layoutLocked", Type.BOOL, Scope.NEVER, never()),
        Key("valetOn", Type.BOOL, Scope.NEVER, never()),
        Key("timers", Type.STRING, Scope.NEVER, never()),
        Key("videoFailures", Type.INT, Scope.NEVER, never()),
        Key("videoDisabled", Type.BOOL, Scope.NEVER, never()),
        Key("videoDeaths", Type.INT, Scope.NEVER, never()),
        Key("firstRunDone", Type.BOOL, Scope.NEVER, never()),
        Key("homeButtonRedirect", Type.BOOL, Scope.NEVER, never()),
    )

    private fun carries(file: Scope, key: Scope): Boolean = when (file) {
        Scope.THEME -> key == Scope.THEME
        Scope.BACKUP -> key == Scope.THEME || key == Scope.BACKUP
        Scope.NEVER -> false
    }

    /** The keys that exist as real preferences (everything except the synthetic [WALLPAPER_KIND]). */
    private fun realKeys(scope: Scope) = KEYS.filter { carries(scope, it.scope) && it.name != WALLPAPER_KIND }

    /** The names of the real preference keys a file of [scope] carries. */
    fun keyNames(scope: Scope): List<String> = realKeys(scope).map { it.name }

    /** The present, valid values of [scope] as JSON, plus [WALLPAPER_KIND]. Keys never exported are never read. */
    fun export(sp: SharedPreferences, scope: Scope): JsonObject {
        val all = try { sp.all } catch (e: RuntimeException) { emptyMap<String, Any?>() }
        val out = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
        for (k in realKeys(scope)) {
            val raw = all[k.name] ?: continue
            val v = k.validate(raw) ?: continue
            out[k.name] = toJson(v)
        }
        if (carries(scope, Scope.THEME)) out[WALLPAPER_KIND] = JsonPrimitive(wallpaperKind(all))
        return JsonObject(out)
    }

    private fun wallpaperKind(all: Map<String, *>): String {
        val path = all["wallpaperPath"] as? String
        val mode = all["wallpaperMode"] as? String ?: ""
        return when {
            !path.isNullOrEmpty() -> if (all["wallpaperIsVideo"] == true) "video" else "picture"
            mode.startsWith("scene:") && mode.removePrefix("scene:") in Scenes.IDS -> mode
            mode == "slideshow" -> "slideshow"
            else -> "none"
        }
    }

    private fun toJson(v: Any): kotlinx.serialization.json.JsonElement = when (v) {
        is Boolean -> JsonPrimitive(v)
        is Int -> JsonPrimitive(v)
        is String -> JsonPrimitive(v)
        is Set<*> -> JsonArray(v.filterIsInstance<String>().sorted().map { JsonPrimitive(it) })
        else -> JsonNull
    }

    /** The values of [json] that belong to [scope] and pass validation, by key name. Unknown, out-of-scope and invalid entries are dropped. */
    fun decode(json: JsonObject, scope: Scope): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for (k in KEYS) {
            if (!carries(scope, k.scope)) continue
            val el = json[k.name] ?: continue
            val raw = parse(el, k.type) ?: continue
            val v = k.validate(raw) ?: continue
            out[k.name] = v
        }
        return out
    }

    private fun parse(el: kotlinx.serialization.json.JsonElement, type: Type): Any? = when (type) {
        Type.BOOL -> (el as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
        Type.INT -> (el as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
        Type.STRING -> (el as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        Type.STRING_SET -> (el as? JsonArray)?.let { arr ->
            val items = arr.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull ?: return null }
            items.toSet()
        }
    }

    /** The current values of every real key of [scope], `null` where the key is missing (what undo puts back). */
    fun snapshot(sp: SharedPreferences, scope: Scope): Map<String, Any?> {
        val all = try { sp.all } catch (e: RuntimeException) { emptyMap<String, Any?>() }
        val out = LinkedHashMap<String, Any?>()
        for (k in realKeys(scope)) out[k.name] = all[k.name]
        return out
    }
}
