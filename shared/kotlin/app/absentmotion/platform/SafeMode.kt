package app.absentmotion.platform

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Crash recovery. A run that never reached a clean exit counts as a crash, and
 * two in a row start the next launch in safe mode: the optional and alpha
 * subsystems stay off until the person chooses to continue, roll back or leave
 * safe mode.
 */
internal object SafeMode {
    private const val PREFS = "safe_mode"
    private const val OPEN = "open"
    private const val STREAK = "streak"

    /** This session is in safe mode. */
    var active by mutableStateOf(false)
        private set

    /** The safe-mode dialog should be shown. */
    var offered by mutableStateOf(false)
        private set

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Call once at startup; returns whether this run is in safe mode. */
    fun start(context: Context): Boolean {
        val prefs = prefs(context)
        val crashed = prefs.getBoolean(OPEN, false)
        val streak = if (crashed) prefs.getInt(STREAK, 0) + 1 else 0
        prefs.edit().putBoolean(OPEN, true).putInt(STREAK, streak).apply()
        active = streak >= 2
        offered = active
        return active
    }

    /** The app is closing normally, so the next start is not a crash. */
    fun cleanExit(context: Context) {
        prefs(context).edit().putBoolean(OPEN, false).putInt(STREAK, 0).apply()
    }

    /** Continues this session with safe mode off; the streak is kept for next time. */
    fun dismiss() {
        offered = false
        active = false
    }

    /** Keeps the safe settings for this session and stops asking. */
    fun stay() {
        offered = false
    }

    /** Turns safe mode off for good and forgets the crash streak. */
    fun leave(context: Context) {
        cleanExit(context)
        offered = false
        active = false
    }
}
