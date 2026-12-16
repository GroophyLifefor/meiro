package com.muratkirazkaya.meiro.ui

import com.muratkirazkaya.meiro.playback.QItem
import com.muratkirazkaya.meiro.playback.QueueContext
import com.muratkirazkaya.meiro.playback.ResumePoint
import com.muratkirazkaya.meiro.playback.ResumePoints

/** What Home's "Kaldığın yerden" plays for a row: which queue, which track of it, the context to say, and the place to start at. */
class ResumePlan(val items: List<QItem>, val index: Int, val context: QueueContext, val startAtMs: Long)

object ResumeMapping {
    /** The key a track is kept under in [ResumePoints]. */
    fun key(item: QItem) = "${item.provider()}:${item.queueKey()}"

    /**
     * A row picks its track up where it was left ([point], when it is worth it) and, when the list it was playing from is known
     * and still holds it ([listItems] gives the list's tracks for a context, null when it cannot), plays within that list;
     * else the track plays alone, from the same place.
     */
    fun plan(item: QItem, point: ResumePoint?, listItems: (QueueContext) -> List<QItem>?): ResumePlan {
        val start = point?.positionMs?.takeIf { ResumePoints.worthy(it, item.durationMs()) } ?: 0L
        val ctx = point?.context
        if (ctx != null && ctx.opensPage) {
            val list = listItems(ctx)
            val at = list?.indexOfFirst { it.queueKey() == item.queueKey() && it.provider() == item.provider() } ?: -1
            if (list != null && at >= 0) return ResumePlan(list, at, ctx, start)
        }
        return ResumePlan(listOf(item), 0, QueueContext.home(), start)
    }
}
