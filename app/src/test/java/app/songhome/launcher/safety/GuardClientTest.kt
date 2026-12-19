package app.songhome.launcher.safety

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.SongHomeApp
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class GuardClientTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test fun mainProcessBindsTheGuardAtAppStart() {
        assertNotNull((app as SongHomeApp).guardClient)
        val bound = shadowOf(app).boundServiceConnections
        assertTrue(bound.contains(app.guardClient!!.connection))
    }

    @Test fun bindDoesNotThrow() {
        assertNotNull(GuardClient(app).bind())
    }
}
