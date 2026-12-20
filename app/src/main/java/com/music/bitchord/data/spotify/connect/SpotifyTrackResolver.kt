/*
 * A Spotify id for a row that did not come from Spotify.
 *
 * The Connect device mirrors the playing track to Spotify by id, and only rows
 * that arrived through Spotify import carry one. A row played from wavr's own
 * search, a playlist built in the app, or a YouTube-only match has no id, so
 * the mirror went out with no track and Spotify's own apps showed an empty
 * player while the phone played. That is the gap this closes: look the row up
 * on Spotify once, keep the answer, and let the next snapshot carry it.
 *
 * A lookup that finds nothing is remembered as a miss, so a song Spotify does
 * not have is not searched again every second the way the sample loop runs.
 */
package com.music.bitchord.data.spotify.connect

import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.spotify.SpotifyCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

object SpotifyTrackResolver {

    private const val TAG = "SpotifyTrackResolver"

    /** Lookups are bounded: a long session must not grow this without limit. */
    private const val MAX_ENTRIES = 400

    /** key -> Spotify track id, or "" when the lookup ran and found nothing. */
    private val cache = ConcurrentHashMap<String, String>()
    private val inflight = ConcurrentHashMap.newKeySet<String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The id if it is already known, without touching the network. */
    fun cached(song: Song): String? = cache[keyOf(song)]?.takeIf { it.isNotEmpty() }

    /**
     * Look [song] up on Spotify in the background. [onResolved] runs on a
     * background thread once an id is known, so the caller can mark the mirror
     * dirty; a miss calls nothing and is not retried.
     */
    fun request(song: Song, onResolved: () -> Unit) {
        val key = keyOf(song)
        if (cache.containsKey(key)) return
        if (!inflight.add(key)) return
        scope.launch {
            val id = runCatching { lookup(song) }.getOrElse {
                TrackLog.w(TAG, "lookup '${song.title}' failed: ${it.message}")
                null
            }
            inflight.remove(key)
            if (cache.size >= MAX_ENTRIES) cache.clear()
            cache[key] = id.orEmpty()
            if (id != null) {
                TrackLog.i(TAG, "resolved '${song.title}' - '${song.artist}' to $id")
                onResolved()
            } else {
                // Said for this cache key, not for the song (1.11.63): the
                // same track arriving with a different byline is a different
                // key, so a second lookup can resolve a moment later - which is
                // how the log came to say "no match" and then show a uri.
                TrackLog.d(
                    TAG,
                    "no Spotify match for this key: '${song.title}' - '${song.artist}'",
                )
            }
        }
    }

    private suspend fun lookup(song: Song): String? {
        val title = normalize(song.title)
        if (title.isEmpty()) return null
        val artist = normalize(song.artist)
        val results = SpotifyCatalog.search("${song.title} ${song.artist}".trim(), limit = 8)
        val match = results.tracks.firstOrNull { candidate ->
            val candidateTitle = normalize(candidate.title)
            val titleAgrees = candidateTitle == title ||
                candidateTitle.startsWith("$title ") ||
                candidateTitle.endsWith(" $title")
            val artistAgrees = artist.isEmpty() ||
                normalize(candidate.artist).contains(artist) ||
                artist.contains(normalize(candidate.artist).substringBefore(","))
            titleAgrees && artistAgrees
        }
        // A wrong id is worse than no id: Spotify would draw another song on
        // every device. Only an exact-ish title with an agreeing artist counts.
        return match?.id
    }

    private fun keyOf(song: Song): String =
        "${normalize(song.title)}|${normalize(song.artist)}"

    private fun normalize(text: String): String = text
        .lowercase()
        .substringBefore("(")
        .substringBefore("[")
        .replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
        .replace(Regex("[^a-z0-9 ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
