package com.muratkirazkaya.meiro.sync

import com.muratkirazkaya.meiro.data.Rfc3339Nano
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A refusal the server sent back, with its status (`APIError`). Never branch on [message]: it is Turkish. */
class ApiException(
    val status: Int, val serverMessage: String,
    /** The answer's `Retry-After` in seconds, null without one. */
    val retryAfterSeconds: Long? = null,
) :
    Exception(if (serverMessage.isEmpty()) "sunucu $status döndü" else "sunucu $status: $serverMessage")

/** One feedback as it is sent: [images] in the order shown, [logs] the gzipped log or null when it could not be read. */
class FeedbackPost(
    val id: String, val text: String, val appVersion: String, val device: String, val os: String,
    val images: List<java.io.File>, val logs: ByteArray?,
)

/**
 * Whether an error may pass on a later try (`Retryable`): a network failure (anything that is not an
 * [ApiException]), or a server that is temporarily unwell (5xx). Cancellation is not retryable.
 */
fun isRetryable(e: Throwable?): Boolean {
    if (e == null) return false
    if (e is ApiException) return e.status >= 500
    return true
}

/** MeiroClient talks to a Meiro server over HTTP (internal/sync/sync.go `Client`). */
class MeiroClient(
    baseUrl: String,
    /** The bearer token of the signed-in account, empty before one. */
    var token: String = "",
    private val http: OkHttpClient = defaultHttp(),
) {
    val baseUrl: String = baseUrl.trimEnd('/')

    private fun url(path: String) = baseUrl + path

    private fun builder(path: String): Request.Builder {
        val b = Request.Builder().url(url(path))
        if (token.isNotEmpty()) b.header("Authorization", "Bearer $token")
        return b
    }

    // Off the caller's thread: the body may still be on its way when the headers are in, and Android refuses that read
    // on the main thread.
    private suspend fun <T> execute(req: Request, ser: KSerializer<T>?): T? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        http.newCall(req).await().use {
            val body = it.body.string()
            if (it.code != 200 && it.code != 204) throw apiError(it.code, body)
            if (ser == null) null else SyncJson.decodeFromString(ser, body)
        }
    }

    private suspend fun <B, T> post(path: String, bser: KSerializer<B>, body: B, out: KSerializer<T>?): T? {
        val data = SyncJson.encodeToString(bser, body)
        return execute(builder(path).post(data.toRequestBody(JSON)).build(), out)
    }

    private suspend fun <T> get(path: String, out: KSerializer<T>): T = execute(builder(path).get().build(), out)!!

    private suspend fun <T> delete(path: String, out: KSerializer<T>): T = execute(builder(path).delete().build(), out)!!

    @Serializable private data class LoginReq(val email: String, val password: String)
    @Serializable private data class LoginResp(val token: String = "")
    @Serializable private data class EventsReq(val events: List<Event>)
    @Serializable private data class EventsResp(val accepted: List<String> = emptyList(), val duplicates: List<String> = emptyList())
    @Serializable private data class LibrariesReq(val libraries: List<Library>)
    @Serializable private data class AcceptedResp(val accepted: List<String> = emptyList())
    @Serializable private data class DownloadsReq(val downloads: List<Download>)
    @Serializable private data class ClearResp(
        @kotlinx.serialization.SerialName("cleared_at")
        @Serializable(with = InstantSerializer::class) val clearedAt: Instant = Rfc3339Nano.ZERO,
    )

    /** Exchanges an email and password for a session token. There is no registration route on the server. */
    suspend fun login(email: String, password: String): String =
        post("/api/v1/auth/login", LoginReq.serializer(), LoginReq(email, password), LoginResp.serializer())!!.token

    /** Which versions of the phone app the server asks for (`GET /app-version`); needs no account. */
    suspend fun appVersions(): AppVersions = get("/api/v1/app-version?platform=android", AppVersions.serializer())

    /** Sends plays; returns which the server took and which it had already. */
    suspend fun pushEvents(events: List<Event>): Pair<List<String>, List<String>> {
        val r = post("/api/v1/sync/events", EventsReq.serializer(), EventsReq(events), EventsResp.serializer())!!
        return r.accepted to r.duplicates
    }

    @Serializable private data class SignalsReq(val signals: List<ListenerSignal>)

    /** Sends what the listener did besides playing; returns the ids the server took or had already. */
    suspend fun pushSignals(signals: List<ListenerSignal>): List<String> {
        val r = post("/api/v1/sync/signals", SignalsReq.serializer(), SignalsReq(signals), EventsResp.serializer())!!
        return r.accepted + r.duplicates
    }

    @Serializable private data class LeaseReq(val provider: String, val device: String, val force: Boolean = false)
    @Serializable private data class SeenReq(val seen: List<String>, val count: Int)
    @Serializable private data class ProviderReq(val provider: String)

    /** Asks for this device's turn to bring the YouTube Music lists over; [force] right after signing in to it. */
    suspend fun leaseImport(device: String, force: Boolean): ImportLease =
        post("/api/v1/imports/lease", LeaseReq.serializer(), LeaseReq("ytm", device, force), ImportLease.serializer())!!

    /** Tells the server which songs of a playlist were brought over: they join the ones it has. */
    suspend fun putImport(providerId: String, seen: List<String>, count: Int) {
        val path = "/api/v1/imports/ytm/" + java.net.URLEncoder.encode(providerId, "UTF-8").replace("+", "%20")
        val data = SyncJson.encodeToString(SeenReq.serializer(), SeenReq(seen, count))
        execute<String>(builder(path).put(data.toRequestBody(JSON)).build(), null)
    }

    /** Ends this device's turn, and the day's import with it. */
    suspend fun finishImport() { post<ProviderReq, String>("/api/v1/imports/done", ProviderReq.serializer(), ProviderReq("ytm"), null) }

    /** What the account asked never to be recommended, after all its signals. */
    suspend fun fetchDislikes(): DislikesState = get("/api/v1/dislikes", DislikesState.serializer())

    suspend fun pushLibraries(libraries: List<Library>): List<String> =
        post("/api/v1/sync/libraries", LibrariesReq.serializer(), LibrariesReq(libraries), AcceptedResp.serializer())!!.accepted

    suspend fun pushLibraryItems(payload: LibraryItems): List<String> =
        post("/api/v1/sync/library_items", LibraryItems.serializer(), payload, AcceptedResp.serializer())!!.accepted

    suspend fun pushDownloads(downloads: List<Download>): List<String> =
        post("/api/v1/sync/downloads", DownloadsReq.serializer(), DownloadsReq(downloads), AcceptedResp.serializer())!!.accepted

    suspend fun pushLinks(links: Links) {
        post<Links, Unit>("/api/v1/sync/links", Links.serializer(), links, null)
    }

    suspend fun fetchLinks(): Links = get("/api/v1/links", Links.serializer())

    /** One answer of what changed after [since], tombstones included. A limit outside 1..1000 asks for 1000. */
    suspend fun fetchChanges(since: Long, limit: Int): Changes {
        val l = if (limit < 1 || limit > MAX_CHANGES) MAX_CHANGES else limit
        return get("/api/v1/sync/changes?since=$since&limit=$l", Changes.serializer())
    }

    /**
     * Everything that changed after [since], asking again from where each answer left off while the server says
     * there is more. A server that says there is more but does not move on is an error, never a loop.
     */
    suspend fun fetchAllChanges(since: Long): Changes {
        var next = since
        val libs = mutableListOf<ChangedLibrary>()
        val items = mutableListOf<ChangedItem>()
        while (true) {
            val page = fetchChanges(next, MAX_CHANGES)
            libs += page.libraries
            items += page.items
            if (!page.more) return Changes(libs, items, maxOf(next, page.next), false)
            if (page.next <= next) throw IOException("sync: the server has more changes but did not move on")
            next = page.next
        }
    }

    suspend fun fetchEvents(since: Long, limit: Int): Plays {
        val l = if (limit < 1 || limit > MAX_PLAYS) MAX_PLAYS else limit
        return get("/api/v1/events?since=$since&limit=$l", Plays.serializer())
    }

    suspend fun fetchAllEvents(since: Long): Plays {
        var next = since
        val events = mutableListOf<PlayedEvent>()
        var cleared: Instant? = null
        while (true) {
            val page = fetchEvents(next, MAX_PLAYS)
            events += page.events
            cleared = page.clearedAt // the last answer is the newest word on when the history was cleared
            if (!page.more) return Plays(events, maxOf(next, page.next), false, cleared)
            if (page.next <= next) throw IOException("sync: the server has more plays but did not move on")
            next = page.next
        }
    }

    /** Asks the server to forget every play of the account; returns the time it forgot them at. */
    suspend fun clearEvents(): Instant = delete("/api/v1/events", ClearResp.serializer()).clearedAt

    /**
     * The account's listening summary for one month (`period=month`, [anchor] "2026-10") or one year (`period=year`,
     * [anchor] "2026"), counted plays only, from every device (`GET /api/v1/stats/summary`, the dashboard's numbers).
     */
    suspend fun statsSummary(period: String, anchor: String): StatsSummary =
        get("/api/v1/stats/summary?period=$period&anchor=$anchor", StatsSummary.serializer())

    // ---- the server's Daily Mixes (internal/sync/mixes.go) ---------------------------------------------------

    /**
     * The mixes of [day], the phone's local date as YYYY-MM-DD, in the time zone [tz], an IANA name (`FetchMixes`). The
     * first ask of a day starts making them; with [tz] the server makes its other lists too (the Daylist, Haftalık Keşif,
     * Yeni Çıkanlar Radarı) once the Daily Mixes are ready, and says where each stands in [Mixes.lists].
     */
    suspend fun fetchMixes(day: String, tz: String = ""): Mixes =
        get("/api/v1/mixes?day=$day" + if (tz.isNotEmpty()) "&tz=" + enc(tz) else "", Mixes.serializer())

    /**
     * Leases up to [limit] of the tasks that wait, of the kinds this phone can fetch (`LeaseMixTasks`); none is an empty
     * answer: every task is leased or done.
     */
    suspend fun leaseMixTasks(limit: Int): List<MixTask> =
        execute(builder("/api/v1/mixes/tasks/lease?limit=$limit&kinds=" + enc(MixTaskKind.LEASED.joinToString(","))).post(ByteArray(0).toRequestBody(null)).build(), ListSerializer(MixTask.serializer()))!!

    private fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20")

    /** Sends the provider's response to a task as it came, compressed (`AnswerMixTask`). */
    suspend fun answerMixTask(id: String, raw: ByteArray): MixProgress {
        val body = java.io.ByteArrayOutputStream().also { out -> java.util.zip.GZIPOutputStream(out).use { it.write(raw) } }.toByteArray()
        val req = builder(mixTaskPath(id)).header("Content-Encoding", "gzip").post(body.toRequestBody(JSON)).build()
        return execute(req, MixProgress.serializer())!!
    }

    /** Tells the server the provider's request for a task failed, and why (`FailMixTask`); it counts as a failed try. */
    suspend fun failMixTask(id: String, reason: String): MixProgress =
        post(mixTaskPath(id), MixFailure.serializer(), MixFailure(reason), MixProgress.serializer())!!

    /**
     * Sends one feedback (docs/api-feedback.md, `POST /feedback`). The same [FeedbackPost.id] again is the same feedback to
     * the server, so a retry after a lost answer makes no second one. It may take a minute: it carries pictures and the log.
     */
    suspend fun sendFeedback(f: FeedbackPost) {
        val form = okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM)
            .addFormDataPart("id", f.id).addFormDataPart("text", f.text).addFormDataPart("platform", "android")
            .addFormDataPart("app_version", f.appVersion).addFormDataPart("device", f.device).addFormDataPart("os", f.os)
        f.images.forEachIndexed { i, file -> form.addFormDataPart("image", "image-${i + 1}.jpg", file.asRequestBody("image/jpeg".toMediaType())) }
        if (f.logs != null) form.addFormDataPart("logs", "meiro.log.gz", f.logs.toRequestBody("application/gzip".toMediaType()))
        val minute = http.newBuilder().callTimeout(60, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
        minute.newCall(builder("/api/v1/feedback").post(form.build()).build()).await().use {
            if (it.code != 200 && it.code != 201) throw apiError(it.code, it.body.string(), it.header("Retry-After")?.trim()?.toLongOrNull())
        }
    }

    private fun mixTaskPath(id: String) = "/api/v1/mixes/tasks/" + enc(id)

    companion object {
        const val MAX_CHANGES = 1000
        const val MAX_PLAYS = 1000
        private val JSON = "application/json".toMediaType()

        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .callTimeout(30, TimeUnit.SECONDS) // 30 s per request, as the desktop
            .build()

        private fun apiError(status: Int, body: String, retryAfter: Long? = null): ApiException {
            val msg = try {
                SyncJson.parseToJsonElement(body.take(1 shl 16)).let {
                    (it as? kotlinx.serialization.json.JsonObject)?.get("error")?.let { e -> (e as? kotlinx.serialization.json.JsonPrimitive)?.content }
                } ?: ""
            } catch (_: Exception) { "" }
            return ApiException(status, msg, retryAfter)
        }
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(e) }
        override fun onResponse(call: Call, response: Response) { cont.resume(response) }
    })
}
