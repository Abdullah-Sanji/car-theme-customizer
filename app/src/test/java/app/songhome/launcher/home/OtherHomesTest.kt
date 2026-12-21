package app.songhome.launcher.home

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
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
class OtherHomesTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun addHome(pkg: String, cls: String, enabled: Boolean = true) {
        val cn = ComponentName(pkg, cls)
        val info = ActivityInfo().apply {
            packageName = pkg; name = cls; this.enabled = enabled
            applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg; this.enabled = true }
        }
        val spm = shadowOf(app.packageManager)
        spm.addOrUpdateActivity(info)
        spm.addIntentFilterForActivity(cn, IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT)
        })
        if (!enabled) app.packageManager.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0)
    }

    @Test fun findsLauncher3StandIn() {
        addHome("com.android.launcher3", "com.android.launcher3.Launcher")
        assertEquals(
            setOf(HomeTarget("com.android.launcher3", setOf("com.android.launcher3.Launcher"))),
            OtherHomes.find(app).filter { it.pkg == "com.android.launcher3" }.toSet(),
        )
    }

    @Test fun excludesSongHomeAndFallbackHome() {
        addHome(app.packageName, "app.songhome.launcher.HomeAlias")
        addHome("com.android.settings", "com.android.settings.FallbackHome")
        addHome("com.android.launcher3", "com.android.launcher3.Launcher")
        val pkgs = OtherHomes.find(app).map { it.pkg }
        assertTrue(pkgs.contains("com.android.launcher3"))
        assertFalse(pkgs.contains(app.packageName))
        assertFalse(pkgs.contains("com.android.settings"))
    }

    @Test fun disabledHomeNotFound() {
        addHome("com.byd.off", "com.byd.off.Launcher", enabled = false)
        assertFalse(OtherHomes.find(app).any { it.pkg == "com.byd.off" })
    }

    @Test fun packageManagerFailureIsEmpty() {
        val ctx = object : ContextWrapper(app) {
            override fun getPackageManager(): PackageManager = throw RuntimeException("boom")
        }
        assertEquals(emptySet<HomeTarget>(), OtherHomes.find(ctx))
    }
}
