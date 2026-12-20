package app.songhome.launcher.places

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.NavApp
import app.songhome.launcher.layout.Place
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class PlacesEditActivityTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val ser = ListSerializer(Place.serializer())

    @Before fun setUp() = TestSupport.syncBackground()
    @After fun tearDown() = TestSupport.reset()

    private fun intent(places: List<Place> = emptyList()) = Intent(app, PlacesEditActivity::class.java)
        .putExtra(PlacesEditActivity.EXTRA_PLACES, Json.encodeToString(ser, places))
        .putExtra(PlacesEditActivity.EXTRA_CARD_ID, "card-1")
        .putExtra(PlacesEditActivity.EXTRA_ORIENTATION, "LANDSCAPE")

    private fun start(places: List<Place> = emptyList()) =
        TestSupport.track(Robolectric.buildActivity(PlacesEditActivity::class.java, intent(places)).setup())

    private fun result(a: PlacesEditActivity) =
        Json.decodeFromString(ser, shadowOf(a).resultIntent.getStringExtra(PlacesEditActivity.EXTRA_PLACES)!!)

    @Test fun buildsFourRowsFromGivenPlaces() {
        val a = start(listOf(Place("Home", "🏢", "Abdali", NavApp.WAZE))).get()
        val rows = a.rowsForTest()
        assertEquals(4, rows.size)
        assertEquals("Home", rows[0].name.text.toString())
        assertEquals("Abdali", rows[0].address.text.toString())
        assertEquals("", rows[1].name.text.toString())
        assertEquals("Name, e.g. Home", rows[1].name.hint.toString())
        assertEquals("Address, place name or lat,lng", rows[1].address.hint.toString())
        assertEquals(NavApp.WAZE, rows[0].app)
        assertEquals(NavApp.MAPS, rows[1].app)
        assertEquals(Place.ICONS.size, rows[0].chips.size)
    }

    @Test fun savesCleanedPlaces() {
        val c = start(); val a = c.get()
        val r = a.rowsForTest()
        r[0].name.setText("Home"); r[0].address.setText("Abdali, Amman"); r[0].chips[0].performClick()
        r[1].name.setText("Ignored"); r[1].address.setText("   ")
        r[2].address.setText("  31.9539,35.9106  "); r[2].choose(NavApp.WAZE); r[2].chips[1].performClick()
        a.saveButton.performClick()
        assertEquals(Activity.RESULT_OK, shadowOf(a).resultCode)
        assertTrue(a.isFinishing)
        assertEquals(
            listOf(Place("Home", "🏠", "Abdali, Amman", NavApp.MAPS), Place("31.9539,35.9106", "🏢", "31.9539,35.9106", NavApp.WAZE)),
            result(a),
        )
    }

    @Test fun cancelReturnsCanceled() {
        val a = start().get()
        a.rowsForTest()[0].address.setText("x")
        a.cancelButton.performClick()
        assertEquals(Activity.RESULT_CANCELED, shadowOf(a).resultCode)
        assertTrue(a.isFinishing)
    }

    @Test fun iconChipsSetIcon() {
        val a = start().get()
        val r = a.rowsForTest()[0]
        r.address.setText("x")
        r.chips[2].performClick()
        a.saveButton.performClick()
        assertEquals("🕌", result(a).single().icon)
    }

    @Test fun lengthsAreCapped() {
        val a = start().get()
        val r = a.rowsForTest()[0]
        r.name.setText("n".repeat(40)); r.address.setText("q".repeat(300))
        // LengthFilter trims typed text; setText applies filters too.
        assertEquals(24, r.name.text.length)
        assertEquals(200, r.address.text.length)
        a.saveButton.performClick()
        val p = result(a).single()
        assertEquals(24, p.label.length); assertEquals(200, p.query.length)
    }

    @Test fun echoesCardIdAndOrientation() {
        val a = start().get()
        a.rowsForTest()[0].address.setText("x")
        a.saveButton.performClick()
        val out = shadowOf(a).resultIntent
        assertEquals("card-1", out.getStringExtra(PlacesEditActivity.EXTRA_CARD_ID))
        assertEquals("LANDSCAPE", out.getStringExtra(PlacesEditActivity.EXTRA_ORIENTATION))
    }

    @Test fun rotationKeepsTypedText() {
        val c = start(listOf(Place("Home", "🏠", "Abdali", NavApp.MAPS)))
        val r = c.get().rowsForTest()
        r[1].name.setText("Work"); r[1].address.setText("Shmeisani"); r[1].choose(NavApp.WAZE); r[1].chips[3].performClick()
        val state = Bundle()
        c.saveInstanceState(state)
        c.destroy()
        val c2 = TestSupport.track(Robolectric.buildActivity(PlacesEditActivity::class.java, intent(listOf(Place("Home", "🏠", "Abdali", NavApp.MAPS)))).setup(state))
        val r2 = c2.get().rowsForTest()
        assertEquals("Work", r2[1].name.text.toString())
        assertEquals("Shmeisani", r2[1].address.text.toString())
        assertEquals(NavApp.WAZE, r2[1].app)
        c2.get().saveButton.performClick()
        assertEquals("⛽", result(c2.get())[1].icon)
    }
}
