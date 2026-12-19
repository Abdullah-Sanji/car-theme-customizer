package app.songhome.launcher

import android.app.Activity
import android.os.Bundle

/** Stub so the app is reachable from the app list even after hand-back; Task 9 implements it. */
class SettingsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle(R.string.settings_title)
    }
}
