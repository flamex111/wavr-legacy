package com.music.bitchord.data.canvas

import android.content.Context
import com.music.bitchord.data.DebugLog as Log
import com.music.bitchord.data.Http
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.spotify.connect.auth.SpotifyAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64

/**
 * The bearer token behind Spotify's own web player, minted from the
 * listener's session cookie ([AppSettings.spotifySpdcToken]) rather than an
 * app credential — there is no public API for a track's Canvas, so this walks
 * the same door the web player itself uses to fetch one.
 *
 * Minting is [SpotifyAuth]: the web player's own `/api/token` endpoint, signed
 * with the TOTP it publishes, from the stored cookie. Three plain HTTPS GETs
 * on the IO dispatcher, about half a second, no WebView and no main-thread
 * hop — which is what lets Connect open its dealer on a cold start instead of
 * losing the race with a page load.
 *
 * Call [init] once at process start, same as [CanvasCache] and the other
 * app-scoped singletons.
 */

/** The canvas harvest may only run on Spotify's own player hosts. */
internal fun isAllowedSpotifyWebUrl(url: String?): Boolean {
    val host = runCatching { java.net.URI(url ?: return false).host?.lowercase() }.getOrNull() ?: return false
    return host == "open.spotify.com" || host == "accounts.spotify.com" || host.endsWith(".spotify.com")
}

object SpotifyToken {

    private const val TAG = "SpotifyToken"
    private const val DEFAULT_TOKEN_LIFETIME_MS = 3_600_000L

    /** Short enough that a mint attempted before the network is up recovers on its own. */
    private const val MINT_FAILURE_BACKOFF_MS = 15_000L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val harvestMutex = Mutex()

    @Volatile private var appContext: Context? = null

    @Volatile private var cachedBearer: String? = null
    @Volatile private var accessTokenExpiresAtMs = 0L
    @Volatile private var cachedClientId: String? = null

    /** Last failed mint, so a dead cookie is not re-minted on every track. */
    @Volatile private var lastMintFailureAtMs = 0L

    @Volatile private var cachedSession: SessionInfo? = null
    @Volatile private var cachedClientToken: String? = null
    @Volatile private var clientTokenExpiresAtMs = 0L

    private data class SessionInfo(val clientVersion: String, val deviceId: String)

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun invalidate() {
        cachedBearer = null
        accessTokenExpiresAtMs = 0L
        cachedClientId = null
        cachedClientToken = null
        clientTokenExpiresAtMs = 0L
    }

    /**
     * The bearer already minted for this process, or null when there is none or
     * it is inside the refresh margin. No network: callers that only need to
     * know whether a token is in hand (Connect's status, the provider's cache
     * check) use this instead of paying for a mint.
     */
    @Synchronized
    fun cachedAccessToken(): String? {
        val token = cachedBearer ?: return null
        return token.takeIf { System.currentTimeMillis() < accessTokenExpiresAtMs - 30_000 }
    }

    /** Keeps a bearer another caller minted, so the next call needs no network. */
    @Synchronized
    fun remember(token: String, expiresAtMs: Long, clientId: String? = null) {
        cachedBearer = token
        val now = System.currentTimeMillis()
        accessTokenExpiresAtMs = if (expiresAtMs > now) expiresAtMs else now + DEFAULT_TOKEN_LIFETIME_MS
        clientId?.takeIf { it.isNotBlank() }?.let { cachedClientId = it }
    }

    /**
     * The current bearer token, or null when there is no cookie to mint one
     * from, [init] was never called, or the mint failed. Cached until shortly
     * before it expires so a skip through a queue doesn't pay for this per
     * track.
     */
    suspend fun accessToken(): String? {
        val cookie = AppSettings.spotifySpdcToken.value
        if (cookie.isBlank()) return null
        if (appContext == null) {
            Log.w(TAG, "SpotifyToken.init was never called")
            return null
        }

        val now = System.currentTimeMillis()
        cachedBearer?.let { if (now < accessTokenExpiresAtMs - 30_000) return it }

        val minted = harvestMutex.withLock {
            val stillNow = System.currentTimeMillis()
            cachedBearer?.let { if (stillNow < accessTokenExpiresAtMs - 30_000) return@withLock it }
            // Silent renew, not a login loop: a failed mint (expired cookie, no
            // network) backs off briefly instead of minting for every track in
            // the queue. The stored cookie itself is long-lived; the bearer is
            // re-minted from it without the listener seeing a sign-in again.
            if (stillNow - lastMintFailureAtMs < MINT_FAILURE_BACKOFF_MS) {
                return@withLock null
            }

            val token = runCatching {
                withContext(Dispatchers.IO) { SpotifyAuth.fetchAccessToken(cookie) }
            }.getOrNull()?.getOrNull()
            if (token == null) {
                lastMintFailureAtMs = System.currentTimeMillis()
                Log.w(TAG, "token mint failed")
                return@withLock null
            }
            lastMintFailureAtMs = 0L
            val expiresAt = token.accessTokenExpirationTimestampMs
                .takeIf { it > System.currentTimeMillis() }
                ?: (System.currentTimeMillis() + DEFAULT_TOKEN_LIFETIME_MS)
            cachedBearer = token.accessToken
            accessTokenExpiresAtMs = expiresAt
            token.clientId.takeIf { it.isNotBlank() }?.let { cachedClientId = it }
            Log.d(TAG, "minted access token, good until ${java.util.Date(expiresAt)}")
            token.accessToken
        }
        // A fresh bearer is the one thing Connect waits for; tell it now rather
        // than leaving the dealer to wait for a timer that never comes.
        if (minted != null) {
            runCatching { com.music.bitchord.data.spotify.connect.SpotifyConnect.onTokenAvailable() }
        }
        return minted
    }

