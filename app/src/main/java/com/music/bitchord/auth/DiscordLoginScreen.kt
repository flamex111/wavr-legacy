package com.music.bitchord.auth

import android.annotation.SuppressLint
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.web.QuietWebChromeClient

/**
 * Reads the token out of a completed login by dropping an iframe into the page
 * and alerting `localStorage.token` from it.
 *
 * The iframe is not decoration: Discord takes `localStorage` away from the
 * top-level window once the app boots, specifically so a snippet like this
 * can't read it. A fresh same-origin iframe gets an untouched handle on the
 * same store, where the key is still there. And `alert` is the channel because
 * it needs no `addJavascriptInterface` bridge — the string arrives in
 * [WebChromeClient.onJsAlert].
 *
 * Alerting `''` rather than throwing on a miss matters: the caller retries, and
 * a snippet that dies silently would leave the screen waiting forever.
 */
private const val TOKEN_SNIPPET = """
    (function () {
      try {
        var frame = document.createElement('iframe');
        document.body.appendChild(frame);
        var token = frame.contentWindow.localStorage.token;
        document.body.removeChild(frame);
        // Handed over as stored (1.11.63). This used to alert
        // token.slice(1, -1), on the assumption that the value is a quoted JSON
        // string: when Discord stores it raw, that chops the first and last
        // character and the result is a token that still looks like one and is
        // rejected with 4004. The quotes are removed on our side instead, where
        // we can see whether they were there.
        alert(token ? String(token) : '');
      } catch (e) {
        alert('');
      }
    })()
"""

/**
 * One authenticated read with the captured token, for its status code alone.
 *
 * Off the main thread, and never the body: this exists to say whether Discord
 * accepts the credential, not to look at the account.
 */
private fun checkTokenAgainstRest(token: String) {
    kotlin.concurrent.thread(name = "discord-token-check", isDaemon = true) {
        val code = runCatching {
            val request = okhttp3.Request.Builder()
                .url("https://discord.com/api/v9/users/@me")
                .header("Authorization", token)
                .header("User-Agent", "Discord-Android/314013;RNA")
                .build()
            com.music.bitchord.data.Http.client.newCall(request).execute().use { it.code }
        }.getOrElse { -1 }
        TrackLog.d("Discord", "token check: HTTP $code (len=${token.length} tail=${token.takeLast(4)})")
    }
}

/**
 * The token only lands in `localStorage` once the client has finished booting,
 * which is a moment or two after it starts navigating to `/app`, so the first
 * read usually comes back empty. Twelve tries at 500ms covers a slow boot
 * without spinning indefinitely on an account that never signed in.
 */
// Forty reads at half a second: the token appears once Discord's client has
// finished booting, and a re-login on a slow connection can take a while to
// get there. Twelve (six seconds) was the window that let a login finish with
// no token stored at all - "not connected (token missing)" in the 1.11.65 log.
private const val MAX_TOKEN_ATTEMPTS = 40
private const val TOKEN_RETRY_MS = 500L

/** Discord login may only navigate on Discord's own hosts. */
internal fun isAllowedDiscordWebUrl(url: String?): Boolean {
    val host = runCatching { java.net.URI(url ?: return false).host?.lowercase() }.getOrNull() ?: return false
    return host == "discord.com" || host.endsWith(".discord.com") ||
        host == "discordapp.com" || host.endsWith(".discordapp.com")
}

/**
 * Forgets the Discord login held by the in-app WebView. Discord keeps cookies
 * and WebStorage separately from the app's encrypted token; disconnecting the
 * account must clear both without touching Google's or Spotify's sessions in
 * the same process-wide jar.
 */
