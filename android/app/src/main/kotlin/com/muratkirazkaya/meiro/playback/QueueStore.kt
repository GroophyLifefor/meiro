package com.muratkirazkaya.meiro.playback

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * What survives the process: the queue as the engine holds it, the place and position of the track playing, and the
 * shuffle and repeat modes. Read back on a cold start, the last track shows in the mini player, paused.
 */
data class QueueSnapshot(
    val items: List<QItem>,
    val index: Int,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeat: RepeatMode,
    val context: QueueContext,
    val recStart: Int = -1,
    val generated: Set<String> = emptySet(),
    val suggested: Set<String> = emptySet(),
    val playNext: String = "",
    /** The order the queue had before shuffle arranged it, so shuffle off still puts it back. */
    val kept: List<QItem> = emptyList(),
    /** The tracks that came in another way than with the list ([Queue.joined]). */
    val joined: Map<String, String> = emptyMap(),
)

interface QueueStore {
    fun load(): QueueSnapshot?
    fun save(snapshot: QueueSnapshot)
}

/** [QueueSnapshot] as JSON. Unknown or missing fields fall back to defaults, so a file of an older build still reads. */
object QueueJson {
    private const val VERSION = 1

    fun encode(s: QueueSnapshot): String = JSONObject().apply {
        put("v", VERSION)
        put("items", JSONArray(s.items.map { item(it) }))
        put("index", s.index)
        put("positionMs", s.positionMs)
        put("shuffle", s.shuffle)
        put("repeat", s.repeat.name)
        put("source", s.context.name)
        put("ctx", JSONObject().put("kind", s.context.kind.name).put("id", s.context.id).put("name", s.context.name))
        put("recStart", s.recStart)
        put("generated", JSONArray(s.generated.toList()))
        put("suggested", JSONArray(s.suggested.toList()))
        put("playNext", s.playNext)
        put("kept", JSONArray(s.kept.map { item(it) }))
        put("joined", JSONObject(s.joined))
    }.toString()

    fun decode(text: String): QueueSnapshot? = try {
        val o = JSONObject(text)
        val items = items(o.optJSONArray("items"))
        if (items.isEmpty()) null
        else QueueSnapshot(
            items = items,
            index = o.optInt("index", 0).coerceIn(0, items.size - 1),
            positionMs = o.optLong("positionMs", 0).coerceAtLeast(0),
            shuffle = o.optBoolean("shuffle", false),
            repeat = RepeatMode.entries.firstOrNull { it.name == o.optString("repeat") } ?: RepeatMode.Off,
            context = context(o),
            recStart = o.optInt("recStart", -1).let { if (it in 0 until items.size) it else -1 },
            generated = strings(o.optJSONArray("generated")),
            suggested = strings(o.optJSONArray("suggested")),
            playNext = o.optString("playNext", ""),
            kept = items(o.optJSONArray("kept")),
            joined = o.optJSONObject("joined")?.let { j -> j.keys().asSequence().associateWith { j.optString(it) } }.orEmpty(),
        )
    } catch (e: Exception) { null }

    /** The "ctx" object, else (a file of an earlier build) the plain name it had, as a context that opens nothing. */
    private fun context(o: JSONObject): QueueContext {
        val c = o.optJSONObject("ctx")
        if (c == null) return QueueContext(name = o.optString("source", ""))
        return QueueContext(
            ContextKind.entries.firstOrNull { it.name == c.optString("kind") } ?: ContextKind.None,
            c.optString("id", ""), c.optString("name", o.optString("source", "")),
        )
    }

    fun item(i: QItem) = JSONObject().apply {
        put("source", i.source); put("key", i.key); put("title", i.title); put("artist", i.artist)
        put("duration", i.duration); put("thumbnail", i.thumbnail); put("kind", i.kind.name)
        put("sources", JSONArray(i.sources))
        put("refs", JSONObject().also { r -> i.refs.forEach { (k, v) -> r.put(k, v) } })
        put("why", i.why); put("album", i.album); put("albumId", i.albumId); put("artistId", i.artistId)
    }

    /** One track as [item] wrote it; null when it names no key. */
    fun decodeItem(o: JSONObject): QItem? {
        val key = o.optString("key", "")
        if (key.isEmpty()) return null
        val refs = o.optJSONObject("refs")
        return QItem(
            source = o.optString("source", ""), key = key, title = o.optString("title", ""), artist = o.optString("artist", ""),
            duration = o.optString("duration", ""), thumbnail = o.optString("thumbnail", ""),
            kind = Kind.entries.firstOrNull { it.name == o.optString("kind") } ?: Kind.Track,
            sources = strings(o.optJSONArray("sources")).toList(),
            refs = refs?.keys()?.asSequence()?.associateWith { refs.optString(it, "") }.orEmpty(),
            why = o.optString("why", ""), album = o.optString("album", ""),
            albumId = o.optString("albumId", ""), artistId = o.optString("artistId", ""),
        )
    }

    private fun items(a: JSONArray?): List<QItem> {
        if (a == null) return emptyList()
        val out = ArrayList<QItem>(a.length())
        for (n in 0 until a.length()) a.optJSONObject(n)?.let { decodeItem(it) }?.let { out += it }
        return out
    }

    private fun strings(a: JSONArray?): Set<String> {
        if (a == null) return emptySet()
        val out = LinkedHashSet<String>()
        for (n in 0 until a.length()) a.optString(n, "").takeIf { it.isNotEmpty() }?.let { out += it }
        return out
    }
}

/** The queue in one file, written whole to a temporary file and renamed over the old one so a kill cannot leave half of it. */
class FileQueueStore(private val file: File) : QueueStore {
    override fun load(): QueueSnapshot? = try { if (file.isFile) QueueJson.decode(file.readText()) else null } catch (e: Exception) { null }

    @Synchronized
    override fun save(snapshot: QueueSnapshot) {
        try {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(QueueJson.encode(snapshot))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        } catch (e: Exception) { /* the queue is a convenience: a failed write loses nothing the user chose */ }
    }

    fun exists(): Boolean = file.isFile
}
