package app.songhome.launcher.apps

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertNotSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class AppCatalogTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @After fun tearDown() = TestSupport.reset()

    @Test fun iconsAreCachedUntilInvalidated() {
        TestSupport.installApp(app, "com.waze")
        val c = AppCatalog(app.packageManager, app.packageName)
        val first = c.iconBlocking("com.waze/com.waze.Main", 108)
        assertNotNull(first)
        assertSame(first, c.cachedIcon("com.waze/com.waze.Main", 108))
        c.invalidate("com.other")
        assertSame(first, c.cachedIcon("com.waze/com.waze.Main", 108))
        c.invalidate("com.waze")
        assertNull(c.cachedIcon("com.waze/com.waze.Main", 108))
        assertNotSame(first, c.iconBlocking("com.waze/com.waze.Main", 108))
    }

    @Test fun loadInFlightDuringInvalidateDoesNotCacheTheOldIcon() {
        TestSupport.installApp(app, "com.waze")
        val c = AppCatalog(app.packageManager, app.packageName)
        // The app is updated while its icon is being decoded.
        AppCatalog.onBlockingCall = { AppCatalog.onBlockingCall = null; c.invalidate("com.waze") }
        assertNotNull(c.iconBlocking("com.waze/com.waze.Main", 108))
        assertNull(c.cachedIcon("com.waze/com.waze.Main", 108))
        // The next load caches normally.
        val fresh = c.iconBlocking("com.waze/com.waze.Main", 108)
        assertSame(fresh, c.cachedIcon("com.waze/com.waze.Main", 108))
    }

    @Test fun invalidateAllAlsoDiscardsInFlightLoads() {
        TestSupport.installApp(app, "com.waze")
        val c = AppCatalog(app.packageManager, app.packageName)
        AppCatalog.onBlockingCall = { AppCatalog.onBlockingCall = null; c.invalidate(null) }
        c.iconBlocking("com.waze/com.waze.Main", 108)
        assertNull(c.cachedIcon("com.waze/com.waze.Main", 108))
    }
}
