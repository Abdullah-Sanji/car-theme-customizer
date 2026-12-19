package app.songhome.launcher.apps

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.Toast

/** Starts apps from the home screen. Never throws: a missing app shows a short toast. */
object AppLauncher {
    const val NOT_AVAILABLE = "App not available"

    fun launch(ctx: Context, component: String): Boolean {
        val cn = ComponentName.unflattenFromString(component)
        val intent = if (cn != null) {
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(cn)
        } else {
            null
        }
        return start(ctx, intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
    }

    fun start(ctx: Context, intent: Intent?): Boolean {
        try {
            if (intent != null) {
                ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            }
        } catch (e: ActivityNotFoundException) {
            // fall through to the toast
        } catch (e: SecurityException) {
            // not exported or otherwise refused
        }
        Toast.makeText(ctx, NOT_AVAILABLE, Toast.LENGTH_SHORT).show()
        return false
    }
}
