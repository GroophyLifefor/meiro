package com.muratkirazkaya.meiro.feedback

import com.muratkirazkaya.meiro.applog.Log
import com.muratkirazkaya.meiro.sync.ApiException
import com.muratkirazkaya.meiro.sync.Ids
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Why a feedback was not sent, as the page says it. */
class FeedbackError(
    val text: String,
    /** The server no longer takes the session: only a new sign-in helps, so the button is that. */
    val signIn: Boolean = false,
) {
    companion object {
        const val UNREACHABLE = "Gönderilemedi, sunucuya ulaşılamadı. Yazdıkların duruyor."
        const val SERVER = "Gönderilemedi, sunucuda bir sorun var. Yazdıkların duruyor."
        const val TOO_LARGE_IMAGES = "Gönderilemedi, görseller çok büyük. Birini kaldırıp yeniden dene."
        const val TOO_LARGE = "Gönderilemedi, gönderi sunucu için çok büyük. Yazdıkların duruyor."
        const val OLD_SERVER = "Bu sunucu henüz geri bildirim almıyor. Yazdıkların duruyor."
        const val SESSION = "Oturumun bitti. Yeniden giriş yap, yazdıkların duruyor."
        const val DISABLED = "Hesabın devre dışı. Yazdıkların duruyor."
        const val REFUSED = "Sunucu geri bildirimi kabul etmedi. Yazdıkların duruyor."

        fun of(e: Throwable, images: Int): FeedbackError {
            if (e !is ApiException) return FeedbackError(UNREACHABLE)
            return when (e.status) {
                401 -> FeedbackError(SESSION, signIn = true)
                403 -> FeedbackError(DISABLED)
                404, 405 -> FeedbackError(OLD_SERVER)
                413 -> FeedbackError(if (images > 0) TOO_LARGE_IMAGES else TOO_LARGE)
                429 -> FeedbackError("Bugün çok fazla geri bildirim gönderdin. ${wait(e.retryAfterSeconds)} yeniden dene, yazdıkların duruyor.")
                in 500..599 -> FeedbackError(SERVER)
                else -> FeedbackError(REFUSED)
            }
        }

        private fun wait(seconds: Long?): String = when {
            seconds == null || seconds <= 0 -> "Yarın"
            seconds < 3600 -> "${(seconds + 59) / 60} dakika sonra"
            else -> "${(seconds + 3599) / 3600} saat sonra"
        }
    }
}

/** The feedback being written. [images] are the shrunk pictures, in the order shown. */
data class FeedbackState(
    val id: String, val text: String = "", val images: List<File> = emptyList(),
    /** Pictures were chosen and are being shrunk. */
    val adding: Boolean = false,
    val sending: Boolean = false,
    val error: FeedbackError? = null,
) {
    val canSend: Boolean get() = text.isNotBlank() && !sending && !adding
    val freePlaces: Int get() = Feedback.MAX_IMAGES - images.size
}

sealed interface FeedbackEvent {
    /** The feedback with this id is with the server. */
    data object Sent : FeedbackEvent
    data class Notice(val text: String) : FeedbackEvent
}

/**
 * The feedback the user is writing, one at a time, kept in [dir] (the text, the pictures and the id), so it outlives the
 * page and the process until it is sent. The id is made with the draft and stays through every try: the server takes a
 * second arrival of it as the same feedback.
 *
 * [shrink] makes the picture a source names ready in a file, false when it cannot be read; [post] sends, or throws.
 */
