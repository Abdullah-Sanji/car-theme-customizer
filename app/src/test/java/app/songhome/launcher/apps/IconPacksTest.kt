package app.songhome.launcher.apps

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.util.Xml
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import app.songhome.launcher.ui.IconShape
import app.songhome.launcher.ui.Style
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class IconPacksTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val fake = FakeIconPackSource()
    private val comp = "com.waze/com.waze.Main"

    @Before fun awaitPrefs() = TestSupport.awaitPrefs(app)

    @After fun tearDown() = TestSupport.reset()

    private fun bitmap(color: Int) = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).also { it.eraseColor(color) }

    private fun load(pkg: String = "com.pack"): Int {
        IconPacks.source = { fake }
        TestSupport.syncIconPackExecutor()
        var ready = 0
        IconPacks.ensureLoaded(app, pkg) { ready++ }
        TestSupport.idleMain()
        return ready
    }

    @Test fun loadsOffMain() {
        IconPacks.source = { fake }
        val latch = CountDownLatch(1)
        IconPacks.ensureLoaded(app, "com.pack") { latch.countDown() }
        // The default executor is the "songhome-iconpack" thread; the ready callback is posted to main.
        val end = System.currentTimeMillis() + 5000
        while (latch.count > 0 && System.currentTimeMillis() < end) { TestSupport.idleMain(); Thread.sleep(10) }
        assertEquals(0, latch.count)
        assertEquals(listOf("songhome-iconpack"), fake.appfilterThreads.toList())
        assertFalse(fake.appfilterThreads.contains("main"))
    }

    @Test fun callerAskingWhileLoadingAlsoGetsTheRefresh() {
        IconPacks.source = { fake }
        val queued = ArrayList<Runnable>()
        IconPacks.executor = java.util.concurrent.Executor { queued.add(it) }
        var first = 0
        var second = 0
        IconPacks.ensureLoaded(app, "com.pack") { first++ }
        IconPacks.ensureLoaded(app, "com.pack") { second++ } // a recreated Home, while still loading
        queued.forEach { it.run() }
        TestSupport.idleMain()
        assertEquals(1, first)
        assertEquals(1, second)
    }

    @Test fun readyCallbackOnceOnMain() {
        assertEquals(1, load())
        IconPacks.ensureLoaded(app, "com.pack") { fail("already loaded") }
        TestSupport.idleMain()
        assertEquals(1, fake.appfilterCalls.get())
        assertEquals(IconPacks.State.READY, IconPacks.state("com.pack"))
        IconPacks.ensureLoaded(app, "") { fail("no pack") }
    }

    @Test fun exactComponentWins() {
        fake.filter = AppFilterParser.Result(mapOf(comp to "exact"), mapOf("com.waze" to "fallback"))
        fake.drawables["com.pack/exact"] = BitmapDrawable(app.resources, bitmap(Color.RED))
        fake.drawables["com.pack/fallback"] = BitmapDrawable(app.resources, bitmap(Color.BLUE))
        load()
        assertEquals(Color.RED, IconPacks.iconFor(app, "com.pack", comp, 16)!!.getPixel(8, 8))
    }

    @Test fun packageFallbackUsed() {
        fake.filter = AppFilterParser.Result(emptyMap(), mapOf("com.waze" to "fallback"))
        fake.drawables["com.pack/fallback"] = BitmapDrawable(app.resources, bitmap(Color.BLUE))
        load()
        assertEquals(Color.BLUE, IconPacks.iconFor(app, "com.pack", comp, 16)!!.getPixel(8, 8))
    }

    @Test fun unmappedReturnsNull() {
        load()
        assertNull(IconPacks.iconFor(app, "com.pack", comp, 16))
        assertNull(IconPacks.iconFor(app, "com.other", comp, 16))
    }

    @Test fun brokenPackFallsBackToOwnIcon() {
        TestSupport.installApp(app, "com.waze")
        fake.throwOnAppfilter = true
        Style.iconPack = "com.pack"
        assertEquals(1, load()) // the callback also fires on FAILED so Home can show app icons again
        assertEquals(IconPacks.State.FAILED, IconPacks.state("com.pack"))
        val c = AppCatalog(app.packageManager, app.packageName, 64, app)
        assertNotNull(c.iconBlocking(comp, 64))
    }

    @Test fun hugeAppfilterIsCapped() {
        val item = """<item component="ComponentInfo{com.p/.M}" drawable="d"/>"""
        val big = StringBuilder("<resources>")
        var i = 0
        while (big.length < 3 * 1024 * 1024) { big.append(item.replace("com.p", "com.p${i++}")) }
        big.append("</resources>")
        val bytes = big.toString().toByteArray()
        val p = Xml.newPullParser()
        p.setInput(LimitedInputStream(ByteArrayInputStream(bytes), IconPacks.MAX_APPFILTER_BYTES.toLong()), null)
        val r = AppFilterParser.parse(p)
        assertTrue(r.byComponent.isNotEmpty())
        assertTrue(r.byComponent.size < i)
        assertTrue(r.byComponent.size <= IconPacks.MAX_APPFILTER_BYTES / (item.length))
    }

    @Test fun oversizedPackBitmapIsSkipped() {
        assertTrue(IconPacks.tooBig(4096, 4096))
        assertFalse(IconPacks.tooBig(1024, 512))
        TestSupport.installApp(app, "com.waze")
        fake.filter = AppFilterParser.Result(mapOf(comp to "huge"), emptyMap())
        // the source refuses to hand out a drawable it found too big: null
        Style.iconPack = "com.pack"
        load()
        val c = AppCatalog(app.packageManager, app.packageName, 64, app)
        val own = c.iconBlocking(comp, 64)
        assertNotNull(own)
        // a drawable whose own size is over the cap is skipped too
        fake.drawables["com.pack/huge"] = object : android.graphics.drawable.ColorDrawable(Color.RED) {
            override fun getIntrinsicWidth() = 4096
            override fun getIntrinsicHeight() = 4096
        }
        assertNull(IconPacks.iconFor(app, "com.pack", comp, 16))
    }

    @Test fun noCachingWhileLoading() {
        TestSupport.installApp(app, "com.waze")
        Style.iconPack = "com.pack"
        IconPacks.source = { fake }
        fake.delayMs = 300
        IconPacks.ensureLoaded(app, "com.pack") { }
        assertEquals(IconPacks.State.LOADING, IconPacks.state("com.pack"))
        val c = AppCatalog(app.packageManager, app.packageName, 64, app)
        assertNotNull(c.iconBlocking(comp, 64))
        assertNull(c.cachedIcon(comp, 64))
        val end = System.currentTimeMillis() + 5000
        while (IconPacks.state("com.pack") == IconPacks.State.LOADING && System.currentTimeMillis() < end) Thread.sleep(10)
    }

    @Test fun dropForgetsPack() {
        load()
        IconPacks.drop("com.pack")
        assertEquals(IconPacks.State.NONE, IconPacks.state("com.pack"))
        assertEquals(1, load())
        assertEquals(2, fake.appfilterCalls.get())
    }

    @Test fun installedDistinctSortedWithoutSelf() {
        val spm = shadowOf(app.packageManager)
        fun pack(pkg: String, label: String, vararg actions: String) {
            val ai = ApplicationInfo().apply { packageName = pkg; enabled = true; nonLocalizedLabel = label }
            spm.installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = ai })
            actions.forEachIndexed { n, a ->
                val cls = "$pkg.A$n"
                spm.addOrUpdateActivity(ActivityInfo().apply {
                    packageName = pkg; name = cls; applicationInfo = ai; nonLocalizedLabel = label; enabled = true; exported = true
                })
                spm.addIntentFilterForActivity(ComponentName(pkg, cls), IntentFilter(a))
            }
        }
        pack("com.zeta", "Zeta", "org.adw.launcher.THEMES", "com.novalauncher.THEME")
        pack("com.alpha", "alpha", "com.anddoes.launcher.THEME")
        pack(app.packageName + "x", "Plain")
        pack(app.packageName, "Self", "org.adw.launcher.THEMES")
        val list = SystemIconPackSource(app.packageManager, app.packageName).installed()
        assertEquals(listOf("com.alpha", "com.zeta"), list.map { it.pkg })
        assertEquals(listOf("alpha", "Zeta"), list.map { it.label })
    }

    @Test fun manyNonItemTagsAreCappedAndFlagged() {
        val xml = "<resources>" + "<scale factor=\"1\"/>".repeat(50) + "</resources>"
        val p = Xml.newPullParser()
        p.setInput(java.io.StringReader(xml))
        val r = AppFilterParser.parse(p, maxItems = 5)
        assertTrue(r.tooManyTags)
        val p2 = Xml.newPullParser()
        p2.setInput(java.io.StringReader("<resources><item component=\"ComponentInfo{a/.B}\" drawable=\"x\"/></resources>"))
        assertFalse(AppFilterParser.parse(p2).tooManyTags)
    }

    @Test fun byteCapMeasuresBeforeInflating() {
        val cap = IconPacks.MAX_APPFILTER_BYTES
        assertTrue(IconPacks.underByteCap(ByteArrayInputStream(ByteArray(cap)), cap))
        assertFalse(IconPacks.underByteCap(ByteArrayInputStream(ByteArray(cap + 1)), cap))
        assertFalse(IconPacks.underByteCap(ByteArrayInputStream(ByteArray(3 * 1024 * 1024)), cap))
    }

    @Test fun unknownBoundsOnlyPassForVectors() {
        assertTrue(IconPacks.acceptableBounds(512, 512) { fail("not asked"); null })
        assertFalse(IconPacks.acceptableBounds(4096, 4096) { fail("not asked"); null })
        assertTrue(IconPacks.acceptableBounds(-1, -1) { "vector" })
        assertFalse(IconPacks.acceptableBounds(-1, -1) { "bitmap" })
        assertFalse(IconPacks.acceptableBounds(-1, -1) { "layer-list" })
        assertFalse(IconPacks.acceptableBounds(0, 0) { null })
        assertFalse(IconPacks.acceptableBounds(-1, -1) { throw IllegalStateException() })
    }
}
