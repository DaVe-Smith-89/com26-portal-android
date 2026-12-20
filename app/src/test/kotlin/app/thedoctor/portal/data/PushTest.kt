package app.thedoctor.portal.data

import app.thedoctor.portal.model.Inbox
import app.thedoctor.portal.model.NoteKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.Base64

class PushTest {
    // Made with the server's push.seal (backend/apps/notifications/push.py) and this secret.
    private val secret = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
    private val sealed = "yofKRFeWCiv0okZ6def476WdGGSl5Vn8wfv1zrgZkRcAZ+4zrLcg5EHMw8IQud+XaPx41B2Et5z7yCqoH8Zyw3l/7c8AAAYO4u4Gpn99I9GOlb4FwkPkf+Jwogbz491NPAsKbHv4P87sXTy1QfREyfvFhnwzdP2q0hPoVRlk3MSsPEZSjJGiJNhssQ7YI1l9xbY6BWNSpX9oT8KTvjFx9jxw6n/inI7zJ8EtbNv4PZwzkbH2D4xNwbSCuEAY26m+GBuuaN0ng+3RfLPDWVTOc9sINqunuqCPVgaaF5BMqg=="

    private fun open(sealed: String, secret: String = this.secret) = unseal(sealed, secret) { Base64.getDecoder().decode(it) }

    @Test
    fun `reads what the server sealed`() {
        val note = open(sealed)!!
        assertEquals(12, note.id)
        assertEquals(NoteKind.Announcement, note.kind)
        assertEquals("Exam hall changed – හෝල් 2", note.title)
        assertEquals("/inbox", note.url)
        assertEquals(Instant.parse("2026-12-23T03:00:00Z"), note.created_at)
        assertTrue(note.important)
        assertTrue(note.unread)
    }

    @Test
    fun `ignores what was meant for someone else, or was tampered with`() {
        assertNull(open(sealed, secret = "/////wQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="))
        assertNull(open(sealed.dropLast(8) + "AAAAAAA="))
        for (bad in listOf("", "AAAA", "not base64")) assertNull(open(bad))
    }

    @Test
    fun `joins the inbox once`() {
        val note = open(sealed)!!
        val inbox = Inbox().with(note)
        assertEquals(1, inbox.unread_count)
        assertEquals(inbox, inbox.with(note))
        assertEquals("the newest first", listOf(13, 12), inbox.with(note.copy(id = 13, created_at = note.created_at.plusSeconds(5))).results.map { it.id })
    }
}