class Feedback<S>(
    private val dir: File,
    private val scope: CoroutineScope,
    private val shrink: suspend (S, File) -> Boolean,
    private val post: suspend (FeedbackState) -> Unit,
    private val newId: () -> String = Ids::newId,
) {
    @Serializable private data class Saved(val id: String, val text: String = "", val images: List<String> = emptyList())

    private val file = File(dir, "draft.json")
    private val _state = MutableStateFlow(load())
    val state: StateFlow<FeedbackState> = _state
    private val _events = Channel<FeedbackEvent>(Channel.UNLIMITED)
    val events: Flow<FeedbackEvent> = _events.receiveAsFlow()
    private val changed = Channel<Unit>(Channel.CONFLATED)

    init { scope.launch { for (c in changed) save(_state.value) } }

    private fun load(): FeedbackState {
        val s = try { Json.decodeFromString(Saved.serializer(), file.readText()) } catch (_: Exception) { null }
        val images = s?.images.orEmpty().map { File(dir, it) }.filter { it.isFile }.take(MAX_IMAGES)
        // What a process that died left behind: a picture half made, or one of a feedback that went.
        dir.listFiles()?.forEach { if (it != file && it !in images) it.delete() }
        return FeedbackState(s?.id?.ifEmpty { null } ?: newId(), s?.text.orEmpty(), images)
    }

    private fun save(s: FeedbackState) {
        try {
            dir.mkdirs()
            val tmp = File(dir, "draft.tmp")
            tmp.writeText(Json.encodeToString(Saved.serializer(), Saved(s.id, s.text, s.images.map { it.name })))
            tmp.renameTo(file)
        } catch (e: Exception) { Log.i(TAG, "feedback: the draft could not be kept: $e") }
    }

    /** Changes the state as one step and has it kept; null from [f] changes nothing. Returns whether it changed. */
    @Synchronized
    private fun change(f: (FeedbackState) -> FeedbackState?): Boolean {
        _state.value = f(_state.value) ?: return false
        changed.trySend(Unit)
        return true
    }

    /** Takes what is typed; more than [MAX_TEXT] characters are cut off, and it says so. Returns the text it took. */
    fun write(text: String): String {
        var t = text
        if (t.length > MAX_TEXT) {
            t = t.take(if (t[MAX_TEXT - 1].isHighSurrogate()) MAX_TEXT - 1 else MAX_TEXT)
            _events.trySend(FeedbackEvent.Notice("En fazla $MAX_TEXT karakter yazılabilir"))
        }
        change { if (it.sending) null else it.copy(text = t) }
        return _state.value.text
    }

    /** Adds the chosen pictures, as many as there are places for. */
    fun add(sources: List<S>) {
        if (sources.isEmpty() || !change { if (it.sending || it.adding || it.freePlaces <= 0) null else it.copy(adding = true) }) return
        val take = sources.take(_state.value.freePlaces)
        if (take.size < sources.size) _events.trySend(FeedbackEvent.Notice("En fazla $MAX_IMAGES görsel eklenebilir"))
        scope.launch {
            var failed = 0
            try {
                dir.mkdirs()
                for (s in take) {
                    val f = File(dir, "${Ids.newId()}.jpg")
                    if (shrink(s, f)) change { it.copy(images = it.images + f) } else failed++
                }
            } finally { change { it.copy(adding = false) } }
            if (failed > 0) _events.trySend(FeedbackEvent.Notice(if (take.size == 1) "Bu görsel okunamadı, eklenmedi" else "$failed görsel okunamadı, eklenmedi"))
        }
    }

    fun remove(image: File) {
        if (change { if (it.sending || image !in it.images) null else it.copy(images = it.images - image) }) scope.launch { image.delete() }
    }

    /** Sends it; nothing while it is being sent already or there is nothing written. */
    fun send() {
        if (!change { if (it.canSend) it.copy(sending = true, error = null) else null }) return
        val s = _state.value
        scope.launch {
            try {
                Log.i(TAG, "feedback: sending ${s.id}, ${s.text.trim().length} characters, ${s.images.size} pictures")
                post(s)
                Log.i(TAG, "feedback: sent")
                change { FeedbackState(newId()) }
                s.images.forEach { it.delete() }
                _events.trySend(FeedbackEvent.Sent)
            } catch (e: CancellationException) {
                change { it.copy(sending = false) }; throw e
            } catch (e: Exception) {
                Log.i(TAG, "feedback: not sent: $e")
                change { it.copy(sending = false, error = FeedbackError.of(e, s.images.size)) }
            }
        }
    }

    /** The user signed in again after the session ended: that error is over. */
    fun signedIn() { change { if (it.error?.signIn == true) it.copy(error = null) else null } }

    companion object {
        const val MAX_IMAGES = 3
        const val MAX_TEXT = 5000
        const val TAG = "MeiroFeedback"
    }
}