fun clearDiscordWebSession() {
    val cookies = runCatching { CookieManager.getInstance() }.getOrNull()
    if (cookies != null) {
        DISCORD_SESSION_ORIGINS.forEach { origin ->
            val names = cookies.getCookie(origin)?.split(";")
                ?.map { it.substringBefore("=").trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            for (name in names) {
                val expired = "$name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/"
                cookies.setCookie(origin, expired)
                cookies.setCookie(origin, "$expired; Domain=.discord.com")
                cookies.setCookie(origin, "$expired; Domain=.discordapp.com")
            }
        }
        runCatching { cookies.flush() }
    }
    runCatching {
        val storage = WebStorage.getInstance()
        DISCORD_SESSION_ORIGINS.forEach { storage.deleteOrigin(it) }
    }
}

private val DISCORD_SESSION_ORIGINS = listOf(
    "https://discord.com",
    "https://discordapp.com",
)

/**
 * The token as Discord stored it, without the quotes a JSON-encoded value
 * carries.
 *
 * `localStorage.token` is sometimes the raw string and sometimes a JSON string
 * with surrounding double quotes, and the capture used to strip the first and
 * last character unconditionally. On a raw value that is a silent corruption:
 * the result still has three segments and still looks like a token, so nothing
 * caught it and Discord answered 4004 to every identify.
 */
internal fun normalizeDiscordToken(raw: String): String {
    val trimmed = raw.trim()
    return if (trimmed.length >= 2 && trimmed.first() == '"' && trimmed.last() == '"') {
        trimmed.substring(1, trimmed.length - 1)
    } else {
        trimmed
    }
}

/**
 * Discord user tokens are three dot-separated segments, and the first two are
 * base64 of things with a known shape: the account id (digits) and the issue
 * time (digits). This is a shape check, not authentication - it keeps arbitrary
 * alert text out of the credential store, and (1.11.63) it is also what tells a
 * truncated token from a rejected one, which the length-and-dots test could not.
 */
internal fun isDiscordTokenShape(token: String): Boolean {
    if (token.length < 50 || token.any { it.isWhitespace() }) return false
    val parts = token.split('.')
    if (parts.size != 3 || parts.any { it.isEmpty() }) return false
    val id = decodeBase64Segment(parts[0]) ?: return false
    val stamp = decodeBase64Segment(parts[1]) ?: return false
    return id.isNotEmpty() && id.all { it.isDigit() } && stamp.all { it.isDigit() }
}

/** A token segment as text, padded back to a multiple of four. */
private fun decodeBase64Segment(segment: String): String? = runCatching {
    val padded = segment + "=".repeat((4 - segment.length % 4) % 4)
    String(android.util.Base64.decode(padded, android.util.Base64.URL_SAFE), Charsets.UTF_8)
}.getOrNull()

private val WEBVIEW_VERSION_TOKEN = Regex("""Version/\d+(\.\d+)*\s*""")

/**
 * Used only if the platform hands us a user agent we don't recognise, so that a
 * blank login page can never be the outcome of the string being unparseable.
 */
private const val FALLBACK_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; SM-S921U; Build/UP1A.231005.007) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0.0.0 Mobile Safari/537.36"

/**
 * Strips the two tokens that mark a user agent as coming from a WebView.
 *
 * Discord's parser reads the `; wv` and `Version/4.0` pair as "Android Browser
 * 4.0" — something it dropped support for years ago — and serves a shell that
 * never renders the login form, leaving the screen blank. Confirmed on a Galaxy
 * S22, where the page logs `WebRTC is not supported on Android Browser 4.0` and
 * then paints nothing. Kizzy hit the same wall and read it as a Motorola quirk
 * (dead8309/Kizzy#345), but the offending tokens are in every Android WebView's
 * user agent; only Discord's tolerance for them has changed.
 *
 * Editing the platform string rather than substituting a constant keeps the
 * real device and the real Chrome version in there, so this doesn't rot into
 * claiming to be a two-year-old browser the next time Discord raises the floor.
 */
internal fun browserUserAgent(platformUserAgent: String?): String {
    val stripped = platformUserAgent
        ?.replace("; wv", "")
        ?.replace(WEBVIEW_VERSION_TOKEN, "")
        ?.replace("  ", " ")
        ?.trim()
    return stripped?.takeIf { it.contains("Chrome/") } ?: FALLBACK_USER_AGENT
}

/**
 * True once the page has left the sign-in flow, which is the point the token is
 * in `localStorage` and worth reading. Deliberately not a match on one path:
 * a completed login lands on `/app` or `/channels/@me` depending on how the
 * session was established, and matching the wrong one means a sign-in that
 * appears to succeed and then does nothing.
 */
private fun isSignedIn(url: String?): Boolean =
    url != null &&
        url.startsWith("https://discord.com/") &&
        !url.contains("/login") &&
        !url.contains("/register")

