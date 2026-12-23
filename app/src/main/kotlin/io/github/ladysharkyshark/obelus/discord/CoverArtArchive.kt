package io.github.ladysharkyshark.obelus.discord

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/**
 * Finds covers on coverartarchive.org, which has them by the IDs of MusicBrainz.
 * https://musicbrainz.org/doc/Cover_Art_Archive/API
 */
class CoverArtArchive(version: String) {
    /** Tests use a server of their own. */
    @Volatile var server = "https://coverartarchive.org"

    private val userAgent = "Obelus/$version ( https://github.com/ladysharkyshark/obelus )"

    /**
     * The address of the cover of this release, or else of its release group. Null if there is none.
     * Throws an [IOException] if there is no answer.
     */
    suspend fun findCover(releaseId: String?, releaseGroupId: String?): String? =
        listOfNotNull(
                releaseId?.let { "$server/release/$it/front-500" },
                releaseGroupId?.let { "$server/release-group/$it/front-500" },
            )
            .firstOrNull { runInterruptible(Dispatchers.IO) { exists(URL(it)) } }

    /** Only asks, without downloading the picture. */
    private fun exists(url: URL): Boolean {
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "HEAD"
            connection.setRequestProperty("User-Agent", userAgent)
            connection.connectTimeout = TIMEOUT
            connection.readTimeout = TIMEOUT
            // Covers that exist are elsewhere, and the answer is where.
            connection.instanceFollowRedirects = false
            return when (val code = connection.responseCode) {
                in 200..399 -> true
                HttpURLConnection.HTTP_BAD_REQUEST,
                HttpURLConnection.HTTP_NOT_FOUND -> false
                else -> throw IOException("The Cover Art Archive answered $code")
            }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        val TIMEOUT = 5.seconds.inWholeMilliseconds.toInt()
    }
}
