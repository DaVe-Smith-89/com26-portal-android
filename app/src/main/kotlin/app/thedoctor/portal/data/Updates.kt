package app.thedoctor.portal.data

import app.thedoctor.portal.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * New versions are published as GitHub Releases, tagged android-v1.2.3, by
 * .github/workflows/release.yml. Only asked for when the student taps the row in Settings,
 * as it contacts GitHub and not the portal.
 */
data class Release(val version: String, val page: String)

@Serializable
private data class GitHubRelease(
    @SerialName("tag_name") val tag: String,
    @SerialName("html_url") val page: String,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
)

private const val TAG = "android-v"

/** A version newer than this app's, or null when there is none. Throws [IOException] when GitHub can't be reached. */
suspend fun findUpdate(): Release? = withContext(Dispatchers.IO) {
    val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    val request = Request.Builder().url("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases?per_page=50")
        .header("Accept", "application/vnd.github+json").header("User-Agent", "portal-android").build()
    try {
        val text = http.newCall(request).execute().use { if (it.isSuccessful) it.body.string() else throw IOException("GitHub answered ${it.code}") }
        newest(text, BuildConfig.VERSION_NAME)
    } finally {
        http.connectionPool.evictAll() // once in a while: nothing to keep open for
        http.dispatcher.executorService.shutdown()
    }
}

/** The newest of the app's finished releases in GitHub's answer, if it's newer than `current`. */
internal fun newest(answer: String, current: String): Release? {
    val releases = try {
        portalJson.decodeFromString(ListSerializer(GitHubRelease.serializer()), answer)
    } catch (e: IllegalArgumentException) {
        throw IOException("GitHub sent something unexpected", e)
    }
    val now = numberOf(current) ?: return null
    return releases
        .filter { !it.draft && !it.prerelease && it.tag.startsWith(TAG) && it.page.startsWith("https://github.com/") }
        .mapNotNull { release -> numberOf(release.tag.removePrefix(TAG))?.let { it to release } }
        .maxByOrNull { it.first }
        ?.takeIf { it.first > now }
        ?.let { Release(it.second.tag.removePrefix(TAG), it.second.page) }
}

/** "1.2.3" as 10203, like the version code in build.gradle.kts, so versions compare as numbers. */
private fun numberOf(version: String): Int? =
    Regex("(\\d+)\\.(\\d{1,2})\\.(\\d{1,2})").matchEntire(version)?.destructured?.let { (major, minor, patch) -> major.toInt() * 10_000 + minor.toInt() * 100 + patch.toInt() }
