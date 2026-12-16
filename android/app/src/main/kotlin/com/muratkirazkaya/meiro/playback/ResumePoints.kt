package com.muratkirazkaya.meiro.playback

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Where a track was left: its place in the track and the list it was playing from. */
data class ResumePoint(val key: String, val positionMs: Long, val durationMs: Long, val context: QueueContext, val at: Long)

/**
 * The places the last tracks were left at (Home's "Kaldığın yerden" picks a track up where it stopped): kept for the last
 * [MAX] tracks, in memory and in one JSON file. The player's engine writes it as a track is paused or left; the screens
 * read it. A track left at its very start or its very end has no place worth keeping and is forgotten.
 */
class ResumePoints private constructor(private val file: File?) {
    private val points = object : LinkedHashMap<String, ResumePoint>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ResumePoint>?) = size > MAX
    }

    init { file?.let { f -> load(f) } }

    /** The place the track [key] was left at, or null. */
    @Synchronized fun get(key: String): ResumePoint? = points[key]

    /** Notes where [key] was left: kept when [worthy], else forgotten. */
    @Synchronized fun leave(key: String, positionMs: Long, durationMs: Long, context: QueueContext, now: Long = System.currentTimeMillis()) {
        if (key.isEmpty()) return
        val had = points[key]
        if (!worthy(positionMs, durationMs)) { if (points.remove(key) != null) save(); return }
        if (had != null && had.positionMs == positionMs && had.context == context) return
        points[key] = ResumePoint(key, positionMs, durationMs, context, now)
        save()
    }

    @Synchronized fun forget(key: String) { if (points.remove(key) != null) save() }

    private fun save() {
        val f = file ?: return
        try {
            val a = JSONArray()
            for (p in points.values) a.put(JSONObject().put("key", p.key).put("pos", p.positionMs).put("dur", p.durationMs).put("at", p.at)
                .put("ctx", JSONObject().put("kind", p.context.kind.name).put("id", p.context.id).put("name", p.context.name)))
            val tmp = File(f.path + ".tmp")
            tmp.writeText(JSONObject().put("v", 1).put("points", a).toString())
            tmp.renameTo(f)
        } catch (_: Exception) { }
    }

    private fun load(f: File) {
        try {
            if (!f.isFile) return
            val a = JSONObject(f.readText()).optJSONArray("points") ?: return
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val c = o.optJSONObject("ctx")
                val ctx = if (c == null) QueueContext.NONE else QueueContext(
                    ContextKind.entries.firstOrNull { it.name == c.optString("kind") } ?: ContextKind.None, c.optString("id", ""), c.optString("name", ""),
                )
                val key = o.optString("key", "").ifEmpty { continue }
                points[key] = ResumePoint(key, o.optLong("pos", 0), o.optLong("dur", 0), ctx, o.optLong("at", 0))
            }
        } catch (_: Exception) { }
    }

    companion object {
        const val MAX = 24
        /** A track left within its first few seconds or its last ten is played from its start next time. */
        const val MIN_MS = 5_000L
        const val TAIL_MS = 10_000L

        fun worthy(positionMs: Long, durationMs: Long) = positionMs >= MIN_MS && (durationMs <= 0 || positionMs <= durationMs - TAIL_MS)

        private val open = HashMap<String, ResumePoints>()

        /** The one store of [file] in this process (the player service writes it, the screens read it). */
        @Synchronized fun of(file: File): ResumePoints = open.getOrPut(file.path) { ResumePoints(file) }

        /** A store that keeps nothing on disk (tests). */
        fun inMemory() = ResumePoints(null)

        fun file(context: android.content.Context) = File(context.filesDir, "resume-points.json")
    }
}
