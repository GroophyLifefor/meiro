package com.muratkirazkaya.meiro.applog

import java.io.File
import java.io.FileOutputStream

/**
 * A log file that starts over when it reaches its size cap and keeps a few older ones ([NAME].1 the newest of them), as
 * the desktop's `applog.File` does. Every line has its secrets taken out first ([Redact]), and each file starts with
 * [header]. Safe to use from several threads. It never fails: a log that cannot be written must not take the app with it.
 */
class LogFile(
    private val dir: File,
    private val maxBytes: Long = MAX_BYTES,
    private val keep: Int = KEEP,
    private val header: () -> String,
) {
    private var out: FileOutputStream? = null
    private var size = 0L

    private fun file(i: Int = 0) = File(dir, if (i == 0) NAME else "$NAME.$i")

    /** Appends one entry (it may hold several lines, as a stack does); [sync] waits until it is on the disk. */
    @Synchronized
    fun append(entry: String, sync: Boolean = false) {
        try {
            val bytes = (Redact.line(entry.take(MAX_ENTRY)) + "\n").toByteArray()
            if (out == null) open()
            if (size > 0 && size + bytes.size > maxBytes) { roll(); open() }
            val o = out ?: return
            o.write(bytes)
            size += bytes.size
            if (sync) o.fd.sync()
        } catch (e: Exception) {
            // The next line tries to open the file again (the disk was full, the folder was taken away).
            close()
        }
    }

    private fun open() {
        dir.mkdirs()
        val f = file()
        size = f.length()
        out = FileOutputStream(f, true)
        if (size == 0L) writeHeader()
    }

    private fun writeHeader() {
        val bytes = (Redact.line(header()) + "\n").toByteArray()
        out?.write(bytes)
        size += bytes.size
    }

    /** The app started: its header goes in, also when the file goes on from the last run. */
    @Synchronized
    fun start() {
        try {
            val goesOn = file().length() > 0
            if (out == null) open()
            if (goesOn) writeHeader()
        } catch (e: Exception) { close() }
    }

    private fun roll() {
        close()
        file(keep).delete()
        for (i in keep - 1 downTo 0) file(i).renameTo(file(i + 1))
        // A file that could not be moved is emptied: the log never grows past its cap.
        if (file().length() > 0) file().delete()
    }

    private fun close() {
        try { out?.close() } catch (_: Exception) {}
        out = null; size = 0
    }

    /** All the files joined, the oldest first; null when there is nothing to read. */
    @Synchronized
    fun readAll(): ByteArray? {
        val all = java.io.ByteArrayOutputStream()
        for (i in keep downTo 0) try { file(i).takeIf { it.isFile }?.inputStream()?.use { it.copyTo(all) } } catch (_: Exception) {}
        return all.toByteArray().takeIf { it.isNotEmpty() }
    }

    companion object {
        const val NAME = "meiro.log"
        const val MAX_BYTES = 1L shl 20
        const val KEEP = 3
        /** One entry's longest: a page of HTML in an error message does not fill the file. */
        const val MAX_ENTRY = 32_000
    }
}
