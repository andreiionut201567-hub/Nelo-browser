package com.nelo.browser

import android.app.Application
import android.os.Build
import android.util.Log
import java.io.File

/** Salvează local (doar pe telefon) ultima eroare, ca să poată fi afișată la următoarea pornire. */
class NeloApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try { Prefs(this).applyTheme() } catch (_: Throwable) {}
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val header = "Nelo ${BuildInfo.version(this)} | Android ${Build.VERSION.SDK_INT} | ${Build.MODEL}\n\n"
                File(filesDir, CRASH_FILE).writeText((header + Log.getStackTraceString(error)).take(8000))
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }

    companion object {
        const val CRASH_FILE = "last_crash.txt"
    }
}

object BuildInfo {
    fun version(app: Application): String = try {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "?"
    } catch (_: Exception) {
        "?"
    }
}
