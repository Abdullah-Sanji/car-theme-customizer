package app.songhome.launcher.apps

import org.junit.Assert.assertEquals
import org.junit.Test

/** Plain JUnit: no Android classes involved. */
class ShortcutResolverTest {

    private class FakeLookup(
        val activities: Set<String>,
        val launchIntents: Map<String, String>,
    ) : AppLookup {
        override fun hasActivity(component: String) = component in activities
        override fun launchComponent(pkg: String) = launchIntents[pkg]
    }

    @Test fun missingPackageIsDropped() {
        val installed = setOf("com.waze/com.waze.FreeMapAppActivity", "com.byd.mediacenter")
        val out = ShortcutResolver.resolve(
            listOf("com.google.android.apps.maps", "com.waze/com.waze.FreeMapAppActivity", "com.byd.mediacenter"),
            installed,
        )
        assertEquals(listOf("com.waze/com.waze.FreeMapAppActivity", "com.byd.mediacenter"), out)
    }

    @Test fun keepsOrder() {
        val entries = listOf("c.pkg/c.pkg.Main", "a.pkg", "b.pkg/b.pkg.Main")
        val out = ShortcutResolver.resolve(entries, entries.reversed().toSet())
        assertEquals(entries, out)
    }

    @Test fun barePackageResolvesLaunchIntent() {
        val lookup = FakeLookup(
            activities = setOf("com.byd.carsettings/com.byd.carsettings.Main"),
            launchIntents = mapOf("com.waze" to "com.waze/com.waze.FreeMapAppActivity"),
        )
        val out = ShortcutResolver.targets(
            listOf("com.google.android.apps.maps", "com.waze", "com.byd.carsettings/com.byd.carsettings.Main"),
            lookup,
        )
        assertEquals(
            listOf(
                Target("com.waze", "com.waze/com.waze.FreeMapAppActivity"),
                Target("com.byd.carsettings/com.byd.carsettings.Main", "com.byd.carsettings/com.byd.carsettings.Main"),
            ),
            out,
        )
    }

    @Test fun componentWithoutActivityIsDroppedEvenIfPackageHasLaunchIntent() {
        val lookup = FakeLookup(emptySet(), mapOf("com.waze" to "com.waze/com.waze.FreeMapAppActivity"))
        assertEquals(emptyList<Target>(), ShortcutResolver.targets(listOf("com.waze/com.waze.Gone"), lookup))
    }

    @Test fun shortClassNameIsExpanded() {
        assertEquals("a.b/a.b.Main", ShortcutResolver.normalize("a.b/.Main"))
        assertEquals("a.b/x.Main", ShortcutResolver.normalize("a.b/x.Main"))
        assertEquals("a.b", ShortcutResolver.normalize(" a.b "))
    }

    @Test fun blankAndMalformedEntriesAreDropped() {
        val lookup = FakeLookup(setOf("a/a.M"), mapOf("a" to "a/a.M"))
        assertEquals(listOf(Target("a", "a/a.M")), ShortcutResolver.targets(listOf("", "/x", "a/", "a"), lookup))
    }

    @Test fun folderEntryNeverNormalized() {
        assertEquals("folder:abcd1234", ShortcutResolver.normalize(" folder:abcd1234 "))
        assertEquals("folder:.x/y", ShortcutResolver.normalize("folder:.x/y"))
    }

    @Test fun unknownFolderDropped() {
        Folders.setForTest(listOf(Folder("abcd1234", "Car", emptyList())))
        try {
            val out = ShortcutResolver.targets(listOf("folder:nope0000", "folder:abcd1234"), FakeLookup(emptySet(), emptyMap()))
            assertEquals(listOf("folder:abcd1234"), out.map { it.entry })
        } finally { Folders.resetForTest() }
    }

    @Test fun folderTargetKeepsPosition() {
        Folders.setForTest(listOf(Folder("abcd1234", "Car", emptyList())))
        try {
            val lookup = FakeLookup(setOf("a.pkg/a.pkg.Main"), mapOf("b.pkg" to "b.pkg/b.pkg.Main"))
            val out = ShortcutResolver.targets(listOf("a.pkg/a.pkg.Main", "folder:abcd1234", "b.pkg", "folder:abcd1234"), lookup)
            assertEquals(listOf("a.pkg/a.pkg.Main", "folder:abcd1234", "b.pkg"), out.map { it.entry })
            assertEquals(listOf(null, "abcd1234", null), out.map { it.folderId })
        } finally { Folders.resetForTest() }
    }
}
