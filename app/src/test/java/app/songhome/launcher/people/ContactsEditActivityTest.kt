package app.songhome.launcher.people

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.Background
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.CallApp
import app.songhome.launcher.layout.Contact
import app.songhome.launcher.settings.WallpaperPickerActivity
import app.songhome.launcher.ui.EditController
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ContactsEditActivityTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val ser = ListSerializer(Contact.serializer())
    private lateinit var ctl: ActivityController<ContactsEditActivity>

    private val filesDir: File by lazy { io { app.filesDir } }

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    @Before fun setUp() { TestSupport.reset(); TestSupport.syncBackground(); io { File(filesDir, "people").deleteRecursively() } }
    @After fun tearDown() { PeoplePhotos.resetForTest(); TestSupport.reset() }

    private fun open(initial: List<Contact>? = null): ContactsEditActivity {
        val i = Intent(app, ContactsEditActivity::class.java)
            .putExtra(ContactsEditActivity.EXTRA_CARD_ID, "people")
            .putExtra(ContactsEditActivity.EXTRA_ORIENTATION, "LANDSCAPE")
        if (initial != null) i.putExtra(ContactsEditActivity.EXTRA_CONTACTS, Json.encodeToString(ser, initial))
        ctl = TestSupport.track(Robolectric.buildActivity(ContactsEditActivity::class.java, i).setup())
        return ctl.get()
    }

    private fun saved(a: ContactsEditActivity): List<Contact> {
        a.saveButton.performClick()
        return Json.decodeFromString(ser, shadowOf(a).resultIntent.getStringExtra(ContactsEditActivity.EXTRA_CONTACTS)!!)
    }

    private fun texts(v: View): List<TextView> =
        if (v is TextView) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    @Test fun showsSixRowsAndTitle() {
        val a = open()
        assertEquals(6, a.rowsForTest().size)
        assertTrue(texts(a.window.decorView).any { it.text.toString() == "Favourite people" })
        assertEquals("Name", a.rowsForTest()[0].name.hint.toString())
        assertEquals("Phone number, e.g. +962 7…", a.rowsForTest()[0].number.hint.toString())
    }

    @Test fun savesCleanedContacts() {
        val a = open()
        val r = a.rowsForTest()
        r[0].name.setText("  Mum "); r[0].number.setText(" +962 7 9123 4567 ")
        r[1].name.setText("No digits"); r[1].number.setText("abc")
        r[2].name.setText(""); r[2].number.setText("0791234567")
        r[3].name.setText("Only name")
        val got = saved(a)
        assertEquals(listOf(Contact("Mum", "+962 7 9123 4567"), Contact("0791234567", "0791234567")), got)
        val sa = shadowOf(a)
        assertEquals(Activity.RESULT_OK, sa.resultCode)
        assertEquals("people", sa.resultIntent.getStringExtra(ContactsEditActivity.EXTRA_CARD_ID))
        assertTrue(a.isFinishing)
    }

    @Test fun arabicDigitNumberIsSavedAsAscii() {
        val a = open(listOf(Contact("Sami", "٠٧٩١٢٣٤٥٦٧")))
        assertEquals("0791234567", saved(a).single().number)
    }

    @Test fun capsLengths() {
        val a = open()
        val r = a.rowsForTest()[0]
        r.name.setText("n".repeat(40)); r.number.setText("1".repeat(40))
        assertEquals(24, r.name.text.length)
        assertEquals(24, r.number.text.length)
        val got = saved(a)
        assertEquals(24, got[0].name.length)
        assertEquals(24, got[0].number.length)
    }

    @Test fun callWhatsAppChoice() {
        val a = open(listOf(Contact("Mum", "+962791234567"), Contact("Ali", "+962791234568", app = CallApp.WHATSAPP)))
        val r = a.rowsForTest()
        assertEquals(CallApp.PHONE, r[0].app)
        assertEquals(CallApp.WHATSAPP, r[1].app)
        r[0].choose(CallApp.WHATSAPP)
        r[1].choose(CallApp.PHONE)
        assertEquals(listOf(CallApp.WHATSAPP, CallApp.PHONE), saved(a).map { it.app })
    }

    @Test fun waHintShownWithoutCountryCode() {
        val a = open()
        val r = a.rowsForTest()[0]
        assertEquals("WhatsApp needs the full number with country code (+962…).", r.hint.text.toString())
        assertEquals(View.GONE, r.hint.visibility)
        r.number.setText("501234567")
        assertEquals(View.GONE, r.hint.visibility) // Call chosen
        r.choose(CallApp.WHATSAPP)
        assertEquals(View.VISIBLE, r.hint.visibility)
        r.number.setText("+971501234567")
        assertEquals(View.GONE, r.hint.visibility)
        r.number.setText("0791234567") // Jordan local numbers are understood
        assertEquals(View.GONE, r.hint.visibility)
    }

    private fun makePhoto(): File = io {
        val src = File(app.cacheDir, "pick.png").apply { parentFile!!.mkdirs() }
        src.outputStream().use { Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(-0xff00ff) }.compress(Bitmap.CompressFormat.PNG, 100, it) }
        src
    }

    private fun pick(a: ContactsEditActivity, row: Int, path: String) {
        a.rowsForTest()[row].photoButton.performClick()
        val req = shadowOf(a).nextStartedActivityForResult
        assertEquals(WallpaperPickerActivity::class.java.name, req.intent.component?.className)
        assertEquals("pickPicture", req.intent.getStringExtra(WallpaperPickerActivity.EXTRA_TARGET))
        assertEquals(EditController.REQ_CONTACT_PHOTO, req.requestCode)
        shadowOf(a).receiveResult(req.intent, Activity.RESULT_OK, Intent().putExtra(WallpaperPickerActivity.EXTRA_PICKED_PATH, path))
        TestSupport.idleMain()
    }

    @Test fun photoPickAndImport() {
        val a = open(listOf(Contact("Mum", "+962791234567")))
        assertEquals("Photo…", a.rowsForTest()[0].photoButton.text.toString())
        pick(a, 0, makePhoto().path)
        val row = a.rowsForTest()[0]
        assertTrue(Contact.PHOTO_NAME.matches(row.photo))
        assertTrue(io { File(File(filesDir, "people"), row.photo).isFile })
        assertEquals("Change photo", row.photoButton.text.toString())
        assertEquals(View.VISIBLE, row.removeButton.visibility)
        assertEquals(View.GONE, row.spinner.visibility)
        assertEquals(row.photo, saved(a)[0].photo)
    }

    @Test fun importRunsOnBackgroundNotMain() {
        val a = open(listOf(Contact("Mum", "+962791234567")))
        var onMain: Boolean? = null
        PeoplePhotos.threadSeam = { onMain = it }
        pick(a, 0, makePhoto().path)
        assertEquals(false, onMain)
    }

    @Test fun spinnerShowsWhileImporting() {
        val a = open(listOf(Contact("Mum", "+962791234567")))
        val queued = ArrayList<Runnable>()
        Background.executor = java.util.concurrent.Executor { queued.add(it) }
        a.rowsForTest()[0].photoButton.performClick()
        val req = shadowOf(a).nextStartedActivityForResult
        shadowOf(a).receiveResult(req.intent, Activity.RESULT_OK, Intent().putExtra(WallpaperPickerActivity.EXTRA_PICKED_PATH, makePhoto().path))
        assertEquals(View.VISIBLE, a.rowsForTest()[0].spinner.visibility)
        TestSupport.syncBackground()
        queued.forEach { t -> Thread(t).apply { start(); join() } }
        TestSupport.idleMain()
        assertEquals(View.GONE, a.rowsForTest()[0].spinner.visibility)
    }

    @Test fun badPictureToastAndNoPhoto() {
        val a = open(listOf(Contact("Mum", "+962791234567")))
        val junk = io { File(app.cacheDir, "junk.png").apply { writeText("not a picture, really not a picture") } }
        pick(a, 0, junk.path)
        assertEquals("This picture can't be used", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertEquals("", a.rowsForTest()[0].photo)
        assertEquals(View.GONE, a.rowsForTest()[0].spinner.visibility)
    }

    @Test fun removePhotoClears() {
        val a = open(listOf(Contact("Mum", "+962791234567", photo = "abcd1234.jpg")))
        val row = a.rowsForTest()[0]
        assertEquals("Change photo", row.photoButton.text.toString())
        assertEquals("Remove photo", row.removeButton.text.toString())
        row.removeButton.performClick()
        assertEquals("", row.photo)
        assertEquals("Photo…", row.photoButton.text.toString())
        assertEquals(View.GONE, row.removeButton.visibility)
        assertEquals("", saved(a)[0].photo)
    }

    @Test fun rotationKeepsRows() {
        val a = open(listOf(Contact("Mum", "+962791234567", photo = "abcd1234.jpg")))
        a.rowsForTest()[1].name.setText("Typed")
        a.rowsForTest()[1].number.setText("123")
        a.rowsForTest()[1].choose(CallApp.WHATSAPP)
        ctl.recreate()
        val r = ctl.get().rowsForTest()
        assertEquals("Mum", r[0].name.text.toString())
        assertEquals("abcd1234.jpg", r[0].photo)
        assertEquals("Typed", r[1].name.text.toString())
        assertEquals("123", r[1].number.text.toString())
        assertEquals(CallApp.WHATSAPP, r[1].app)
    }

    @Test fun echoesCardIdAndOrientation() {
        val a = open()
        a.rowsForTest()[0].number.setText("0791234567")
        a.saveButton.performClick()
        val d = shadowOf(a).resultIntent
        assertEquals("people", d.getStringExtra(ContactsEditActivity.EXTRA_CARD_ID))
        assertEquals("LANDSCAPE", d.getStringExtra(ContactsEditActivity.EXTRA_ORIENTATION))
    }

    @Test fun cancelReturnsCanceled() {
        val a = open(listOf(Contact("Mum", "+962791234567")))
        a.cancelButton.performClick()
        assertEquals(Activity.RESULT_CANCELED, shadowOf(a).resultCode)
        assertNull(shadowOf(a).resultIntent)
    }

    @Test fun invalidPhotoNameInInputIsDropped() {
        val a = open(listOf(Contact("Mum", "+962791234567", photo = "../x.jpg")))
        assertEquals("", saved(a)[0].photo)
    }
}