    /**
     * The second header these endpoints have started demanding alongside the
     * bearer token — api.spotify.com and spclient both turn away a request
     * that only carries [accessToken] with a 429. Best-effort: a caller with
     * no client token just sends the bearer alone and takes whatever the
     * endpoint does with that. Requires [accessToken] to have already
     * succeeded once, since the client id it needs comes off that response.
     */
    @Synchronized
    fun clientToken(): String? {
        val now = System.currentTimeMillis()
        cachedClientToken?.let { if (now < clientTokenExpiresAtMs - 30_000) return it }

        val clientId = cachedClientId
        if (clientId == null) {
            Log.w(TAG, "no client id yet (access token not minted); skipping client token")
            return null
        }
        val session = session() ?: return null

        val payload = buildJsonObject {
            putJsonObject("client_data") {
                put("client_version", session.clientVersion)
                put("client_id", clientId)
                putJsonObject("js_sdk_data") {
                    put("device_brand", "unknown")
                    put("device_model", "unknown")
                    put("os", "android")
                    put("os_version", android.os.Build.VERSION.RELEASE.orEmpty())
                    put("device_id", session.deviceId)
                    put("device_type", "smartphone")
                }
            }
        }

        // The ByteArray overload, deliberately: the String overload of
        // toRequestBody rewrites a charset-less MediaType to
        // "application/json; charset=utf-8", and clienttoken 400s on that
        // exact header rather than the bare "application/json" the real web
        // player sends.
        val request = Request.Builder()
            .url("https://clienttoken.spotify.com/v1/clienttoken")
            .post(payload.toString().toByteArray(Charsets.UTF_8).toRequestBody("application/json".toMediaType()))
            .header("Accept", "application/json")
            .header("User-Agent", CANVAS_UA)
            .build()

        var lastCode = -1
        val body = runCatching {
            Http.client.newCall(request).execute().use { response ->
                lastCode = response.code
                if (response.isSuccessful) response.body?.string() else null
            }
        }.onFailure { Log.w(TAG, "client-token request threw: ${it.message}") }.getOrNull()
        if (body == null) {
            Log.w(TAG, "client-token request failed, http $lastCode")
            return null
        }

        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        if (root == null) {
            Log.w(TAG, "client-token response wasn't JSON")
            return null
        }
        val responseType = root["response_type"]?.jsonPrimitive?.contentOrNull
        if (responseType != "RESPONSE_GRANTED_TOKEN_RESPONSE") {
            Log.w(TAG, "client-token request rejected: $responseType")
            return null
        }
        val granted = root["granted_token"]?.jsonObject
        val token = granted?.get("token")?.jsonPrimitive?.contentOrNull
        if (token == null) {
            Log.w(TAG, "client-token response had no granted_token.token")
            return null
        }
        val ttlSeconds = granted["expires_after_seconds"]?.jsonPrimitive?.contentOrNull
            ?.toLongOrNull() ?: 3600L

        cachedClientToken = token
        clientTokenExpiresAtMs = now + ttlSeconds * 1000
        Log.d(TAG, "minted client token, good for ${ttlSeconds}s")
        return token
    }

    /**
     * [SessionInfo.clientVersion] and [SessionInfo.deviceId] both come off the
     * plain, unauthenticated web player page — the client version from a JSON
     * blob it embeds for itself, the device id from the `sp_t` cookie it hands
     * out to every visitor. Fetched once and held for the process: neither
     * changes inside a session.
     */
    private fun session(): SessionInfo? {
        cachedSession?.let { return it }

        val request = Request.Builder()
            .url("https://open.spotify.com")
            .header("User-Agent", CANVAS_UA)
            .build()
        val (html, deviceId) = runCatching {
            Http.client.newCall(request).execute().use { response ->
                val body = response.body?.string()
                val spT = response.headers("Set-Cookie").firstNotNullOfOrNull { header ->
                    Regex("""sp_t=([^;]+)""").find(header)?.groupValues?.get(1)
                }
                body to spT
            }
        }.getOrNull() ?: (null to null)
        if (html == null) {
            Log.w(TAG, "couldn't load the web player page for session info")
            return null
        }

        val configB64 = Regex("""<script id="appServerConfig" type="text/plain">([^<]+)</script>""")
            .find(html)?.groupValues?.get(1)
        if (configB64 == null) {
            Log.w(TAG, "web player page had no appServerConfig block")
            return null
        }
        val clientVersion = runCatching {
            val configJson = String(Base64.getDecoder().decode(configB64), Charsets.UTF_8)
            json.parseToJsonElement(configJson).jsonObject["clientVersion"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        if (clientVersion == null) {
            Log.w(TAG, "appServerConfig had no clientVersion")
            return null
        }

        val session = SessionInfo(clientVersion, deviceId ?: java.util.UUID.randomUUID().toString())
        cachedSession = session
        return session
    }
}
