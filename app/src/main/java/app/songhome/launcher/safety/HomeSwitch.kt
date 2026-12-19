package app.songhome.launcher.safety

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Turns our HOME entry (the `HomeAlias` activity-alias) on and off. Disabling the alias is what
 * hands HOME back to BYD's launcher: Android drops us as a home candidate and falls back to it.
 * Only ever touches our own alias; no other app's components, no settings writes.
 */
object HomeSwitch {
    const val CHANNEL_ID = "songhome_safety"
    private const val CHANNEL_NAME = "Song Home safety"
    private const val NOTIFICATION_ID = 1001
    private const val ALIAS = "app.songhome.launcher.HomeAlias"

    private fun alias(ctx: Context) = ComponentName(ctx.packageName, ALIAS)

    fun isOurHomeEnabled(ctx: Context): Boolean =
        ctx.packageManager.getComponentEnabledSetting(alias(ctx)) !=
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    fun enableOurHome(ctx: Context) = setAlias(ctx, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)

    /**
     * Safe from any process and thread; never throws. Several paths may hand back for the same trouble
     * (guard, crash handler, HomeActivity, USB scan); only the call that actually switches the alias off
     * posts the notification and sends HOME. The check-and-disable is atomic within a process.
     */
    fun handBackToByd(ctx: Context, reason: String) {
        // 1. The real mechanism: once the alias is off, HOME resolves to BYD's launcher.
        val wasEnabled = synchronized(this) {
            val before = try { isOurHomeEnabled(ctx) } catch (t: Throwable) { true }
            try {
                setAlias(ctx, PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
            } catch (t: Throwable) {
                // nothing else we can do; still tell the user and try to go home
            }
            before
        }
        // 2. Tell the user why, once.
        if (wasEnabled) {
            try {
                postNotification(ctx, reason)
            } catch (t: Throwable) {
                // notifications blocked: hand-back still happened
            }
        }
        // 3. Best effort: Android 10 may block background activity starts from :guard. That's fine,
        //    the system relaunches HOME (now BYD's) after our UI dies. Only when this call switched us
        //    off: a repeat (e.g. the guard on every HELLO while the user is in Song Home Settings to
        //    recover) must not yank the user out to the other launcher.
        if (!wasEnabled) return
        try {
            ctx.startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (t: Throwable) {
            // acceptable, see above
        }
    }

    private fun setAlias(ctx: Context, state: Int) {
        ctx.packageManager.setComponentEnabledSetting(alias(ctx), state, PackageManager.DONT_KILL_APP)
    }

    private fun postNotification(ctx: Context, reason: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH)
        )
        val text = "Song Home switched you back to the BYD home screen: $reason"
        val n = Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("Song Home")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIFICATION_ID, n)
    }
}
