package com.music.bitchord.data.discord

import android.content.Context
import com.music.bitchord.data.TrackLog
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The one Discord client for a token, shared by everything that publishes.
 *
 * Two clients on the same token is not two cards, it is no card. Each one
 * opens its own gateway socket and sends its own IDENTIFY; Discord answers the
 * second by replacing the first session, so the first socket closes with 4003,
 * the loser reconnects, tries to RESUME a session that no longer exists, gets
 * INVALID_SESSION, identifies again - and the pair of them end in 4004. That
 * was the whole 1.11.60 gateway log: one "Connecting to Discord Gateway" and
 * one "Gateway connection loop already running" at the same instant, two
 * HELLOs, two IDENTIFYs, then SESSIONS_REPLACE.
 *
 * The playback service and the activity both publish, and both used to build
 * their own client: the activity kept one in a `remember`, which also left a
 * live socket behind every time the composition went away. This holds the
 * instance instead, so there is exactly one socket per token and a new token
 * closes the old one off the caller's thread.
 */
object DiscordPresence {

    private val lock = Any()

    private var current: DiscordRPC? = null
    private var currentToken: String? = null

    /**
     * The client for [token], the same instance for every caller.
     *
     * A different token replaces it: the previous client is closed on its own
     * thread, because closing a socket waits for the frames already queued on
     * it and this is called from a composable.
     */
    fun acquire(context: Context, token: String): DiscordRPC = synchronized(lock) {
        val existing = current
        // Same token, spent instance: a gateway stopped by a 4004 (or closed
        // by its owner) never identifies again, so handing it back made every
        // later login/paste of the same token a no-op — rejected banner up,
        // no card, forever (1.11.67). A fresh instance is a fresh attempt.
        if (existing != null && currentToken == token && !existing.isClosed()) return existing
        val fresh = DiscordRPC(context.applicationContext, token)
        current = fresh
        currentToken = token
        if (existing != null) teardown(existing)
        fresh
    }

    /**
     * Forgets the held client so the next [acquire] builds a fresh one.
     * Called when the listener signs in or pastes a token again: that act is
     * a new attempt even when the token string is unchanged, and the old
     * instance may be the one Discord already refused.
     */
    fun reset() {
        val old = synchronized(lock) {
            val held = current
            current = null
            currentToken = null
            held
        }
        if (old != null) teardown(old)
    }

    /** The live client, if one has been built. */
    fun current(): DiscordRPC? = synchronized(lock) { current }

    /**
     * Drops [rpc] from the holder, after its owner has closed it.
     *
     * Only the instance still held is dropped: a teardown that raced a newer
     * client must not clear the newer one.
     */
    fun forget(rpc: DiscordRPC) {
        synchronized(lock) {
            if (current === rpc) {
                current = null
                currentToken = null
            }
        }
    }

    private fun teardown(old: DiscordRPC) {
        Thread({
            runCatching {
                runBlocking {
                    withTimeoutOrNull(TEARDOWN_TIMEOUT_MS) {
                        runCatching { old.close() }
                    }
                }
            }
            runCatching { old.closeRPC() }
            TrackLog.i("BitChord", "Discord presence: previous client closed on a token change")
        }, "discord-rpc-teardown").apply { isDaemon = true }.start()
    }

    private const val TEARDOWN_TIMEOUT_MS = 3_000L
}
