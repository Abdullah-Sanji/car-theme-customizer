package app.songhome.launcher.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.look.CardColors
import app.songhome.launcher.settings.Prefs
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
class CardStyleActivityTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        Thread {
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            Prefs.load(app).firstRunDone = true
        }.apply { start(); join() }
    }

    @After fun tearDown() = TestSupport.reset()

    private fun intentFor(card: Card) = Intent(app, CardStyleActivity::class.java)
        .putExtra(CardStyleActivity.EXTRA_CARD, Json.encodeToString(Card.serializer(), card))
        .putExtra(CardStyleActivity.EXTRA_CARD_ID, card.id)
        .putExtra(CardStyleActivity.EXTRA_ORIENTATION, Orientation.LANDSCAPE.name)

    private val clock = Card("clk", CardType.CLOCK, 0, 0, 2, 2)
    private val music = Card("mus", CardType.MUSIC, 2, 0, 2, 2)

    private fun open(card: Card = clock): CardStyleActivity {
        val c = Robolectric.buildActivity(CardStyleActivity::class.java, intentFor(card))
        TestSupport.track(c)
        c.setup()
        TestSupport.idleMain()
        return c.get()
    }

    private fun texts(v: View): List<TextView> =
        if (v is TextView) listOf(v)
        else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    private fun swatch(a: CardStyleActivity, key: String) = a.swatchesForTest()[CardColors.PALETTE.indexOfFirst { it.key == key }]

    private fun result(a: CardStyleActivity): Card {
        val data = shadowOf(a).resultIntent
        return Json.decodeFromString(Card.serializer(), data.getStringExtra(CardStyleActivity.EXTRA_CARD)!!)
    }

    @Test fun showsTenSwatches() {
        assertEquals(10, open().swatchesForTest().size)
    }

    @Test fun saveReturnsChosenColourAndTransparency() {
        val a = open()
        swatch(a, "navy").performClick()
        a.sameSwitchForTest().isChecked = false
        a.seekForTest().progress = 3
        a.saveForTest().performClick()
        assertEquals(Activity.RESULT_OK, shadowOf(a).resultCode)
        val r = result(a)
        assertEquals("navy", r.color)
        assertEquals(30, r.transparency)
    }

    @Test fun sameAsOthersReturnsMinusOne() {
        val a = open(clock.copy(transparency = 50))
        assertTrue(!a.sameSwitchForTest().isChecked)
        a.sameSwitchForTest().isChecked = true
        a.saveForTest().performClick()
        assertEquals(-1, result(a).transparency)
    }

    @Test fun clockRowsOnlyForClockCards() {
        assertEquals(View.GONE, open(music).clockRowsForTest().visibility)
        assertEquals(View.VISIBLE, open(clock).clockRowsForTest().visibility)
    }

    @Test fun clockFaceAndZoneReturned() {
        val a = open()
        val root = a.window.decorView
        texts(root).first { it.text.toString() == "Analog" }.performClick()
        texts(root).first { it.text.toString() == "London" }.performClick()
        a.saveForTest().performClick()
        val r = result(a)
        assertEquals("analog", r.face)
        assertEquals("Europe/London", r.zone2)
    }

    @Test fun cancelReturnsCanceled() {
        val a = open()
        swatch(a, "navy").performClick()
        a.cancelForTest().performClick()
        assertEquals(Activity.RESULT_CANCELED, shadowOf(a).resultCode)
        assertTrue(a.isFinishing)
    }

    @Test fun rotationKeepsChoices() {
        val c = Robolectric.buildActivity(CardStyleActivity::class.java, intentFor(clock))
        TestSupport.track(c)
        c.setup()
        TestSupport.idleMain()
        val a = c.get()
        swatch(a, "plum").performClick()
        a.sameSwitchForTest().isChecked = false
        a.seekForTest().progress = 5
        texts(a.window.decorView).first { it.text.toString() == "Flip" }.performClick()
        val state = android.os.Bundle()
        c.saveInstanceState(state)
        c.pause().stop().destroy()
        val c2 = Robolectric.buildActivity(CardStyleActivity::class.java, intentFor(clock))
        TestSupport.track(c2)
        c2.setup(state)
        TestSupport.idleMain()
        val b = c2.get()
        b.saveForTest().performClick()
        val r = result(b)
        assertEquals("plum", r.color)
        assertEquals(50, r.transparency)
        assertEquals("flip", r.face)
    }

    @Test fun echoesCardIdAndOrientation() {
        val a = open()
        a.saveForTest().performClick()
        val data = shadowOf(a).resultIntent
        assertEquals("clk", data.getStringExtra(CardStyleActivity.EXTRA_CARD_ID))
        assertEquals(Orientation.LANDSCAPE.name, data.getStringExtra(CardStyleActivity.EXTRA_ORIENTATION))
    }

    @Test fun previewFollowsChoice() {
        val a = open()
        swatch(a, "teal").performClick()
        val bg = a.previewForTest().background
        val fill = (if (bg is LayerDrawable) bg.getDrawable(0) else bg) as GradientDrawable
        val teal = CardColors.PALETTE.first { it.key == "teal" }.value!!
        assertEquals(teal and 0x00FFFFFF, fill.color!!.defaultColor and 0x00FFFFFF)
        assertNotNull(a)
    }
}
