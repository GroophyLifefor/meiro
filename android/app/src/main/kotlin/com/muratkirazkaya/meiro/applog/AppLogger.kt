package com.muratkirazkaya.meiro.applog

import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Writes log lines to [file] on a thread of its own: a caller only puts its line in a queue, so playback and the UI never
 * wait for the disk. With the queue full (the disk stands still) new lines are dropped and counted, never waited for.
 */
class AppLogger(private val file: LogFile, private val zone: ZoneId = ZoneId.systemDefault(), queueSize: Int = 8192) {
    private class Entry(val at: Long, val level: Char, val tag: String, val text: String, val done: CountDownLatch? = null)

    private val queue = LinkedBlockingQueue<Entry>(queueSize)
    private val dropped = AtomicInteger()
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(zone)

    init {
        Thread({
            file.start()
            while (true) try { write(queue.take()) } catch (_: InterruptedException) { return@Thread } catch (_: Throwable) {}
        }, "meiro-log").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    fun log(level: Char, tag: String, text: String) {
        if (!queue.offer(Entry(System.currentTimeMillis(), level, tag, text))) dropped.incrementAndGet()
    }

    private fun write(e: Entry, sync: Boolean = false) {
        if (e.done != null) { e.done.countDown(); return }
        val lost = dropped.getAndSet(0)
        if (lost > 0) file.append("${stamp.format(Instant.ofEpochMilli(e.at))} W applog: $lost lines were dropped")
        file.append("${stamp.format(Instant.ofEpochMilli(e.at))} ${e.level} ${e.tag}: ${e.text}", sync)
    }

    /** Waits until what was logged before is in the file, [ms] at most. */
    fun flush(ms: Long = 2_000): Boolean {
        val done = CountDownLatch(1)
        // With the queue full it waits for a place too: giving up at once would leave the newest lines out of what is read.
        return queue.offer(Entry(0, 'I', "", "", done), ms, TimeUnit.MILLISECONDS) && done.await(ms, TimeUnit.MILLISECONDS)
    }

    /** The whole log as text, the oldest line first (waits for the disk: not on the main thread); null when there is none. */
    fun readAll(): ByteArray? { flush(); return file.readAll() }

    /** An uncaught exception: what still waits and then its stack are written before this returns, as the process ends after it. */
    fun crash(thread: Thread, e: Throwable) {
        val waiting = ArrayList<Entry>().also { queue.drainTo(it) }
        for (w in waiting) write(w)
        write(Entry(System.currentTimeMillis(), 'E', "crash", "uncaught exception in ${thread.name}\n" + StringWriter().also { e.printStackTrace(PrintWriter(it)) }), sync = true)
    }

    /** Writes every uncaught exception before the handler that was there (Android's, which ends the app) gets it. */
    fun recordCrashes() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { crash(t, e) } catch (_: Throwable) {}
            before?.uncaughtException(t, e)
        }
    }
}
