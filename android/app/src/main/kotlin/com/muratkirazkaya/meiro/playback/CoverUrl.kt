package com.muratkirazkaya.meiro.playback

/**
 * Cover URLs at the size the full player and the lock screen need. A row's cover is a small thumbnail (60 to 226 px);
 * stretched over the player's 300 dp square it is blurry. The providers serve the same picture larger when the size
 * in the URL is changed, so the player asks for that and rows keep the small one.
 */
object CoverUrl {
    const val PLAYER_PX = 1080

    private val googleSize = Regex("=w\\d+-h\\d+")
    private val googleSquare = Regex("=s\\d+(?=-|$)")
    private val ytimgName = Regex("/(default|mqdefault|sddefault|hqdefault|[0-9])(\\.jpg|\\.webp)")
    private val scSize = Regex("-(large|t\\d+x\\d+|crop|badge|small|tiny|original)(\\.(jpg|png))")

    /** [url] with its size raised for the full player; an address of no known provider is returned unchanged. */
    fun hiRes(url: String): String {
        if (url.isBlank()) return url
        val host = url.substringAfter("://", "").substringBefore('/').lowercase()
        return when {
            host.endsWith("googleusercontent.com") || host.endsWith("ggpht.com") -> {
                val base = url.substringBefore('?')
                val rest = url.substring(base.length)
                val sized = when {
                    googleSize.containsMatchIn(base) -> googleSize.replace(base, "=w$PLAYER_PX-h$PLAYER_PX")
                    googleSquare.containsMatchIn(base) -> googleSquare.replace(base, "=s$PLAYER_PX")
                    else -> base
                }
                sized + rest
            }
            // hqdefault (480x360) exists for every video; maxresdefault answers 404 for older ones.
            host.endsWith("ytimg.com") -> url.replace(ytimgName) { "/hqdefault${it.groupValues[2]}" }
            host.endsWith("sndcdn.com") -> url.replace(scSize) { "-t500x500${it.groupValues[2]}" }
            else -> url
        }
    }
}
