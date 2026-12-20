package app.thedoctor.portal.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
class SourceTest {
    @get:Rule val folder = TemporaryFolder()
    private var clock = 1_000_000L
    private var fetches = 0
    private var answer: suspend () -> String = { "answer ${++fetches}" }

    private fun TestScope.source(file: SavedFile<String>? = null) = Source(backgroundScope, file, 5.minutes, now = { clock }) { answer() }
    private fun file() = SavedFile(folder.root.resolve("notes.json"), String.serializer())

    @Test
    fun `asks the server again only when what it has is too old`() = runTest {
        val source = source()
        assertFalse(source.state.value.settled)
        source.refresh()
        source.refresh()
        assertEquals("answer 1", source.state.value.value)
        clock += 5.minutes.inWholeMilliseconds
        source.refresh()
        assertEquals("answer 2", source.state.value.value)
        source.refresh(force = true)
        assertEquals("answer 3", source.state.value.value)
    }

    @Test
    fun `runs one request for several screens asking together`() = runTest {
        answer = { delay(100); "answer ${++fetches}" }
        val source = source()
        List(3) { launch { source.refresh(force = true) } }.joinAll()
        assertEquals(1, fetches)
    }

    @Test
    fun `keeps showing what it has when a request fails, and tries again next time`() = runTest {
        val source = source()
        source.refresh()
        val normal = answer
        answer = { throw ApiError(0, ApiError.OFFLINE, "Can’t reach the portal.") }
        source.refresh(force = true)
        assertEquals("answer 1", source.state.value.value)
        assertTrue(source.state.value.problem!!.offline)
        answer = normal
        source.refresh()
        assertNull(source.state.value.problem)
    }

    @Test
    fun `drops an older answer still on its way when the user changes something`() = runTest {
        val source = source()
        source.refresh()
        val late = CompletableDeferred<String>()
        answer = { late.await() }
        launch { source.refresh(force = true) }
        runCurrent()
        source.change { "$it, read" }
        late.complete("answer from before")
        advanceUntilIdle()
        assertEquals("answer 1, read", source.state.value.value)
    }

    @Test
    fun `saves to the phone and opens with that copy`() = runBlocking {
        file().write(Stamped(42, "from last time"))
        assertEquals(Stamped(42, "from last time"), file().read())
        assertEquals(listOf("notes.json"), folder.root.list()!!.toList())
    }

    @Test
    fun `starts over when the saved copy can't be read`() = runBlocking {
        folder.root.resolve("notes.json").writeText("""{"at": 42, "da""")
        assertNull(file().read())
        assertFalse(folder.root.resolve("notes.json").exists())
    }
}
