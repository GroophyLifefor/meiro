package com.muratkirazkaya.meiro.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.Serializable

/** The server's word on the phone app's versions (`GET /api/v1/app-version`): "" is none. */
@Serializable
data class AppVersions(val soft: String = "", val hard: String = "")

/** What the installed version may do: [Hard] blocks the app, [Soft] only says there is a newer one. */
enum class UpdateNeed { None, Soft, Hard }

/** Versions as the server writes them, `x.y.z`, compared as numbers part by part. */
object Versions {
    private fun parts(v: String): List<Long>? =
        v.trim().split('.').map { p -> p.takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }?.toLongOrNull() ?: return null }.takeIf { it.size == 3 }

    /** Whether [installed] is older than [wanted]. A version that cannot be read, on either side, is never older. */
    fun older(installed: String, wanted: String): Boolean {
        val a = parts(installed) ?: return false
        val b = parts(wanted) ?: return false
        for (i in a.indices) if (a[i] != b[i]) return a[i] < b[i]
        return false
    }

    fun need(installed: String, v: AppVersions): UpdateNeed = when {
        older(installed, v.hard) -> UpdateNeed.Hard
        older(installed, v.soft) -> UpdateNeed.Soft
        else -> UpdateNeed.None
    }
}

/**
 * Asks the server at each start whether this version is too old, with or without an account. The last answer is kept
 * ([load], [save]), so a version the server blocked stays blocked when the next start has no network; an app updated
 * meanwhile is not, as the kept answer is weighed against the version installed now. Nothing else ever blocks: no
 * answer, an error and an unreadable version leave [need] as the last answer has it. The notice of a newer version
 * can be closed for the day ([dismiss]).
 */
class UpdateCheck(
    private val installed: String,
    private val ask: suspend () -> AppVersions,
    private val load: () -> AppVersions?,
    private val save: (AppVersions) -> Unit,
    /** The day the notice was closed on, kept over a restart; [saveClosedOn] writes it. */
    private val closedOn: () -> String,
    private val saveClosedOn: (String) -> Unit,
    /** The local date, YYYY-MM-DD. */
    private val today: () -> String,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val log: (String) -> Unit = {},
) {
    private val _need = MutableStateFlow(if (load()?.let { Versions.need(installed, it) } == UpdateNeed.Hard) UpdateNeed.Hard else UpdateNeed.None)

    /** What to show now; [UpdateNeed.Soft] only on a day the notice was not closed. */
    val need: StateFlow<UpdateNeed> = _need
    private val mu = Mutex()
    private var answeredAt = 0L

    /** Asks, unless an answer came within [EVERY_MS]. */
    suspend fun refresh() {
        if (!mu.tryLock()) return
        try {
            if (answeredAt != 0L && nowMs() - answeredAt < EVERY_MS) return
            val v = ask()
            answeredAt = nowMs()
            save(v)
            val n = Versions.need(installed, v)
            log("update: installed $installed, soft \"${v.soft}\", hard \"${v.hard}\": $n")
            _need.value = if (n == UpdateNeed.Soft && closedOn() == today()) UpdateNeed.None else n
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // An older server (404), no network, an answer that cannot be read: nobody is locked out.
            log("update: no answer ($e)")
        } finally {
            mu.unlock()
        }
    }

    /** The notice was closed: it comes back the next day. */
    fun dismiss() {
        if (_need.value != UpdateNeed.Soft) return
        saveClosedOn(today())
        _need.value = UpdateNeed.None
    }

    companion object {
        /** An app that stays alive for days asks again when it comes to the front, at most this often. */
        const val EVERY_MS = 60 * 60_000L
    }
}
