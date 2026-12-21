package app.songhome.launcher.note

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class NoteEditActivityTest {
    @Before fun setUp() = TestSupport.reset()
    @After fun tearDown() = TestSupport.reset()

    private lateinit var ctl: ActivityController<NoteEditActivity>

    private fun open(text: String? = null): NoteEditActivity {
        val i = Intent(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>(), NoteEditActivity::class.java)
            .putExtra(NoteEditActivity.EXTRA_CARD_ID, "note")
            .putExtra(NoteEditActivity.EXTRA_ORIENTATION, "LANDSCAPE")
        if (text != null) i.putExtra(NoteEditActivity.EXTRA_TEXT, text)
        ctl = TestSupport.track(Robolectric.buildActivity(NoteEditActivity::class.java, i).setup())
        return ctl.get()
    }

    private fun texts(v: View): List<TextView> =
        if (v is TextView) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    @Test fun showsInitialTextTitleAndHint() {
        val a = open("Buy bread")
        assertEquals("Buy bread", a.editText.text.toString())
        assertEquals("Write a short note", a.editText.hint.toString())
        assertEquals(true, texts(a.window.decorView).any { it.text.toString() == "Sticky note" })
    }

    @Test fun savesTrimmedText() {
        val a = open()
        a.editText.setText("  Buy bread \n ")
        a.saveButton.performClick()
        val sa = shadowOf(a)
        assertEquals(Activity.RESULT_OK, sa.resultCode)
        assertEquals("Buy bread", sa.resultIntent.getStringExtra(NoteEditActivity.EXTRA_TEXT))
        assertEquals("note", sa.resultIntent.getStringExtra(NoteEditActivity.EXTRA_CARD_ID))
        assertEquals("LANDSCAPE", sa.resultIntent.getStringExtra(NoteEditActivity.EXTRA_ORIENTATION))
        assertEquals(true, a.isFinishing)
    }

    @Test fun lengthCappedAt280() {
        val a = open()
        a.editText.setText("x".repeat(400))
        assertEquals(280, a.editText.text.length)
        a.saveButton.performClick()
        assertEquals(280, shadowOf(a).resultIntent.getStringExtra(NoteEditActivity.EXTRA_TEXT)!!.length)
    }

    @Test fun cancelReturnsCanceled() {
        val a = open("keep")
        a.editText.setText("changed")
        a.cancelButton.performClick()
        assertEquals(Activity.RESULT_CANCELED, shadowOf(a).resultCode)
        assertNull(shadowOf(a).resultIntent)
        assertEquals(true, a.isFinishing)
    }

    @Test fun rotationKeepsText() {
        val a = open("start")
        a.editText.setText("typed but not saved")
        ctl.recreate()
        assertEquals("typed but not saved", ctl.get().editText.text.toString())
    }

    @Test fun counterShowsLength() {
        val a = open("Hello world!")
        assertEquals("12 / 280", a.counter.text.toString())
        a.editText.setText("abc")
        assertEquals("3 / 280", a.counter.text.toString())
    }

    @Test fun noAutoKeyboard() {
        val a = open("x")
        assertFalse(a.editText.isFocused)
    }
}
