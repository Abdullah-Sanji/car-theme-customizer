package app.songhome.launcher

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class SongHomeAppTest {
    @Test
    fun applicationIsSongHomeApp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertTrue(app is SongHomeApp)
    }
}
