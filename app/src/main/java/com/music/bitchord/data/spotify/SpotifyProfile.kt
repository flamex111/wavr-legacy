package com.music.bitchord.data.spotify

import com.music.bitchord.data.TrackLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The signed-in listener's Spotify profile, as the one place the app reads a
 * photo and a display name from.
 *
 * The account row used to draw no avatar at all: the YouTube [Account] the app
 * logs in with carries no image, and the code that could have shown one was
 * pointed at a field that does not exist. The photo does exist — it is on the
 * Spotify account the app already holds a session for, which is where the
 * catalogue, library and home shelves come from — so it is read from there,
 * once, and every surface that wants a face reads this instead of inventing
 * its own source.
 *
 * One fetch per session, cached in memory and shared by every caller; a failed
 * fetch is not cached, so a later surface can try again once the session is
 * ready rather than being stuck on the placeholder for the life of the process.
 */
object SpotifyProfile {

    private const val TAG = "Wavr"

    private val _avatarUrl = MutableStateFlow<String?>(null)

    /** The profile photo's URL, or null before the first successful read. */
    val avatarUrl: StateFlow<String?> = _avatarUrl.asStateFlow()

    private val _displayName = MutableStateFlow<String?>(null)

    /** The Spotify display name, when the profile answered with one. */
    val displayName: StateFlow<String?> = _displayName.asStateFlow()

    private val _followers = MutableStateFlow<Int?>(null)

    /** Followers, or null when the endpoint that carries the count did not answer. */
    val followers: StateFlow<Int?> = _followers.asStateFlow()

    private val _following = MutableStateFlow<Int?>(null)

    /** Accounts this listener follows, on the same terms. */
    val following: StateFlow<Int?> = _following.asStateFlow()

    private val lock = Mutex()

    @Volatile
    private var loaded = false

    @Volatile
    private var lastAttemptMs = 0L

    /** A failed read is retried after this long, not on every recomposition. */
    private const val RETRY_AFTER_MS = 60_000L

    /**
     * Attempts inside one call, before the backoff above takes over.
     *
     * The first caller is usually a screen composing right after launch, which
     * is often before the Spotify session can answer - so the one read that
     * mattered failed and nothing asked again for a minute, and the face stayed
     * missing for the whole session. Two short retries cost a second or two and
     * cover the session coming up.
     */
    private const val ATTEMPTS = 3

    /** Gap before attempt n+1; short, because the reason is usually "not yet". */
    private const val ATTEMPT_GAP_MS = 1_500L

    /** Consecutive failed reads, which decide how long the next wait is. */
    private var failures = 0

    /**
     * Reads the profile once, unless it has already been read or a recent
     * attempt failed. Safe to call from a composable's effect and from a
     * background coroutine: concurrent callers share one fetch.
     */
    suspend fun ensureLoaded(force: Boolean = false) {
        if (!force) {
            if (loaded) return
            val since = System.currentTimeMillis() - lastAttemptMs
            if (lastAttemptMs != 0L && since < backoffMs()) return
            // A read inside Spotify's own cooldown spends a request to be told
            // the same thing again: the profile does not change between two
            // 429s, and this was the call landing on a fresh track selection
            // while the rest of the app was backing off.
            if (SpotifyLibrary.rateLimitRemainingMs() > 0) return
        }
        lock.withLock {
            if (!force && loaded) return
            lastAttemptMs = System.currentTimeMillis()
            // A cancelled read is not a failed one. ensureLoaded runs from a
            // screen's effect, so closing the screen mid-read cancelled the
            // fetch, and runCatching counted that as a failure - starting the
            // 1/5/15-minute backoff for a profile Spotify had never refused.
            // "The coroutine scope left the composition" in the log was this.
            var account: SpotifyAccount? = null
            var lastFailure: Exception? = null
            for (attempt in 1..ATTEMPTS) {
                try {
                    account = SpotifyCatalog.account()
                    break
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    lastFailure = failure
                    if (attempt < ATTEMPTS) delay(ATTEMPT_GAP_MS * attempt)
                }
            }
            val profile = account
            if (profile == null) {
                failures++
                TrackLog.w(
                    TAG,
                    "Spotify profile read failed: ${lastFailure?.message}; " +
                        "next try in ${backoffMs() / 1000}s",
                )
                return
            }
            // A profile that came back without a photo is not a finished read:
            // the REST fallback for the avatar returns nothing inside Spotify's
            // own cooldown, and caching that left the face missing for the rest
            // of the session with nothing left to ask again (1.11.61). The name
            // and counts are still published; only "done" waits for the photo.
            loaded = profile.imageUrl != null
            failures = 0
            _avatarUrl.value = profile.imageUrl
            _displayName.value = profile.name?.takeIf { it.isNotBlank() }
            _followers.value = profile.followers
            _following.value = profile.following
            TrackLog.d(
                TAG,
                "Spotify profile loaded id=${profile.id} name=${profile.name} " +
                    "avatar=${if (profile.imageUrl != null) "yes" else "none"}",
            )
        }
    }

    /**
     * How long to wait before asking again: a minute, then five, then fifteen.
     * A profile read that keeps failing is a rate limit or an expired session,
     * and neither is fixed by asking every minute for the rest of the session.
     */
    private fun backoffMs(): Long = when {
        failures <= 1 -> RETRY_AFTER_MS
        failures == 2 -> 5 * 60_000L
        else -> 15 * 60_000L
    }

    /** Drops what was read, for a sign-out or a different account signing in. */
    fun clear() {
        loaded = false
        lastAttemptMs = 0L
        failures = 0
        _avatarUrl.value = null
        _displayName.value = null
        _followers.value = null
        _following.value = null
    }
}
