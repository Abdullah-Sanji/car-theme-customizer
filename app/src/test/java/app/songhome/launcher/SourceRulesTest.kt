package app.songhome.launcher

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Source scans that keep the Arabic work from regressing (spec: complete strings, RTL-safe layout, locale-aware formats). */
class SourceRulesTest {
    private val ALLOW_TEXT = listOf("safety/", "DebugHooks.kt")
    private val ALLOW_LITERALS = setOf("adb shell", "Song Home command")
    private val ALLOW_LTR = setOf(
        "ui/CardGridView.kt", "ui/DockView.kt", "ui/EditOverlay.kt", "ui/cards/ClockCardView.kt",
        "ui/cards/MusicCardView.kt", "ui/HomePager.kt",
    )

    private val root = File(System.getProperty("user.dir"), "src/main/java/app/songhome/launcher")

    private fun sources(): List<Pair<String, List<String>>> {
        assertTrue("missing $root", root.isDirectory)
        return root.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .map { it.relativeTo(root).path.replace('\\', '/') to it.readLines() }.toList()
    }

    private fun code(line: String) = line.trim().let { !it.startsWith("//") && !it.startsWith("*") && !it.startsWith("/*") }

    private val textRules = Regex(
        """(setText\(|text = |\.text = |hint = |contentDescription = |makeText\([^,]+, |setTitle\(|setMessage\(|""" +
            """set(Positive|Negative|Neutral)Button\(|pill\(|sectionTitle\(|chip\()"([A-Za-z][^"]*)""""
    )

    @Test fun noHardcodedUiText() {
        val bad = ArrayList<String>()
        for ((path, lines) in sources()) {
            if (ALLOW_TEXT.any { path.startsWith(it) || path == it }) continue
            lines.forEachIndexed { i, l ->
                if (!code(l)) return@forEachIndexed
                for (m in textRules.findAll(l)) {
                    if (m.groupValues.last() !in ALLOW_LITERALS) bad.add("$path:${i + 1}: ${l.trim()}")
                }
            }
        }
        assertTrue("hard-coded UI text:\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun noLeftRight() {
        val rule = Regex("""leftMargin|rightMargin|Gravity\.LEFT|Gravity\.RIGHT|ALIGN_PARENT_(LEFT|RIGHT)""")
        val bad = ArrayList<String>()
        for ((path, lines) in sources()) {
            if (path in ALLOW_LTR) continue
            lines.forEachIndexed { i, l -> if (code(l) && rule.containsMatchIn(l)) bad.add("$path:${i + 1}: ${l.trim()}") }
        }
        assertTrue("use marginStart/marginEnd/Gravity.START/END:\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    /** `setPadding(a, b, c, d)` with a different start and end must be `setPaddingRelative` so it mirrors. */
    @Test fun noAsymmetricSetPadding() {
        val bad = ArrayList<String>()
        for ((path, lines) in sources()) {
            if (path in ALLOW_LTR) continue
            lines.forEachIndexed { i, l ->
                if (!code(l)) return@forEachIndexed
                var from = 0
                while (true) {
                    val at = Regex("""(?<![A-Za-z])setPadding\(""").find(l, from) ?: break
                    var depth = 0
                    val args = ArrayList<String>()
                    var cur = StringBuilder()
                    var j = at.range.last + 1
                    while (j < l.length) {
                        val c = l[j]
                        if (c == '(') depth++
                        if (c == ')') { if (depth == 0) { args.add(cur.toString().trim()); break } else depth-- }
                        if (c == ',' && depth == 0) { args.add(cur.toString().trim()); cur = StringBuilder() } else cur.append(c)
                        j++
                    }
                    if (args.size == 4 && args[0] != args[2]) bad.add("$path:${i + 1}: ${l.trim()}")
                    from = j
                }
            }
        }
        assertTrue("use setPaddingRelative when start and end differ:\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    /** `String.format(...)` and `"...".format(...)` need an explicit Locale; DateFormat objects are locale-bound already. */
    @Test fun noLocalelessFormat() {
        val rule = Regex("""String\.format\((?!\s*(java\.util\.)?Locale)|"\.format\((?!\s*(java\.util\.)?Locale)""")
        val bad = ArrayList<String>()
        for ((path, lines) in sources()) {
            lines.forEachIndexed { i, l -> if (code(l) && rule.containsMatchIn(l)) bad.add("$path:${i + 1}: ${l.trim()}") }
        }
        assertTrue("locale-less format:\n" + bad.joinToString("\n"), bad.isEmpty())
    }
}
