package app.absentmotion.platform

import android.app.ActivityManager
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Crash recovery. Only a real crash counts toward the streak: a normal exit, or
 * the system killing the app in the background, does not. Two crashes in a row
 * start the next launch in safe mode, where the optional and alpha subsystems
 * stay off until the person chooses to continue, roll back or exit safe mode.
 * The Settings switch turns the whole thing off.
 */
internal object SafeMode {
    private const val PREFS = "safe_mode"
    private const val OPEN = "open"
    private const val STREAK = "streak"
    private const val CRASHED = "crashed"

    /** This session is in safe mode. */
    var active by mutableStateOf(false)
        private set

    /** The safe-mode dialog should be shown. */
    var offered by mutableStateOf(false)
        private set

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // onCreate runs again on every recreation (rotation, theme change); only the
    // first call in a process may look at the previous run's exit.
    private var started = false

    /** Call once at startup after the settings are readable; returns whether this run is in safe mode. */
    fun start(context: Context, enabled: Boolean = true): Boolean {
        if (started) return active
        started = true
        val prefs = prefs(context)
        val unfinished = prefs.getBoolean(OPEN, false)
        val crashed = unfinished && (prefs.getBoolean(CRASHED, false) || lastExitWasCrash(context))
        val streak = if (crashed) prefs.getInt(STREAK, 0) + 1 else 0
        prefs.edit().putBoolean(OPEN, true).putBoolean(CRASHED, false).putInt(STREAK, streak).apply()
        // Below Android 11 there are no exit reasons, so an uncaught exception
        // marks the crash itself before the process dies.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // commit(), not apply(): the process may die before an async write lands.
            prefs.edit().putBoolean(CRASHED, true).commit()
            previous?.uncaughtException(thread, error)
        }
        active = enabled && streak >= 2
        offered = active
        return active
    }

    /** True when Android says the previous run of this process ended in a crash.
     *  A user exit, a swipe away or a system kill is not a crash. */
    private fun lastExitWasCrash(context: Context): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 30) return false
        return runCatching {
            val manager = context.getSystemService(ActivityManager::class.java) ?: return@runCatching false
            val info = manager.getHistoricalProcessExitReasons(context.packageName, 0, 4).firstOrNull {
                it.pid != android.os.Process.myPid() && it.processName == context.packageName
            } ?: return@runCatching false
            info.reason == android.app.ApplicationExitInfo.REASON_CRASH ||
                info.reason == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE ||
                info.reason == android.app.ApplicationExitInfo.REASON_ANR
        }.getOrDefault(false)
    }

    /** The app is closing normally, so the next start is not a crash. */
    fun cleanExit(context: Context) {
        prefs(context).edit().putBoolean(OPEN, false).putBoolean(CRASHED, false).putInt(STREAK, 0).apply()
    }

    /** Continues this session with safe mode off and forgets the streak, so the
     *  choice to exit is not offered again until a new crash. */
    fun dismiss(context: Context) {
        prefs(context).edit().putBoolean(CRASHED, false).putInt(STREAK, 0).apply()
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
