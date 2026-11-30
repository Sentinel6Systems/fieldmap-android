package io.github.sentinel6systems.fieldmap

import android.app.Application
import io.github.sentinel6systems.fieldmap.debug.DebugLog

/** The app's process: started for the screen and for the background service alike. */
class FieldmapApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // First, so that it sees all that follows.
        DebugLog.init(this)
    }
}
