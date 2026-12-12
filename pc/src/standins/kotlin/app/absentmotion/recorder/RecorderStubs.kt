package app.absentmotion.recorder

import android.app.Activity
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Desktop stand-ins for the Android screen recorder. Recording itself is
 * Android-only (MediaProjection); the holder/state mirror the real API so
 * shared settings code compiles and simply never records here.
 */
object ScreenRecorderHolder {
    @Volatile var consentData: Intent? = null
    @Volatile var resultCode: Int = 0
    @Volatile var contentWidth = 0
    @Volatile var contentHeight = 0
    @Volatile var densityDpi = 0
}

object ScreenRecorderState {
    val recording = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)
}

class RecorderCountdownActivity : Activity()

class ScreenRecorderService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun stop(context: Context) {}
    }
}
