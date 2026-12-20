package app.songhome.launcher.apps

import app.songhome.launcher.ui.IconShape
import app.songhome.launcher.ui.Style
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertNotSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk = [29])
class AppCatalogTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before fun awaitPrefs() = TestSupport.awaitPrefs(app)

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

    private val comp = "com.waze/com.waze.Main"

    @Test fun cacheKeyIncludesStyle() {
        TestSupport.installApp(app, "com.waze")
        val c = AppCatalog(app.packageManager, app.packageName)
        val original = c.iconBlocking(comp, 96)
        Style.iconShape = IconShape.ROUND
        assertNull(c.cachedIcon(comp, 96))
        assertNotNull(c.iconBlocking(comp, 96))
        Style.iconShape = IconShape.ORIGINAL
        assertSame(original, c.cachedIcon(comp, 96))
    }

    @Test fun shapeAppliedToOwnIcon() {
        TestSupport.installApp(app, "com.waze")
        val c = AppCatalog(app.packageManager, app.packageName)
        Style.iconShape = IconShape.ROUND
        val b = c.iconBlocking(comp, 96)!!
        assertEquals(96, b.width)
        assertSame(b, c.cachedIcon(comp, 96))
    }

    @Test fun packIconUsedWhenReady() {
        TestSupport.installApp(app, "com.waze")
        val fake = FakeIconPackSource()
        fake.filter = AppFilterParser.Result(mapOf(comp to "w"), emptyMap())
        val pack = android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888)
            .also { it.eraseColor(android.graphics.Color.GREEN) }
        fake.drawables["com.pack/w"] = android.graphics.drawable.BitmapDrawable(app.resources, pack)
        IconPacks.source = { fake }
        TestSupport.syncIconPackExecutor()
        Style.iconPack = "com.pack"
        IconPacks.ensureLoaded(app, "com.pack") { }
        TestSupport.idleMain()
        val c = AppCatalog(app.packageManager, app.packageName, 64, app)
        val b = c.iconBlocking(comp, 32)!!
        assertEquals(android.graphics.Color.GREEN, b.getPixel(16, 16))
        assertSame(b, c.cachedIcon(comp, 32))
    }
}
