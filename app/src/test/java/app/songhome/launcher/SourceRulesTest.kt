package app.songhome.launcher

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Source scans that keep the Arabic work from regressing (spec: complete strings, RTL-safe layout, locale-aware formats). */
class SourceRulesTest {
    /** Files already moved to string resources; grows in Tasks 2-3, Task 3 removes this list. */
    private val ALREADY_CONVERTED = setOf(
        "util/Lang.kt",
        // Task 2 (part 1)
        "HomeActivity.kt", "EntryActivity.kt", "SettingsActivity.kt", "ui/EditOverlay.kt", "ui/EditController.kt", "ui/DockView.kt",
        "ui/AppDrawerActivity.kt", "ui/AppPickerActivity.kt", "ui/AppTileView.kt", "ui/cards/ClockCardView.kt", "ui/cards/MusicCardView.kt",
        "ui/cards/ShortcutsCardView.kt", "media/NowPlaying.kt", "settings/WallpaperPickerActivity.kt", "settings/VideoFiles.kt",
        "places/NavLauncher.kt", "places/PlacesEditActivity.kt", "islamic/Hijri.kt", "islamic/PrayerTimes.kt", "ui/cards/PrayerCardView.kt",
        "ui/cards/PlacesCardView.kt", "ui/cards/WidgetCardView.kt", "widgets/WidgetBackend.kt", "widgets/WidgetPickerActivity.kt",
        "widgets/SafeWidgetHostView.kt", "ui/CopyText.kt",
    )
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
            if (path !in ALREADY_CONVERTED || ALLOW_TEXT.any { path.startsWith(it) || path == it }) continue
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
