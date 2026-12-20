package app.thedoctor.portal.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class UpdatesTest {
    private fun release(tag: String, extra: String = "", page: String = "https://github.com/x/y/releases/tag/$tag") =
        """{"tag_name":"$tag","html_url":"$page","body":"notes"$extra}"""

    @Test
    fun `finds the newest version, compared as numbers`() {
        val answer = listOf("android-v0.9.3", "android-v0.10.0", "android-v0.2.0").joinToString(",", "[", "]") { release(it) }
        assertEquals(Release("0.10.0", "https://github.com/x/y/releases/tag/android-v0.10.0"), newest(answer, "0.9.3"))
        assertNull(newest(answer, "0.10.0"))
        assertNull(newest(answer, "1.0.0"))
    }

    @Test
    fun `skips drafts, test versions, other tags and other sites`() {
        val answer = listOf(
            release("android-v2.0.0", ""","draft":true"""), release("android-v3.0.0", ""","prerelease":true"""),
            release("mobile-v4.0.0"), release("android-v5"), release("android-v6.0.0", page = "https://example.com/app.apk"),
        ).joinToString(",", "[", "]")
        assertNull(newest(answer, "0.1.0"))
        assertNull(newest("[]", "0.1.0"))
    }

    @Test
    fun `an unexpected answer is an error and not a crash`() {
        assertThrows(IOException::class.java) { newest("""{"message":"rate limited"}""", "0.1.0") }
    }
}
