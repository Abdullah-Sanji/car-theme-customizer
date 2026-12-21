package app.songhome.launcher.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class ClockZonesTest {
    private val app: android.content.Context = androidx.test.core.app.ApplicationProvider.getApplicationContext()
    private val amman = ZoneId.of("Asia/Amman")
    private fun ms(h: Int, m: Int) = LocalDateTime.of(2026, 12, 21, h, m).atZone(amman).toInstant().toEpochMilli()
    private fun zone(id: String) = ClockZones.find(id)!!

    @Test fun tenZonesAllValid() {
        assertEquals(10, ClockZones.LIST.size)
        for (z in ClockZones.LIST) assertEquals(z.id, ZoneId.of(z.id).id)
    }

    @Test fun lineFormats24h() {
        assertEquals("London 09:00", ClockZones.line(app, zone("Europe/London"), ms(12, 0), true, amman))
    }

    @Test fun lineFormats12h() {
        assertEquals("London 9:00 AM", ClockZones.line(app, zone("Europe/London"), ms(12, 0), false, amman))
    }

    @Test fun nextDayMarked() {
        assertTrue(ClockZones.line(app, zone("Asia/Tokyo"), ms(22, 0), true, amman).endsWith(" (+1 day)"))
    }

    @Test fun previousDayMarked() {
        assertTrue(ClockZones.line(app, zone("America/Los_Angeles"), ms(2, 0), true, amman).endsWith(" (\u22121 day)"))
    }

    @Test fun unknownZoneNotFound() {
        assertNull(ClockZones.find("Mars/Base"))
        assertNull(ClockZones.find(""))
    }
}
