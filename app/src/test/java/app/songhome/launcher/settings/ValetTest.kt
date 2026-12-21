package app.songhome.launcher.settings

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import app.songhome.launcher.apps.Folder
import app.songhome.launcher.apps.Folders
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class ValetTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit(); Prefs.load(app) }
    }

    @After fun tearDown() = TestSupport.reset()

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private val prefs get() = Prefs.get(app)!!
    private fun card(t: CardType, provider: String = "") = Card("c", t, 0, 0, 2, 2, provider = provider)

    @Test fun inactiveHidesNothing() {
        assertFalse(Valet.active(app))
        assertFalse(Valet.hidesPackage(app, "com.whatsapp"))
        assertFalse(Valet.hidesComponent(app, "com.whatsapp/com.whatsapp.Main"))
        assertFalse(Valet.hidesCard(app, card(CardType.CONTACTS)))
        Prefs.resetForTest() // not loaded: inactive too
        assertFalse(Valet.active(app))
    }

    @Test fun hidesConfiguredPackageAndComponent() {
        prefs.valetOn = true
        assertTrue(Valet.active(app))
        assertTrue(Valet.hidesPackage(app, "com.whatsapp"))
        assertTrue(Valet.hidesComponent(app, "com.whatsapp/com.whatsapp.Main"))
        assertFalse(Valet.hidesPackage(app, "com.spotify.music"))
        assertFalse(Valet.hidesComponent(app, "com.spotify.music/.Main"))
        assertFalse(Valet.hidesComponent(app, "garbage"))
    }

    @Test fun hidesConfiguredCardTypes() {
        prefs.valetOn = true
        for (t in listOf(CardType.CONTACTS, CardType.PHOTOS, CardType.NOTE, CardType.GREETING, CardType.PLACES)) assertTrue("$t", Valet.hidesCard(app, card(t)))
        for (t in listOf(CardType.CLOCK, CardType.MUSIC, CardType.SHORTCUTS, CardType.PRAYER, CardType.TIMER, CardType.QUOTE, CardType.SOURCES, CardType.WIDGET)) assertFalse("$t", Valet.hidesCard(app, card(t)))
        prefs.valetCards = setOf("SHORTCUTS", "SOURCES", "WIDGET")
        assertTrue(Valet.hidesCard(app, card(CardType.SHORTCUTS)))
        assertTrue(Valet.hidesCard(app, card(CardType.SOURCES)))
        assertTrue(Valet.hidesCard(app, card(CardType.WIDGET)))
        assertFalse(Valet.hidesCard(app, card(CardType.NOTE)))
        assertEquals(
            listOf("CONTACTS", "PHOTOS", "NOTE", "GREETING", "PLACES", "WIDGET", "SHORTCUTS", "SOURCES"),
            Valet.CARD_CHOICES.map { it.first.name },
        )
    }

    @Test fun hidesWidgetOfHiddenPackage() {
        prefs.valetOn = true
        assertTrue(Valet.hidesCard(app, card(CardType.WIDGET, "com.whatsapp/com.whatsapp.Widget")))
        assertFalse(Valet.hidesCard(app, card(CardType.WIDGET, "com.android.clock/com.Widget")))
    }

    @Test fun folderHiddenWhenAllMembersHidden() {
        TestSupport.writeFolders(app, listOf(
            Folder("aaaa1111", "All", listOf("com.whatsapp/com.whatsapp.Main", "com.whatsapp.w4b/x.Main")),
            Folder("bbbb2222", "Mixed", listOf("com.whatsapp/com.whatsapp.Main", "com.spotify.music/.Main")),
        ))
        io { Folders.ensureLoaded(app) }
        prefs.valetOn = true
        assertTrue(Valet.hidesComponent(app, "folder:aaaa1111"))
        assertFalse(Valet.hidesComponent(app, "folder:bbbb2222"))
        assertFalse(Valet.hidesComponent(app, "folder:cccc3333")) // unknown: not ours to hide
    }

    @Test fun ownPackageNeverHidden() {
        prefs.valetOn = true
        prefs.valetApps = setOf(app.packageName, "com.whatsapp")
        assertFalse(Valet.hidesPackage(app, app.packageName))
        assertFalse(Valet.hidesComponent(app, "${app.packageName}/${app.packageName}.EntryActivity"))
        assertTrue(Valet.hidesPackage(app, "com.whatsapp"))
    }
}
