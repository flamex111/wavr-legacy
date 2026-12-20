package com.music.bitchord.data.spotify

import android.content.Context
import kotlinx.coroutines.CancellationException

/**
 * Likes that Spotify has not accepted yet.
 *
 * A like is one tap taken while something is playing, often on a moving train,
 * and until 1.11.65 a failed save simply put the heart back: the tap looked
 * like it did nothing, and the track was never liked anywhere. The write is
 * worth keeping, so a failure that might pass (no connection, a time-out, a
 * rate limit, an expired token, a rotated query hash) is held here and tried
 * again, and only a refusal that will not change puts the heart back.
 *
 * The queue is the shape Spotishit's LikeQueue has, kept deliberately small:
 * the wanted state per track, one send, and the same reading of a failure —
 * a client error other than 401, 408, 412 and 429 is Spotify saying no, and
 * everything else is worth another try. It lives in a preference file so a
 * like taken with no signal is still waiting after the app is closed.
 */
object SpotifyLikeQueue {
    private const val FILE = "spotify_like_queue"
    private const val KEY = "pending"

    /** How a send ended, and so what happens to the entry. */
    enum class Outcome { SENT, REFUSED, RETRY }

    /** Spotify's answer for a request that may well succeed later. */
    private val RETRY_STATUSES = setOf(401, 408, 412, 429)

    private val HTTP = Regex("HTTP (\\d{3})")

    private val pending = LinkedHashMap<String, Boolean>()
    private var loaded = false

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun load(context: Context) {
        if (loaded) return
        prefs(context).getStringSet(KEY, emptySet()).orEmpty().forEach { entry ->
            val id = entry.substringBefore('|')
            if (id.isNotEmpty()) pending[id] = entry.endsWith("|1")
        }
        loaded = true
    }

    private fun save(context: Context) {
        prefs(context).edit()
            .putStringSet(KEY, pending.map { "${it.key}|${if (it.value) 1 else 0}" }.toSet())
            .apply()
    }

    /** Whether [trackId] still has a like waiting to reach Spotify. */
    fun isPending(context: Context, trackId: String): Boolean {
        load(context)
        return synchronized(this) { pending.containsKey(trackId) }
    }

    /** How many likes are still waiting, for a log line or a test. */
    fun pendingCount(context: Context): Int {
        load(context)
        return synchronized(this) { pending.size }
    }

    /**
     * Records the state the listener asked for. Later taps on the same track
     * replace the earlier one: what matters is where the heart ended up, not
     * every state it passed through.
     */
    fun submit(context: Context, trackId: String, liked: Boolean) {
        if (trackId.isBlank()) return
        synchronized(this) {
            load(context)
            pending[trackId] = liked
            save(context)
        }
    }

    /**
     * Tries every waiting like once, in the order they were taken.
     *
     * [onRefused] is called for a track Spotify will not take, so the caller
     * can put the heart back; anything left waiting stays in the file for the
     * next pass. Returns how many entries were settled either way.
     */
    suspend fun flush(
        context: Context,
        send: suspend (String, Boolean) -> Unit,
        onRefused: (String, Boolean) -> Unit = { _, _ -> },
    ): Int {
        load(context)
        val work = synchronized(this) { pending.toMap() }
        var settled = 0
        for ((trackId, liked) in work) {
            val outcome = try {
                send(trackId, liked)
                Outcome.SENT
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                outcomeOf(failure)
            }
            if (outcome == Outcome.RETRY) continue
            synchronized(this) {
                // A tap made while this pass was in flight has already
                // replaced the entry; leave the newer one alone.
                if (pending[trackId] == liked) {
                    pending.remove(trackId)
                    save(context)
                }
            }
            settled++
            if (outcome == Outcome.REFUSED) onRefused(trackId, liked)
        }
        return settled
    }

    /**
     * What a failure means for the entry.
     *
     * The catalog reports REST failures as an [IllegalStateException] whose
     * message carries the HTTP status, and a rate limit as
     * [SpotifyRateLimitedException]. Anything without a status in it (no
     * connection, a time-out, a dropped request) is worth trying again.
     */
    internal fun outcomeOf(failure: Exception): Outcome {
        if (failure is SpotifyRateLimitedException) return Outcome.RETRY
        val status = HTTP.find(failure.message ?: "")?.groupValues?.get(1)?.toIntOrNull()
            ?: return Outcome.RETRY
        return if (status in 400..499 && status !in RETRY_STATUSES) Outcome.REFUSED else Outcome.RETRY
    }
}
