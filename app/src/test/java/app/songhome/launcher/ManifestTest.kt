package app.songhome.launcher

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class ManifestTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val pm = app.packageManager

    private fun ours(intent: Intent) =
        pm.queryIntentActivities(intent, 0).filter { it.activityInfo.packageName == app.packageName }

    @Test fun homeAliasResolvesForHome() {
        val homes = ours(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        assertEquals(1, homes.size)
        val info = homes.single().activityInfo
        assertEquals("app.songhome.launcher.HomeAlias", info.name)
        assertEquals("app.songhome.launcher.HomeActivity", info.targetActivity)
    }

    @Test fun launcherEntriesAreHomeAliasAndSettings() {
        val names = ours(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER))
            .map { it.activityInfo.name }.toSet()
        assertEquals(
            setOf("app.songhome.launcher.HomeAlias", "app.songhome.launcher.SettingsActivity"),
            names
        )
    }

    @Test fun settingsActivityIsLabelledSongHomeSettings() {
        val info = pm.getActivityInfo(ComponentName(app, SettingsActivity::class.java), 0)
        assertEquals("Song Home Settings", info.loadLabel(pm).toString())
    }

    @Test fun homeActivityHasNoHomeFilterOfItsOwnAndIsSingleTask() {
        val info = pm.getActivityInfo(ComponentName(app, HomeActivity::class.java), 0)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, info.launchMode)
        // Android always adds mcc|mnc; what matters is that rotation is not handled by the activity.
        val rotation = ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_SCREEN_SIZE or
            ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or ActivityInfo.CONFIG_SCREEN_LAYOUT
        assertEquals("rotation must recreate the activity", 0, info.configChanges and rotation)
        val homes = ours(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        assertTrue(homes.none { it.activityInfo.name == "app.songhome.launcher.HomeActivity" })
    }

    @Test fun guardServiceRunsInGuardProcessAndIsNotExported() {
        val info = pm.getServiceInfo(ComponentName(app, "app.songhome.launcher.safety.GuardService"), 0)
        assertEquals("app.songhome.launcher:guard", info.processName)
        assertFalse(info.exported)
    }

    @Test fun noExtraPermissionsRequested() {
        val perms = pm.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
            .requestedPermissions?.toList() ?: emptyList()
        assertTrue("unexpected permissions: $perms", perms.none { it.contains("BYDAUTO") || it.endsWith("_SET") })
        assertTrue(perms.none { it == "android.permission.KILL_BACKGROUND_PROCESSES" })
    }
}
