package com.muratkirazkaya.meiro.applog

import android.content.Context
import android.os.Build
import java.io.File

/** The app's log: every line goes to logcat, as `android.util.Log` sends it, and to the log file ([AppLogger]) once there is one. */
object Log {
    @Volatile private var logger: AppLogger? = null

    fun i(tag: String, message: String) { android.util.Log.i(tag, message); logger?.log('I', tag, message) }

    /** Opens the file log in the app's own files and records crashes from here on; once per process, first thing. */
    @Synchronized
    fun start(context: Context, version: String) {
        if (logger != null) return
        val header = "---- Meiro $version, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}), ${java.time.ZoneId.systemDefault()} ----"
        logger = AppLogger(LogFile(File(context.filesDir, DIR)) { header }).also { it.recordCrashes() }
    }

    /** The log's text, the oldest line first; null when it cannot be read. Not on the main thread. */
    fun readAll(): ByteArray? = logger?.readAll()

    /** The folder in the app's files; the backup rules (res/xml) name it too. */
    const val DIR = "logs"
}
