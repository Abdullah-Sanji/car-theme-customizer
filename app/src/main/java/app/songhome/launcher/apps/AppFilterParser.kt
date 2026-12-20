package app.songhome.launcher.apps

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException

/** Reads the `<item component="ComponentInfo{pkg/cls}" drawable="name"/>` entries of an icon pack's appfilter. */
object AppFilterParser {
    /** [byComponent]: "pkg/fully.qualified.Cls" → drawable name. [byPackage]: the first drawable seen for a package. */
    data class Result(val byComponent: Map<String, String>, val byPackage: Map<String, String>, val tooManyTags: Boolean = false)

    fun parse(p: XmlPullParser, maxItems: Int = IconPacks.MAX_ITEMS, maxTags: Int = maxItems * 4): Result {
        val byComponent = HashMap<String, String>()
        val byPackage = HashMap<String, String>()
        var items = 0
        var tags = 0
        var tooMany = false
        try {
            var ev = p.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && ++tags > maxTags) { tooMany = true; break }
                if (ev == XmlPullParser.START_TAG && p.name == "item") {
                    if (++items > maxItems) break
                    val comp = p.getAttributeValue(null, "component")?.let { component(it) }
                    val drawable = p.getAttributeValue(null, "drawable")?.trim()?.substringAfterLast('/')
                    if (comp != null && !drawable.isNullOrEmpty()) {
                        byComponent.putIfAbsent(comp, drawable)
                        byPackage.putIfAbsent(comp.substringBefore('/'), drawable)
                    }
                }
                ev = p.next()
            }
        } catch (e: XmlPullParserException) {
            // keep what was parsed
        } catch (e: IOException) {
            // keep what was parsed
        }
        return Result(byComponent, byPackage, tooMany)
    }

    /** "ComponentInfo{com.a/.Main}" → "com.a/com.a.Main"; null if malformed. */
    internal fun component(raw: String): String? {
        val s = raw.trim()
        if (!s.startsWith("ComponentInfo{") || !s.endsWith("}")) return null
        val inner = s.substring("ComponentInfo{".length, s.length - 1)
        val slash = inner.indexOf('/')
        if (slash <= 0 || slash == inner.length - 1 || inner.indexOf('/', slash + 1) >= 0) return null
        val pkg = inner.substring(0, slash)
        var cls = inner.substring(slash + 1)
        if (cls.startsWith(".")) cls = pkg + cls
        if (pkg.any { it.isWhitespace() } || cls.any { it.isWhitespace() }) return null
        return "$pkg/$cls"
    }
}
