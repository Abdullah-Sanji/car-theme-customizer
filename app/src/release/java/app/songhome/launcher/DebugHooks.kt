package app.songhome.launcher

import android.content.Context

/** Release builds have no debug hooks. */
object DebugHooks {
    @Suppress("UNUSED_PARAMETER")
    fun install(ctx: Context) = Unit

    fun shareDirOverride(): java.io.File? = null

    fun shareCrashAfter(): Int? = null
}
