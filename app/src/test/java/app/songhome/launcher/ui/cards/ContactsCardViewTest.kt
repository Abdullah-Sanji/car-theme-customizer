package app.songhome.launcher.ui.cards

import android.app.Activity
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import app.songhome.launcher.Background
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.CallApp
import app.songhome.launcher.layout.Contact
import app.songhome.launcher.ui.Style
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ContactsCardViewTest {
    private lateinit var activity: Activity

    @Before fun setUp() {
        Style.resetForTest()
        TestSupport.syncBackground()
        activity = TestSupport.setUp(Activity::class.java).get()
    }

    @After fun tearDown() { app.songhome.launcher.people.PeoplePhotos.resetForTest(); TestSupport.reset() }

    private fun people(n: Int, app: CallApp = CallApp.PHONE) = (1..n).map { Contact("Person $it", "+9627912345$it", app = app) }

    // 3x1 on the landscape grid is 693 x 198 px; 3x3 is 693 x 594.
    private fun card(c: List<Contact>, w: Int = 693, h: Int = 198): ContactsCardView {
        val v = ContactsCardView(activity, c)
        activity.setContentView(FrameLayout(activity).apply { addView(v, w, h) })
        TestSupport.idleMain()
        return v
    }

    private fun texts(v: View): List<String> =
        if (v is TextView && v.visibility == View.VISIBLE) listOf(v.text.toString())
        else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    @Test fun emptyShowsHint() {
        val v = card(emptyList())
        assertTrue(v.facesForTest().isEmpty())
        assertEquals(View.VISIBLE, v.hint.visibility)
        assertEquals("No people yet. Long-press, then Edit people.", v.hint.text.toString())
    }

    @Test fun sixFacesWideRow() {
        val v = card(people(6))
        val faces = v.facesForTest()
        assertEquals(6, faces.size)
        assertEquals(1, faces.map { it.top }.toSet().size)
        assertEquals(6, faces.map { it.left }.toSet().size)
        assertTrue(faces.all { it.right <= v.width && it.bottom <= v.height })
        assertEquals(View.GONE, v.hint.visibility)
    }

    @Test fun tallCardGrid3Columns() {
        val v = card(people(6), 693, 594)
        val faces = v.facesForTest()
        assertEquals(3, faces.map { it.left }.toSet().size)
        assertEquals(2, faces.map { it.top }.toSet().size)
    }

    @Test fun moreThanSixAreIgnored() {
        assertEquals(6, card(people(9)).facesForTest().size)
    }

    @Test fun initials() {
        assertEquals("SH", ContactsCardView.initials("Sami Haddad"))
        assertEquals("S", ContactsCardView.initials("sami"))
        assertEquals("أع", ContactsCardView.initials("أحمد علي"))
        assertEquals("?", ContactsCardView.initials("  "))
    }

    @Test fun photoLoadedOffMain() {
        val files = activity.applicationContext.let { c -> var f: File? = null; Thread { f = c.filesDir }.apply { start(); join() }; f!! }
        Thread {
            val dir = File(files, "people").apply { mkdirs() }
            File(dir, "abcd1234.jpg").outputStream().use {
                Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
            }
        }.apply { start(); join() }
        var ranOnMain: Boolean? = null
        Background.executor = Executor { r ->
            Thread { ranOnMain = android.os.Looper.myLooper() == android.os.Looper.getMainLooper(); r.run() }.apply { start(); join() }
        }
        val v = card(listOf(Contact("Mum", "+962791234567", photo = "abcd1234.jpg")))
        assertEquals(false, ranOnMain)
        val face = v.facesForTest()[0] as ContactsCardView.Face
        assertNotNull(face.circle.bitmap)
    }

    @Test fun missingPhotoFileFallsBackToInitials() {
        val v = card(listOf(Contact("Mum Haddad", "+962791234567", photo = "abcd1234.jpg")))
        val face = v.facesForTest()[0] as ContactsCardView.Face
        assertNull(face.circle.bitmap)
        assertEquals("MH", face.circle.initials)
    }

    @Test fun tapCallsLauncher() {
        val c = people(2)
        val v = card(c)
        val seen = ArrayList<Contact>()
        v.onCall = { seen.add(it) }
        v.facesForTest()[1].performClick()
        assertEquals(listOf(c[1]), seen)
    }

    @Test fun tapIsInertWhileEditing() {
        val v = card(people(2))
        val seen = ArrayList<Contact>()
        v.onCall = { seen.add(it) }
        v.onEditModeChanged(true)
        v.facesForTest()[0].performClick()
        assertTrue(seen.isEmpty())
    }

    @Test fun captionText() {
        val v = card(listOf(Contact("A", "+962791234567"), Contact("B", "+962791234568", app = CallApp.WHATSAPP)))
        val t = v.facesForTest().map { texts(it) }
        assertTrue(t[0].contains("Call") && t[0].contains("A"))
        assertTrue(t[1].contains("WhatsApp") && t[1].contains("B"))
    }

    @Test fun touchTargetAtLeast64dp() {
        val min = (64 * activity.resources.displayMetrics.density).toInt()
        for (v in listOf(card(people(6)), card(people(6), 693, 594), card(people(1)))) {
            for (f in v.facesForTest()) assertTrue("${f.width}x${f.height}", f.width >= min && f.height >= min)
        }
    }
}
