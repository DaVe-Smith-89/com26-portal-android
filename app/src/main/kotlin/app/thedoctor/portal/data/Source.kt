package app.thedoctor.portal.data

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlin.time.Duration

/** Server data as a screen sees it: what we have, how old it is, and what went wrong last time. */
@Immutable
data class Loaded<out T>(
    val value: T? = null,
    /** When `value` was fetched, in epoch milliseconds. */
    val at: Long = 0,
    val problem: ApiError? = null,
    /** False only at first, until the phone's copy has been read or the server has answered. */
    val settled: Boolean = false,
) {
    val savedAt: Instant get() = Instant.ofEpochMilli(at)
}

/**
 * One piece of server data. It opens with the copy on the phone, so a screen has something to show
 * at once and offline, and asks the server again when that copy is older than `maxAge`.
 * Use it from the main thread; the reading, writing and fetching happen elsewhere.
 */
class Source<T : Any>(
    private val scope: CoroutineScope,
    /** Null for data that must not stay on the phone. */
    private val file: SavedFile<T>?,
    private val maxAge: Duration,
    private val now: () -> Long = System::currentTimeMillis,
    /** Says no to data that went out of date for another reason than its age: yesterday's "today". */
    private val current: (T) -> Boolean = { true },
    private val fetch: suspend () -> T,
) {
    private val _state = MutableStateFlow(Loaded<T>())
    val state: StateFlow<Loaded<T>> = _state.asStateFlow()
    private var fetching: Job? = null
    private var outdated = false

    private val opening = scope.async(start = CoroutineStart.LAZY) {
        val copy = file?.read() ?: return@async
        _state.update { if (it.value == null) it.copy(value = copy.data, at = copy.at, settled = true) else it }
    }

    /** Reads the phone's copy, if that hasn't happened yet. */
    suspend fun open() = opening.await()

    /** Asks the server if what we have is too old, or in any case with `force`. Only one request runs at a time. */
    suspend fun refresh(force: Boolean = false) {
        open()
        if (!force && _state.value.isFresh()) return
        val job = fetching?.takeIf { it.isActive } ?: scope.launch { load() }.also { fetching = it }
        job.join()
    }

    /** The server has something newer: ask at the next chance, whatever the age. */
    fun expire() {
        outdated = true
    }

    private fun Loaded<T>.isFresh() = !outdated && value != null && problem == null && now() - at < maxAge.inWholeMilliseconds && current(value)

    private suspend fun load() {
        try {
            outdated = false // before asking: what expires meanwhile is asked for again
            keep(fetch())
        } catch (e: ApiError) { // `problem` makes it ask again
            _state.update { it.copy(problem = e, settled = true) }
        }
    }

    /** Replaces the value, on screen and on the phone. */
    fun keep(value: T, at: Long = now()) {
        _state.value = Loaded(value, at, settled = true)
        if (file != null) scope.launch { file.write(Stamped(at, value)) }
    }

    /** Changes the value ahead of the server's answer. An older answer still on its way is dropped. */
    fun change(edit: (T) -> T) {
        val before = _state.value
        fetching?.cancel()
        keep(edit(before.value ?: return), before.at)
    }
}

/** A value and when it was fetched, as written to the phone. */
@Serializable
data class Stamped<T>(val at: Long, val data: T)

/** One JSON file in the app's private storage. */
class SavedFile<T>(private val file: File, serializer: KSerializer<T>) {
    private val format = Stamped.serializer(serializer)
    private val turn = Mutex()

    suspend fun read(): Stamped<T>? = withContext(Dispatchers.IO) {
        turn.withLock {
            try {
                if (file.exists()) portalJson.decodeFromString(format, file.readText()) else null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Written by another version of the app, or cut short: fetch it again.
                file.delete()
                null
            }
        }
    }

    suspend fun write(value: Stamped<T>) = withContext(Dispatchers.IO) {
        turn.withLock {
            try {
                file.parentFile?.mkdirs()
                // Swapped in whole, so a crash half-way leaves the old copy.
                val next = File("${file.path}.new")
                next.writeText(portalJson.encodeToString(format, value))
                next.renameTo(file)
            } catch (_: IOException) {
                // The phone is full. The app still works, only not offline.
            }
        }
        Unit
    }
}
