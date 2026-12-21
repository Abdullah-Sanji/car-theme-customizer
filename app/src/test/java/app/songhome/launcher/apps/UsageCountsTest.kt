package app.songhome.launcher.apps

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.Background
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class UsageCountsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before fun setUp() { UsageCounts.resetForTest() }
    @After fun tearDown() = TestSupport.reset()

    @Test fun recordIncrementsOffMain() {
        val ranOnMain = ArrayList<Boolean>()
        Background.executor = Executor { r ->
            Thread { ranOnMain.add(Looper.myLooper() == Looper.getMainLooper()); r.run() }.apply { start(); join() }
        }
        UsageCounts.record(app, "a/a.Main")
        UsageCounts.record(app, "a/a.Main")
        UsageCounts.record(app, "b/b.Main")
        assertEquals(3, ranOnMain.size)
        assertFalse(ranOnMain.any { it })
        assertEquals(mapOf("a/a.Main" to 2, "b/b.Main" to 1), io { UsageCounts.countsBlocking(app) })
    }

    @Test fun trimKeepsTop500() {
        TestSupport.syncBackground()
        io {
            val e = app.getSharedPreferences("songhome_usage", 0).edit()
            for (i in 1..600) e.putInt("c$i/c.Main", i)
            e.commit()
        }
        UsageCounts.record(app, "new/n.Main")
        val m = io { UsageCounts.countsBlocking(app) }
        assertEquals(UsageCounts.MAX_USAGE_ENTRIES, m.size)
        assertEquals(500, UsageCounts.MAX_USAGE_ENTRIES)
        assertEquals(600, m["c600/c.Main"])
        assertTrue("c101/c.Main" in m)
        assertFalse("c1/c.Main" in m)
        assertFalse("new/n.Main" in m)
    }

    @Test fun clearEmpties() {
        TestSupport.syncBackground()
        UsageCounts.record(app, "a/a.Main")
        assertEquals(1, io { UsageCounts.countsBlocking(app) }.size)
        UsageCounts.clear(app)
        assertTrue(io { UsageCounts.countsBlocking(app) }.isEmpty())
    }

    @Test fun garbageValuesAreIgnored() {
        io { app.getSharedPreferences("songhome_usage", 0).edit().putString("x/x.Main", "oops").putInt("y/y.Main", 3).commit() }
        assertEquals(mapOf("y/y.Main" to 3), io { UsageCounts.countsBlocking(app) })
    }

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }
}
