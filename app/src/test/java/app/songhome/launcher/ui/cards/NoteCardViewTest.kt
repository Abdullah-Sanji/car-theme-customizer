package app.songhome.launcher.ui.cards

import android.app.Activity
import android.graphics.Typeface
import android.view.View
import android.widget.FrameLayout
import app.songhome.launcher.TestSupport
import app.songhome.launcher.ui.Font
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.TextSize
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NoteCardViewTest {
    private lateinit var activity: Activity

    @Before fun setUp() {
        TestSupport.reset()
        activity = TestSupport.setUp(Activity::class.java).get()
    }

    @After fun tearDown() = TestSupport.reset()

    private fun attached(text: String, w: Int = 600, h: Int = 300): NoteCardView {
        val v = NoteCardView(activity, text)
        activity.setContentView(FrameLayout(activity).apply { addView(v, w, h) })
        TestSupport.idleMain()
        return v
    }

    /** The value set on the view (View.getTextDirection() returns the resolved one, which the app's missing RTL support pins to first-strong). */
    private fun rawTextDirection(v: View): Int = View::class.java.getMethod("getRawTextDirection").invoke(v) as Int

    @Test fun emptyShowsHint() {
        val v = attached("")
        assertEquals("Empty note. Long-press, then Edit note.", v.textView.text.toString())
    }

    @Test fun showsTheText() {
        assertEquals("Buy bread", attached("Buy bread").textView.text.toString())
    }

    @Test fun shortTextUses28sp() {
        assertEquals(28f, attached("Buy bread").shownTextSizeSp(), 0.01f)
    }

    @Test fun shortTextScalesWithTextSetting() {
        Style.textSize = TextSize.LARGE
        assertEquals(28f * 1.15f, attached("Buy bread").shownTextSizeSp(), 0.01f)
    }

    @Test fun longTextShrinksNotBelow16sp() {
        val v = attached("lorem ipsum dolor ".repeat(16).trim(), 360, 150)
        val s = v.shownTextSizeSp()
        assertTrue("$s", s >= 16f && s < 28f)
        Style.textSize = TextSize.XLARGE
        val big = attached("lorem ipsum dolor ".repeat(16).trim(), 360, 150).shownTextSizeSp()
        assertTrue("$big", big >= 16f * 1.3f - 0.01f)
    }

    @Test fun overflowEllipsizesAtMinSize() {
        val v = attached("word ".repeat(56).trim(), 240, 90)
        assertEquals(16f, v.shownTextSizeSp(), 0.01f)
        assertEquals(android.text.TextUtils.TruncateAt.END, v.textView.ellipsize)
    }

    @Test fun fontFollowsStyle() {
        Style.font = Font.SERIF
        val v = attached("Buy bread")
        assertEquals(Typeface.create("serif", Typeface.NORMAL), v.textView.typeface)
    }

    @Test fun arabicNoteFirstStrongRtl() {
        val v = attached("اشتر الخبز")
        assertEquals(View.TEXT_DIRECTION_FIRST_STRONG, rawTextDirection(v.textView))
    }
}
