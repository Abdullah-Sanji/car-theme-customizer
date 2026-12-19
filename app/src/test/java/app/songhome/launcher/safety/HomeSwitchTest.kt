package app.songhome.launcher.safety

import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class HomeSwitchTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val alias = ComponentName(app, "app.songhome.launcher.HomeAlias")
    private fun aliasState() = app.packageManager.getComponentEnabledSetting(alias)
    private fun notifications() =
        shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications

    @Test fun ourHomeIsEnabledByDefault() {
        assertTrue(HomeSwitch.isOurHomeEnabled(app))
    }

    @Test fun handBackDisablesAlias() {
        HomeSwitch.handBackToByd(app, "screen froze twice")
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, aliasState())
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
    }

    @Test fun handBackRemovesUsFromHomeCandidates() {
        HomeSwitch.handBackToByd(app, "x")
        val homes = app.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0
        ).filter { it.activityInfo.packageName == app.packageName }
        assertEquals(emptyList<Any>(), homes)
    }

    @Test fun enableOurHomeRestoresDefaultState() {
        HomeSwitch.handBackToByd(app, "x")
        HomeSwitch.enableOurHome(app)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, aliasState())
        assertTrue(HomeSwitch.isOurHomeEnabled(app))
    }

    @Test fun handBackDoesNotTouchOtherComponents() {
        HomeSwitch.handBackToByd(app, "x")
        for (cls in listOf("HomeActivity", "SettingsActivity", "safety.GuardService")) {
            val cn = ComponentName(app, "app.songhome.launcher.$cls")
            assertEquals(cls, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                app.packageManager.getComponentEnabledSetting(cn))
        }
    }

    @Test fun handBackPostsNotificationWithReason() {
        HomeSwitch.handBackToByd(app, "screen froze twice")
        val n = notifications().single()
        assertEquals(HomeSwitch.CHANNEL_ID, n.channelId)
        assertEquals(
            "Song Home switched you back to the BYD home screen: screen froze twice",
            n.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString()
        )
        val channel = app.getSystemService(NotificationManager::class.java)
            .getNotificationChannel(HomeSwitch.CHANNEL_ID)
        assertEquals("Song Home safety", channel.name.toString())
    }

    @Test fun handBackStartsHomeIntentInNewTask() {
        HomeSwitch.handBackToByd(app, "x")
        val started = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_MAIN, started.action)
        assertTrue(started.hasCategory(Intent.CATEGORY_HOME))
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertNull("must not target any specific app", started.component)
    }

    @Test fun thrownStartActivityDoesNotPropagateAndAliasStillDisabled() {
        val ctx = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun startActivity(intent: Intent?) {
                throw SecurityException("background activity start blocked")
            }
        }
        HomeSwitch.handBackToByd(ctx, "screen froze twice")
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, aliasState())
        assertEquals(1, notifications().size)
    }
}
