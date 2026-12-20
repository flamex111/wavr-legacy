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
        // The token matching is not enough on its own: a client that has been
        // told 4004 has stopped reconnecting, and handing it back is how a
        // re-pasted token produced no identify at all (1.11.66). A rejected
        // state means the value is worth another attempt, so the instance is
        // rebuilt for it.
        if (existing != null && currentToken == token &&
            !com.music.bitchord.data.discord.DiscordAuthState.rejected.value
        ) {
            return existing
        }
        val fresh = DiscordRPC(context.applicationContext, token)
        current = fresh
        currentToken = token
        if (existing != null) teardown(existing)
        com.music.bitchord.data.discord.DiscordAuthState.clear()
        fresh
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