/**
 * In-app Discord sign-in for Rich Presence.
 *
 * Loads discord.com/login and lets the real page handle authentication — 2FA,
 * passkeys, the lot. Once the page leaves the sign-in flow this starts lifting
 * the session token out of it, handing it to [onTokenCaptured] once.
 *
 * There is no OAuth scope that lets a third party set a user's presence, so the
 * account's own token is the only credential that can do this. It goes straight
 * into the encrypted [AuthStore] and is never sent anywhere but Discord.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DiscordLoginScreen(
    onTokenCaptured: (token: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                // Not cosmetic, and not redundant with the modifier above.
                // A WebView whose LayoutParams height is WRAP_CONTENT — which is
                // what Compose hands a bare view — makes Chromium set
                // force_zero_layout_height, so the *layout* viewport becomes 0
                // while the visual one stays correct. Discord sizes its entire
                // client off a `height: 100%` chain, so every box in it collapses
                // and the login form lays out to nothing: a fully populated DOM
                // that paints an empty screen, with no CSS able to fix it. The
                // YouTube login next door survives the same quirk only because
                // that page is ordinary document flow.
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )

                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.userAgentString = browserUserAgent(settings.userAgentString)

                var captured = false
                var attempts = 0

                fun harvestToken() {
                    if (captured) return
                    if (attempts >= MAX_TOKEN_ATTEMPTS) {
                        // The URL it gave up on, so the next log says whether
                        // the client never left the sign-in flow or left it
                        // and simply never wrote the key (1.11.66).
                        TrackLog.w(
                            "Discord",
                            "no token in localStorage after $attempts tries " +
                                "(last url=${webView?.url ?: "none"})",
                            about = null,
                        )
                        return
                    }
                    attempts++
                    evaluateJavascript(TOKEN_SNIPPET, null)
                }

                webViewClient = object : WebViewClient() {
                    @Deprecated("Deprecated in Java")
                    override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                        if (!isAllowedDiscordWebUrl(url)) return true
                        if (isSignedIn(url)) harvestToken()
                        return false
                    }

                    /**
                     * The one hook that also fires for `pushState`. Discord's
                     * client routes itself from the login form to the app without
                     * a real navigation, so [shouldOverrideUrlLoading] alone can
                     * miss the moment the token appears — and which URL it lands
                     * on differs between `/app` and `/channels/@me` depending on
                     * how the session was established.
                     */
                    override fun doUpdateVisitedHistory(
                        view: WebView?,
                        url: String?,
                        isReload: Boolean,
                    ) {
                        if (isAllowedDiscordWebUrl(url) && isSignedIn(url)) harvestToken()
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        canGoBack = view?.canGoBack() == true
                        if (isAllowedDiscordWebUrl(url) && isSignedIn(url)) harvestToken()
                    }
                }

                webChromeClient = object : QuietWebChromeClient() {
                    override fun onJsAlert(
                        view: WebView,
                        url: String,
                        message: String,
                        result: JsResult,
                    ): Boolean {
                        result.confirm()
                        if (captured) return true
                        // Any page can call alert(). Only a Discord page, and
                        // only a token-shaped payload, may be captured.
                        val candidate = normalizeDiscordToken(message)
                        if (!isAllowedDiscordWebUrl(view.url) || !isDiscordTokenShape(candidate)) {
                            view.postDelayed({ harvestToken() }, TOKEN_RETRY_MS)
                            return true
                        }

                        val token = candidate.takeUnless {
                            it.isBlank() || it == "null" || it == "undefined"
                        }
                        if (token == null) {
                            // Client still booting — the key isn't written yet.
                            // Said once every eight reads rather than on each,
                            // so a slow boot does not flood the log while a
                            // wrong host or an empty key still shows up.
                            if (attempts % 8 == 0) {
                                TrackLog.d(
                                    "Discord",
                                    "token read $attempts: " +
                                        (if (candidate.isBlank()) "localStorage.token empty" else "not token-shaped") +
                                        " at url=${view.url ?: "none"}",
                                    about = null,
                                )
                            }
                            view.postDelayed({ harvestToken() }, TOKEN_RETRY_MS)
                            return true
                        }

                        captured = true
                        // Length and the last four characters only (1.11.63):
                        // a truncated or re-quoted value can be told from a
                        // rejected one without the token ever reaching the log.
                        TrackLog.d(
                            "Discord",
                            "token captured after $attempts read(s): " +
                                "len=${token.length} tail=${token.takeLast(4)}",
                            about = null,
                        )
                        // Hide before handing the token over, so the Discord
                        // client we're sitting on doesn't flash up as the
                        // overlay tears down.
                        view.visibility = View.GONE
                        // Asked of REST before the gateway is, and only the
                        // status code is kept (1.11.63). A 200 means Discord
                        // accepts the credential and a later 4004 is about the
                        // identify itself; a 401 means the token is the thing
                        // that is wrong. Without this the two look identical in
                        // the log, which is what made a chopped token and a
                        // revoked one impossible to tell apart.
                        checkTokenAgainstRest(token)
                        onTokenCaptured(token)
                        return true
                    }
                }

                webView = this
                loadUrl("https://discord.com/login")
            }
        },
    )

    BackHandler(enabled = canGoBack) {
        webView?.goBack()
    }
}
