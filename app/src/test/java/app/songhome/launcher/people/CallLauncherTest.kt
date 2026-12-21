package app.songhome.launcher.people

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.layout.CallApp
import app.songhome.launcher.layout.Contact
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.Valet
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class CallLauncherTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before fun setUp() {
        shadowOf(app).checkActivities(true)
        ShadowToast.reset()
    }

    @After fun tearDown() { ShadowToast.reset(); Prefs.resetForTest() }

    private fun resolves(intent: Intent) {
        val info = ResolveInfo().apply { activityInfo = ActivityInfo().apply { packageName = "x.y"; name = "x.y.Main" } }
        shadowOf(app.packageManager).addResolveInfoForIntent(intent, info)
    }

    private val mum = Contact("Mum", "+962 7 9123 4567")

    @Test fun dialUsesActionDialNoPackage() {
        resolves(CallLauncher.dialIntent(mum.number))
        CallLauncher.open(app, mum)
        val i = shadowOf(app).nextStartedActivity
        assertNotNull(i)
        assertEquals(Intent.ACTION_DIAL, i.action)
        assertEquals("tel:%2B962791234567", i.data.toString())
        assertNull(i.`package`)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun neverUsesActionCall() {
        resolves(CallLauncher.dialIntent("0791234567"))
        CallLauncher.open(app, Contact("A", "0791234567"))
        assertEquals(Intent.ACTION_DIAL, shadowOf(app).nextStartedActivity.action)
    }

    @Test fun noDialerShowsToast() {
        CallLauncher.open(app, mum)
        assertEquals("Phone app not available", ShadowToast.getTextOfLatestToast())
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun whatsAppIntentTargetsWhatsApp() {
        val wa = Contact("Ali", "0791234567", app = CallApp.WHATSAPP)
        resolves(CallLauncher.waIntent("962791234567", "com.whatsapp"))
        CallLauncher.open(app, wa)
        val i = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, i.action)
        assertEquals("https://wa.me/962791234567", i.data.toString())
        assertEquals("com.whatsapp", i.`package`)
    }

    @Test fun whatsAppBusinessFallback() {
        val wa = Contact("Ali", "+962791234567", app = CallApp.WHATSAPP)
        resolves(CallLauncher.waIntent("962791234567", "com.whatsapp.w4b"))
        CallLauncher.open(app, wa)
        assertEquals("com.whatsapp.w4b", shadowOf(app).nextStartedActivity.`package`)
    }

    @Test fun whatsAppNeverFallsBackToBrowser() {
        resolves(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://wa.me/962791234567"))) // a browser exists
        CallLauncher.open(app, Contact("Ali", "+962791234567", app = CallApp.WHATSAPP))
        assertEquals("WhatsApp isn't installed", ShadowToast.getTextOfLatestToast())
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun badWhatsAppNumberToast() {
        CallLauncher.open(app, Contact("Ali", "12345", app = CallApp.WHATSAPP))
        assertEquals("This number can't be used with WhatsApp", ShadowToast.getTextOfLatestToast())
        assertNull(shadowOf(app).nextStartedActivity)
    }

    private fun valet(apps: Set<String>) {
        val t = Thread {
            val p = Prefs.load(app)
            p.valetOn = true
            p.valetApps = apps
        }
        t.start(); t.join()
    }

    @Test fun valetHiddenWhatsAppIsNotOpened() {
        resolves(CallLauncher.waIntent("962791234567", "com.whatsapp"))
        resolves(CallLauncher.waIntent("962791234567", "com.whatsapp.w4b"))
        valet(setOf("com.whatsapp", "com.whatsapp.w4b"))
        CallLauncher.open(app, Contact("Ali", "+962791234567", app = CallApp.WHATSAPP))
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals(app.getString(Valet.VALET_ON), ShadowToast.getTextOfLatestToast())
    }

    @Test fun valetSkipsOnlyHiddenWhatsAppPackage() {
        resolves(CallLauncher.waIntent("962791234567", "com.whatsapp"))
        resolves(CallLauncher.waIntent("962791234567", "com.whatsapp.w4b"))
        valet(setOf("com.whatsapp"))
        CallLauncher.open(app, Contact("Ali", "+962791234567", app = CallApp.WHATSAPP))
        assertEquals("com.whatsapp.w4b", shadowOf(app).nextStartedActivity.`package`)
    }
}
