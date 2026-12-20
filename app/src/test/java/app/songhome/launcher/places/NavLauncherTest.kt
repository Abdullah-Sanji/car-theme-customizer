package app.songhome.launcher.places

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.layout.NavApp
import app.songhome.launcher.layout.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class NavLauncherTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val maps = Place("Home", "🏠", "Abdali Mall, Amman", NavApp.MAPS)
    private val waze = Place("Home", "🏠", "Abdali Mall, Amman", NavApp.WAZE)

    @Test fun mapsIntent() {
        val i = NavLauncher.intents(maps)[0]
        assertEquals(Intent.ACTION_VIEW, i.action)
        assertEquals("google.navigation:q=Abdali%20Mall%2C%20Amman", i.dataString)
        assertEquals("com.google.android.apps.maps", i.`package`)
        assertTrue(i.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test fun wazeIntent() {
        val i = NavLauncher.intents(waze)[0]
        assertEquals("https://waze.com/ul?q=Abdali%20Mall%2C%20Amman&navigate=yes", i.dataString)
        assertEquals("com.waze", i.`package`)
    }

    @Test fun wazeCoordinatesUseLl() {
        val i = NavLauncher.intents(waze.copy(query = "31.9539, 35.9106"))[0]
        assertEquals("https://waze.com/ul?ll=31.9539,35.9106&navigate=yes", i.dataString)
        assertEquals(Pair("-31.9539", "35.9106"), NavLauncher.coords(" -31.9539 ,35.9106 "))
        assertNull(NavLauncher.coords("Abdali, Amman"))
    }

    @Test fun fallbackIsGeoWithoutPackage() {
        val i = NavLauncher.intents(maps)[1]
        assertEquals("geo:0,0?q=" + Uri.encode(maps.query), i.dataString)
        assertNull(i.`package`)
        assertTrue(i.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test fun missingAppFallsBackToGeo() {
        val geo = NavLauncher.intents(maps)[1]
        shadowOf(app.packageManager).addResolveInfoForIntent(geo, android.content.pm.ResolveInfo().apply {
            activityInfo = android.content.pm.ActivityInfo().apply { packageName = "geo.app"; name = "geo.app.Main" }
        })
        // A Maps resolver is absent; startActivity of the Maps intent throws ActivityNotFoundException.
        shadowOf(app).checkActivities(true)
        assertTrue(NavLauncher.navigate(app, maps))
        val started = shadowOf(app).nextStartedActivity
        assertEquals(geo.dataString, started.dataString)
    }

    @Test fun nothingInstalledShowsToast() {
        shadowOf(app).checkActivities(true)
        assertFalse(NavLauncher.navigate(app, waze))
        assertEquals("Waze isn't installed", ShadowToast.getTextOfLatestToast())
        assertFalse(NavLauncher.navigate(app, maps))
        assertEquals("Google Maps isn't installed", ShadowToast.getTextOfLatestToast())
    }
}
