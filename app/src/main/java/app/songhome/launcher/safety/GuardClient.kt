package app.songhome.launcher.safety

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Looper
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Binds the UI process to [GuardService] for the life of the process and drives [Heartbeat].
 * Binder callbacks run on a single background thread, never on the main thread.
 */
class GuardClient(private val ctx: Context, mainLooper: Looper = Looper.getMainLooper()) {
    val heartbeat = Heartbeat(mainLooper)
    private val executor: Executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "songhome-guard-client").apply { isDaemon = true }
    }

    internal val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (service != null) heartbeat.start(service)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            // Guard process died; BIND_AUTO_CREATE restarts it and onServiceConnected follows.
            heartbeat.stop()
        }

        override fun onBindingDied(name: ComponentName?) {
            // The binding is unusable from now on: rebind.
            heartbeat.stop()
            try { ctx.unbindService(this) } catch (t: Throwable) { }
            bind()
        }
    }

    /** Never throws. */
    fun bind(): Boolean = try {
        ctx.bindService(Intent(ctx, GuardService::class.java), Context.BIND_AUTO_CREATE, executor, connection)
    } catch (t: Throwable) {
        false
    }
}
