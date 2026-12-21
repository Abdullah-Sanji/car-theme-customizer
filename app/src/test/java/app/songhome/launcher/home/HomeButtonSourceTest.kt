package app.songhome.launcher.home

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class HomeButtonSourceTest {
    private fun root(): File {
        var d: File? = File("").absoluteFile
        while (d != null && !File(d, "app/src/main/java").isDirectory) d = d.parentFile
        return File(d ?: error("repo root not found"), "app/src/main/java")
    }

    @Test fun noSystemWritesOrContentAccess() {
        val banned = listOf(
            Regex("""Settings\.(Secure|System|Global)\.put"""),
            Regex("""disableSelf\("""),
            Regex("""setServiceInfo\("""),
            Regex("""performGlobalAction\("""),
            Regex("""rootInActiveWindow|getRootInActiveWindow|getWindows\("""),
        )
        val hits = ArrayList<String>()
        root().walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
            f.readLines().forEachIndexed { i, line ->
                val code = line.substringBefore("//")
                if (banned.any { it.containsMatchIn(code) }) hits.add("${f.name}:${i + 1}: ${line.trim()}")
            }
        }
        assertEquals(emptyList<String>(), hits)
    }
}
