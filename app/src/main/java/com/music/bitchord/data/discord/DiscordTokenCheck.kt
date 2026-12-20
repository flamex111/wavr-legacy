package com.music.bitchord.data.discord

import android.content.Context
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.settings.AppSettings

/**
 * What Discord's REST API says about a token the gateway has just refused.
 *
 * The gateway answering IDENTIFY with 4004 means "that credential is not
 * valid". Two very different things produce it, and in a log they look the
 * same: a token that is genuinely dead (expired, revoked, or replaced by a
 * newer login), and a token this build captured wrong — 1.11.63's shape check
 * and 1.11.68's segment check were both capture bugs, and both surfaced as
 * 4004. The REST status code is what tells them apart: 401 is the token, 200
 * means Discord accepts it and the refusal is about something else.
 *
 * Checked once per token, not once per push. A rejected socket is offered on
 * every presence push, and a REST call per push would be a rate-limit risk on
 * the listener's own account for an answer that cannot change until the token
 * does.
 */
object DiscordTokenCheck {
    private const val TAG = "Discord"

    /** Tokens already asked about, so one refusal costs one REST call. */
    private val checked = java.util.Collections.synchronizedSet(HashSet<String>())

    @Volatile
    private var verdict: String? = null

    /** The last verdict, so the presence line can carry it without a new call. */
    fun lastVerdict(): String? = verdict

    /**
     * Asked from the presence push when the gateway outcome is a 4004.
     *
     * Never on the caller's thread: this is a network call, and the push is on
     * the main thread. Only the status code is kept, never the body.
     */
    fun onGatewayRejected(context: Context, token: String) {
        if (token.isEmpty()) return
        synchronized(checked) { if (!checked.add(token)) return }
        Thread({
            val code = runCatching {
                val request = okhttp3.Request.Builder()
                    .url("https://discord.com/api/v9/users/@me")
                    .header("Authorization", token)
                    .header("User-Agent", SuperProperties.userAgent)
                    .header("X-Super-Properties", SuperProperties.superPropertiesBase64)
                    .build()
                com.music.bitchord.data.Http.client.newCall(request).execute().use { it.code }
            }.getOrElse { -1 }
            verdict = "HTTP $code"
            // Length and the last four characters only: enough to tell a
            // truncated or re-quoted token from a dead one without the token
            // ever reaching a log he might paste.
            TrackLog.w(
                TAG,
                "token check after gateway 4004: HTTP $code " +
                    "len=${token.length} tail=${token.takeLast(4)}",
            )
            when (code) {
                401 -> {
                    // Discord does not accept the credential, so it is dead and
                    // no reconnect can fix it. Clear it and keep the rejected
                    // state standing, so the Discord screen asks for a fresh
                    // sign-in instead of showing an unexplained "not connected"
                    // while a token that cannot work sits in the store.
                    DiscordAuthState.markRejected()
                    AppSettings.setDiscordToken("")
                    DiscordPresence.reset()
                    TrackLog.w(
                        TAG,
                        "token cleared after 401; the Discord screen will ask to sign in again",
                    )
                }
                200 -> TrackLog.w(
                    TAG,
                    "token is valid at REST but the gateway refused identify: the frame, not the token",
                )
                else -> TrackLog.w(
                    TAG,
                    "token check inconclusive (HTTP $code); token left in place",
                )
            }
        }, "discord-token-check").apply { isDaemon = true }.start()
    }
}
