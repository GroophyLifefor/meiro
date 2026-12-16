package com.muratkirazkaya.meiro.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import com.muratkirazkaya.meiro.data.Library
import com.muratkirazkaya.meiro.playback.QItem
import com.muratkirazkaya.meiro.playback.QueueJson
import org.json.JSONObject

/**
 * The open menu sheets as text, so they come back after the activity is recreated or the process was killed: the track
 * menu, the add-to sheet and the new-list sheet behind it, the list menu of a Meiro list, the rename and delete
 * questions, and the link sheet. The order sheet is not kept (it holds a function; the page's own order is).
 */
object MenuSaver {
    fun encode(m: MenuState): String? {
        if (!m.open && m.newName.isEmpty()) return null
        return JSONObject().apply {
            m.track?.let { put("track", target(it)) }
            m.addTo?.let { put("addTo", target(it)) }
            m.newFor?.let { put("newFor", target(it)) }
            put("newName", m.newName)
            m.list?.takeIf { it.listId != null && it.load == null }?.let { put("list", it.listId) }
            m.rename?.let { put("rename", JSONObject().put("id", it.id).put("name", it.typed).put("original", it.original)) }
            m.delete?.let { put("delete", JSONObject().put("id", it.first).put("name", it.second)) }
            m.link?.let { l -> put("link", JSONObject().apply { l.song?.let { put("song", QueueJson.item(it)) }; l.artist?.let { put("artist", it) } }) }
        }.toString()
    }

    /** Fills [m] from [text]; [library] finds a Meiro list by its id (a list that is gone opens no menu). */
    fun restore(m: MenuState, text: String, library: (String) -> Library?) {
        val o = try { JSONObject(text) } catch (_: Exception) { return }
        m.track = o.optJSONObject("track")?.let(::target)
        m.addTo = o.optJSONObject("addTo")?.let(::target)
        m.newFor = o.optJSONObject("newFor")?.let(::target)
        m.newName = o.optString("newName", "")
        m.list = o.optString("list", "").takeIf { it.isNotEmpty() }?.let { id -> library(id)?.let { ListMenuTarget.own(it) } }
        m.rename = o.optJSONObject("rename")?.let { Rename(it.optString("id"), it.optString("original", it.optString("name")), it.optString("name")) }
        m.delete = o.optJSONObject("delete")?.let { it.optString("id") to it.optString("name") }
        m.link = o.optJSONObject("link")?.let { l ->
            LinkTarget(l.optJSONObject("song")?.let { QueueJson.decodeItem(it) }, l.optString("artist", "").takeIf { it.isNotEmpty() })
        }?.takeIf { it.song != null || it.artist != null }
    }

    private fun target(t: MenuTarget) = JSONObject().put("item", QueueJson.item(t.item)).put("listId", t.listId ?: JSONObject.NULL)
        .put("albumArt", t.albumArt).put("queueIndex", t.queueIndex)

    private fun target(o: JSONObject): MenuTarget? {
        val item: QItem = o.optJSONObject("item")?.let { QueueJson.decodeItem(it) } ?: return null
        return MenuTarget(item, o.optString("listId", "").takeIf { it.isNotEmpty() && !o.isNull("listId") }, o.optString("albumArt", ""), o.optInt("queueIndex", -1))
    }

    /** The shell's menu state, saved with the activity's state; [library] finds a Meiro list by its id. */
    @Composable
    fun remember(library: (String) -> Library?): MenuState = rememberSaveable(
        saver = Saver<MenuState, String>(save = { encode(it) }, restore = { text -> MenuState().also { restore(it, text, library) } }),
    ) { MenuState() }
}
