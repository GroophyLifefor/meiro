package com.muratkirazkaya.meiro.youtube

import org.json.JSONObject

/** Reads `playerConfig.audioConfig.loudnessDb` (or `streamingData`-side `loudnessDb`) out of a player answer. */
object YtmLoudness {
    fun parse(body: String): Float? = try {
        val root = JSONObject(body)
        val audio = root.optJSONObject("playerConfig")?.optJSONObject("audioConfig")
        when {
            audio != null && audio.has("loudnessDb") -> audio.getDouble("loudnessDb").toFloat()
            else -> null
        }
    } catch (e: Exception) { null }
}
