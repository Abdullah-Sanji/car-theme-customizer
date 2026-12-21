package app.songhome.launcher.people

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.annotation.StringRes
import app.songhome.launcher.R
import app.songhome.launcher.layout.CallApp
import app.songhome.launcher.layout.Contact
import app.songhome.launcher.settings.Valet

/**
 * Opens the phone app's dialer with the number filled in (ACTION_DIAL: nothing is ever dialled without the
 * driver pressing the call button, and no permission is needed) or a WhatsApp chat (`https://wa.me/<digits>`
 * aimed at the WhatsApp or WhatsApp Business package only, never a browser).
 */
object CallLauncher {
    val NO_PHONE = R.string.people_no_phone
    val NO_WHATSAPP = R.string.people_no_whatsapp
    val BAD_WA_NUMBER = R.string.people_bad_wa_number
    val WA_PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")

    internal fun dialIntent(number: String): Intent =
        Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(Phone.dialable(number)))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    internal fun waIntent(digits: String, pkg: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits")).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun open(ctx: Context, c: Contact) {
        if (c.app == CallApp.WHATSAPP) openWhatsApp(ctx, c) else openDialer(ctx, c)
    }

    private fun openDialer(ctx: Context, c: Contact) {
        try {
            ctx.startActivity(dialIntent(c.number))
        } catch (e: ActivityNotFoundException) {
            toast(ctx, NO_PHONE)
        } catch (e: SecurityException) {
            toast(ctx, NO_PHONE)
        }
    }

    private fun openWhatsApp(ctx: Context, c: Contact) {
        val digits = Phone.whatsappDigits(c.number) ?: return toast(ctx, BAD_WA_NUMBER)
        // Valet mode hides some apps from every Song Home surface: never open one of those from here either.
        val allowed = WA_PACKAGES.filterNot { Valet.hidesPackage(ctx, it) }
        if (allowed.isEmpty()) return toast(ctx, Valet.VALET_ON)
        for (pkg in allowed) {
            try {
                ctx.startActivity(waIntent(digits, pkg))
                return
            } catch (e: ActivityNotFoundException) {
                // try the next package
            } catch (e: SecurityException) {
                // try the next package
            }
        }
        toast(ctx, NO_WHATSAPP)
    }

    private fun toast(ctx: Context, @StringRes msg: Int) = Toast.makeText(ctx, ctx.getString(msg), Toast.LENGTH_SHORT).show()
}
