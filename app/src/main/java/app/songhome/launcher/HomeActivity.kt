package app.songhome.launcher

import android.app.Activity
import android.os.Bundle

/** Placeholder home screen; Task 5 builds the real one. Reached through the `HomeAlias` activity-alias. */
class HomeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
    }
}
