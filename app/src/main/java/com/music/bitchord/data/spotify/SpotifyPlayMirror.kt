package com.music.bitchord.data.spotify

import android.annotation.SuppressLint
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import com.music.bitchord.data.DebugLog as Log
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.web.QuietWebChromeClient

/**
 * Play-count mirroring, the Spotishit mechanism reimplemented (Spotishit by
 * obeliskbots, AGPL-3.0 — idea credited, no code copied): while wavr plays
 * a track, a hidden Spotify Web Player plays the same track muted, so
 * Spotify's own player registers the listen on the account.
 *
 * Honest limits, also stated in the settings UI: this is mirroring, not a
 * guarantee. wavr cannot prove Spotify counted any given play (the web
 * player may refuse, throttle, or require interaction), and Spotify's
 * terms may treat automated playback as misuse. It only runs when the
 * listener leaves [AppSettings.spotifyPlayCountMirror] on, only for tracks
 * that carry a Spotify id, and it never touches wavr's own audio.
 */
object SpotifyPlayMirror {
    private const val TAG = "SpotifyPlayMirror"

    @Volatile private var appContext: Context? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    /** How often the page is asked what it is doing. */
    private const val PROBE_INTERVAL_MS = 5_000L
    private var webView: WebView? = null
    private var mirroredTrackId: String? = null
    private var wantPlaying = false
    private var mirroredPositionMs = 0L

    /** The page's own clock, as last probed. -1 means it has no media element yet. */
    private var pagePositionMs = -1L
    private var lastPagePositionMs = -1L
    private var pageDurationMs = 0L
    private var pagePaused = true
    private var pageUri: String? = null
    private var pageAdShowing = false
    private var adSinceMs = 0L
    private var lastAlignAtMs = 0L
    private var startsForTrack = 0
    /** Whether this track's page has already been reported as loaded-but-not-playing. */
    private var reportedNoStart = false
    private var probe: Runnable? = null

    /**
     * What the mirror is actually doing, so the screen can say it instead of
     * showing a switch that is on while nothing happens.
     */
    enum class State { OFF, NEEDS_LOGIN, READY, COUNTING }

    /**
     * True while the muted page holds the account's playback for wavr's song.
     * Read by Connect (Spotishit's PlayCountMirror.holds, same contract): while
     * this is true the Connect device stays registered but does not claim the
     * active slot, so the page device and the Connect device never fight over
     * it. Without this wiring the page looked like a foreign takeover and
     * wavr paused itself - the 1.11.60 device log.
     */
    @Volatile
    var holds: Boolean = false
        private set

    private fun setHolds(value: Boolean) {
        if (holds == value) return
        holds = value
        com.music.bitchord.data.spotify.connect.SpotifyConnect.onMirrorChanged()
    }

    private val _state = MutableStateFlow(State.OFF)
    val state: StateFlow<State> = _state.asStateFlow()

    fun init(context: Context) {
        appContext = context.applicationContext
        refreshState()
        // The stored cookie and the toggle are read off disk after this runs,
        // so the state computed just above said "needs login" to a listener who
        // was signed in, and only a track change ever corrected it. Watching
        // both settings is what keeps the line under the switch true on its
        // own — including the moment a login lands.
        if (!watchingSettings) {
            watchingSettings = true
            CoroutineScope(Dispatchers.Main.immediate).launch {
                combine(
                    AppSettings.spotifySpdcToken,
                    AppSettings.spotifyPlayCountMirror,
                ) { _, _ -> Unit }.collect { refreshState() }
            }
        }
    }

    @Volatile private var watchingSettings = false

    private fun refreshState() {
        _state.value = when {
            !AppSettings.spotifyPlayCountMirror.value -> State.OFF
            AppSettings.spotifySpdcToken.value.isBlank() -> State.NEEDS_LOGIN
            mirroredTrackId != null && wantPlaying -> State.COUNTING
            else -> State.READY
        }
    }

    /**
     * The track now current in wavr. [spotifyId] null (a YouTube/local row)
     * stops the mirror rather than leaving the previous song counting.
     */
    fun onTrackCurrent(spotifyId: String?, isPlaying: Boolean, positionMs: Long = 0L) {
        // WebView lives on the main thread, whoever noticed the track change.
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { onTrackCurrent(spotifyId, isPlaying, positionMs) }
            return
        }
        val skip = PlayCountRules.skipReason(
            enabled = AppSettings.spotifyPlayCountMirror.value,
            signedIn = AppSettings.spotifySpdcToken.value.isNotBlank(),
            trackId = spotifyId,
            supported = appContext != null,
        )
        if (skip != null) {
            // Named, not a bare false: a toggle that is on while the mirror
            // cannot run was the state Kris was left in.
            Log.d(TAG, "mirror skipped: $skip")
            stop()
            return
        }
        mirroredPositionMs = positionMs
        wantPlaying = isPlaying
        if (spotifyId == mirroredTrackId && webView != null) {
            applyPlayState()
            return
        }
        if (spotifyId != mirroredTrackId) {
            startsForTrack = 0
            reportedNoStart = false
        }
        mirroredTrackId = spotifyId
        if (startsForTrack >= PlayCountRules.MAX_STARTS) {
            // The page has refused this track every time it was asked. Asking
            // again is a loop that costs the listener battery and shows them
            // nothing, so the mirror gives this track up and says so.
            Log.w(TAG, "mirror gave up on spotify:track:$spotifyId after $startsForTrack starts")
            stop()
            return
        }
        startsForTrack++
        val view = ensureWebView() ?: return
        setHolds(true)
        Log.d(TAG, "mirror track synced: spotify:track:$spotifyId at ${positionMs}ms device=${android.os.Build.MODEL} (muted web player, best-effort; Connect device-name rewrite not in this build)")
        Log.d(TAG, "mirror page started for spotify:track:$spotifyId")
        lastAlignAtMs = 0L
        adSinceMs = 0L
        startProbe()
        refreshState()
        view.loadUrl("https://open.spotify.com/track/$spotifyId")
    }

    fun onPlayingChanged(isPlaying: Boolean) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { onPlayingChanged(isPlaying) }
            return
        }
        wantPlaying = isPlaying
        refreshState()
        if (mirroredTrackId != null) applyPlayState()
    }

    fun stop() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { stop() }
            return
        }
        mirroredTrackId = null
        wantPlaying = false
        setHolds(false)
        startsForTrack = 0
        stopProbe()
        refreshState()
        val view = webView ?: return
        runCatching {
            view.evaluateJavascript(PAUSE_SCRIPT, null)
        }
    }

    private fun enabled(): Boolean =
        AppSettings.spotifyPlayCountMirror.value &&
            AppSettings.spotifySpdcToken.value.isNotBlank()

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebView(): WebView? {
        webView?.let { return it }
        val context = appContext ?: return null
        val cookie = AppSettings.spotifySpdcToken.value
        if (cookie.isBlank()) return null
        val key = AppSettings.spotifySpKey.value
        val cookies = CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setCookie(
                "https://open.spotify.com/",
                "sp_dc=$cookie; Domain=.spotify.com; Path=/; Secure",
            )
            // The other half of the session. sp_dc alone is accepted only while
            // the pair agrees; sending both is what a rotated login needs.
            if (key.isNotBlank()) {
                setCookie(
                    "https://open.spotify.com/",
                    "sp_key=$key; Domain=.spotify.com; Path=/; Secure",
                )
            }
            flush()
        }
        return HiddenWebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // Media must be allowed to start without a tap, or the mirror
            // would sit paused forever; the page mutes itself instead.
            settings.mediaPlaybackRequiresUserGesture = false
            // The Web Player is offered to desktop browsers. Asked for as an
            // Android app it answers with "open the app" instead of a player,
            // which is one more way this feature can do nothing silently.
            settings.userAgentString = DESKTOP_USER_AGENT
            cookies.setAcceptThirdPartyCookies(this, true)
            webChromeClient = object : QuietWebChromeClient() {
                /**
                 * Spotify's audio is Widevine-protected, and the base client
                 * denies every permission request. Without this the page loads,
                 * shows the track, and never produces a counted play.
                 */
                override fun onPermissionRequest(request: android.webkit.PermissionRequest) {
                    val allowed = request.resources
                        .filter { it == android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
                    if (allowed.isEmpty()) request.deny() else request.grant(allowed.toTypedArray())
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    if (url?.contains("open.spotify.com/track/") == true) {
                        Log.d(TAG, "mirror page ready: $mirroredTrackId")
                        applyPlayState()
                        if (mirroredPositionMs > 1_500L) {
                            view.evaluateJavascript(
                                "(function(){document.querySelectorAll('audio,video').forEach(function(m){try{m.currentTime=${mirroredPositionMs / 1000.0};}catch(e){}});})();",
                                null,
                            )
                        }
                    }
                }
            }
            // Keeps the page's timers and its media pipeline running while it
            // is not on screen.
            onResume()
            resumeTimers()
            webView = this
        }
    }

    /**
     * A WebView Chromium treats as on screen.
     *
     * A `visibility = GONE` WebView, and one that was never attached to a
     * window at all, has its renderer suspended: timers are throttled and media
     * never starts. That is what the mirror used to be, and why its page sat
     * there and played nothing while Spotify recorded no listen. Spotishit's
     * play-count page reports itself visible for exactly this reason (behaviour
     * ported, no code copied).
     *
     * Deliberately not added to the app's view tree: it cannot cover the screen
     * or eat a tap, which is the lesson from the white challenge band.
     */
    private class HiddenWebView(context: Context) : WebView(context) {
        init {
            super.onWindowVisibilityChanged(View.VISIBLE)
        }

        override fun getVisibility(): Int = View.VISIBLE

        override fun getWindowVisibility(): Int = View.VISIBLE

        override fun onWindowVisibilityChanged(visibility: Int) {
            super.onWindowVisibilityChanged(View.VISIBLE)
        }
    }

    /** The desktop user agent the Web Player expects. */
    private const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /**
     * Watches the page while it is mirroring: an ad, a restart, drift, or the
     * page moving on to a track nobody asked for. Spotishit's rules, ported
     * (Spotishit by obeliskbots, AGPL-3.0 - behaviour, not code).
     */
    private fun startProbe() {
        if (probe != null) return
        val runnable = object : Runnable {
            override fun run() {
                if (mirroredTrackId == null || webView == null) {
                    probe = null
                    return
                }
                readPageState()
                mainHandler.postDelayed(this, PROBE_INTERVAL_MS)
            }
        }
        probe = runnable
        mainHandler.postDelayed(runnable, PROBE_INTERVAL_MS)
    }

    private fun stopProbe() {
        probe?.let { mainHandler.removeCallbacks(it) }
        probe = null
    }

    private fun readPageState() {
        val view = webView ?: return
        runCatching {
            view.evaluateJavascript(PROBE_SCRIPT) { raw ->
                val json = raw?.trim()?.removeSurrounding("\"")?.replace("\\\"", "\"")
                if (json.isNullOrBlank() || json == "null") return@evaluateJavascript
                runCatching {
                    val o = org.json.JSONObject(json)
                    val now = System.currentTimeMillis()
                    lastPagePositionMs = pagePositionMs
                    pagePositionMs = o.optLong("pos", -1L)
                    pageDurationMs = o.optLong("dur", 0L)
                    pagePaused = o.optBoolean("paused", true)
                    pageUri = o.optString("uri").takeIf { it.isNotBlank() && it != "null" }
                    pageAdShowing = o.optBoolean("ad", false)
                    applyPageRules(now)
                }.onFailure { Log.d(TAG, "mirror probe parse failed: ${it.message}") }
            }
        }.onFailure { Log.d(TAG, "mirror probe failed: ${it.message}") }
    }

    private fun applyPageRules(now: Long) {
        val trackId = mirroredTrackId ?: return
        val wantUri = "spotify:track:$trackId"
        if (pageAdShowing) {
            if (adSinceMs == 0L) {
                adSinceMs = now
                Log.d(TAG, "mirror waiting out an ad before aligning $wantUri")
            }
            if (PlayCountRules.waitForAd(adShowing = true, adSince = adSinceMs, now = now)) return
            adSinceMs = 0L
        } else {
            adSinceMs = 0L
        }
        // The page went on to another track by itself: stop it rather than let
        // it count something the listener is not hearing.
        if (PlayCountRules.wentOnByItself(
                pageUri = pageUri,
                wantUri = wantUri,
                ad = pageAdShowing,
                paused = pagePaused,
            )
        ) {
            Log.d(TAG, "mirror page went on by itself to ${pageUri}; pausing it")
            webView?.evaluateJavascript(PAUSE_SCRIPT, null)
            return
        }
        // Loaded, asked to play, still paused at the start: the Web Player
        // refused to start (a sign-in wall, a protected-media denial, or an
        // autoplay block). Say it once per track rather than leaving a switch
        // that reads "counting" while nothing plays.
        if (wantPlaying && pagePaused && pagePositionMs <= 0L && !reportedNoStart) {
            reportedNoStart = true
            Log.w(TAG, "mirror page is loaded but not playing; the Web Player did not start")
        }
        if (pagePositionMs < 0L || !wantPlaying) return
        val restarted = PlayCountRules.restarted(
            previousPositionMs = lastPagePositionMs,
            durationMs = pageDurationMs,
            positionMs = pagePositionMs,
        )
        val sinceAlign = if (lastAlignAtMs == 0L) Long.MAX_VALUE else now - lastAlignAtMs
        if (PlayCountRules.shouldAlign(pagePositionMs, mirroredPositionMs, sinceAlign)) {
            Log.d(
                TAG,
                "mirror realigning ${trackId}: page=${pagePositionMs}ms local=${mirroredPositionMs}ms" +
                    if (restarted) " (restarted)" else "",
            )
            seekPage(mirroredPositionMs)
            lastAlignAtMs = now
        }
    }

    private fun seekPage(positionMs: Long) {
        val view = webView ?: return
        runCatching {
            view.evaluateJavascript(
                "(function(){document.querySelectorAll('audio,video').forEach(function(m){" +
                    "try{m.currentTime=${positionMs / 1000.0};}catch(e){}});})();",
                null,
            )
        }
    }

    private fun applyPlayState() {
        val view = webView ?: return
        if (!enabled()) {
            stop()
            return
        }
        view.evaluateJavascript(if (wantPlaying) PLAY_SCRIPT else PAUSE_SCRIPT, null)
    }

    // Mute every media element and press the player's own play button.
    // Retried a few times: the web player builds its controls after load.
    private const val PLAY_SCRIPT = """
        (function () {
          var tries = 0;
          var attempt = function () {
            tries++;
            document.querySelectorAll('audio,video').forEach(function (m) {
              m.muted = true; m.volume = 0.001;
            });
            var btn = document.querySelector(
              'button[data-testid="play-button"], button[aria-label="Play"], ' +
              'button[aria-label^="Play "]'
            );
            if (btn) { btn.click(); return; }
            if (tries < 12) setTimeout(attempt, 1000);
          };
          attempt();
        })();
    """

    /** What the page is doing, as one JSON object. */
    private const val PROBE_SCRIPT = """
        (function () {
          var m = document.querySelector('audio,video');
          var a = document.querySelector('[data-testid="ad-indicator"], [aria-label="Advertisement"]');
          var link = document.querySelector('[data-testid="now-playing-widget"] a[href*="/track/"]');
          var uri = null;
          if (link) {
            var id = (link.getAttribute('href') || '').split('/track/')[1] || '';
            id = id.split('?')[0];
            if (id) uri = 'spotify:track:' + id;
          }
          return JSON.stringify({
            pos: m ? Math.round(m.currentTime * 1000) : -1,
            dur: (m && isFinite(m.duration)) ? Math.round(m.duration * 1000) : 0,
            paused: m ? m.paused : true,
            ad: !!a,
            uri: uri
          });
        })();
    """

    private const val PAUSE_SCRIPT = """
        (function () {
          document.querySelectorAll('audio,video').forEach(function (m) {
            m.muted = true; m.volume = 0.001; try { m.pause(); } catch (e) {}
          });
          var btn = document.querySelector(
            'button[data-testid="play-button"][aria-label="Pause"], ' +
            'button[aria-label="Pause"]'
          );
          if (btn) btn.click();
        })();
    """

    /**
     * The mirror's decisions, free of Android so they read as rules rather
     * than as conditionals buried in a WebView callback. Ported from
     * Spotishit's PlayCountRules (Spotishit by obeliskbots, AGPL-3.0): the
     * behaviour is theirs, the code is written for wavr.
     */
    object PlayCountRules {
        /** The page is moved to the player's position past this divergence. */
        const val DRIFT_MS = 3_000L

        /** Two alignments of the page are at least this far apart. */
        const val ALIGN_INTERVAL_MS = 10_000L

        /** How many times one track is started on the page before it is given up. */
        const val MAX_STARTS = 3

        /** A start waits at most this long for an advertisement to end. */
        const val AD_WAIT_MS = 120_000L

        /** Why a track is not mirrored, or null when it is. */
        fun skipReason(
            enabled: Boolean,
            signedIn: Boolean,
            trackId: String?,
            supported: Boolean,
        ): String? = when {
            !enabled -> "the switch is off"
            !supported -> "this device cannot host the page"
            !signedIn -> "not signed in to Spotify (sp_dc missing)"
            trackId.isNullOrBlank() -> "the row carries no Spotify track"
            else -> null
        }

        /** The page started the track again from the beginning. */
        fun restarted(previousPositionMs: Long, durationMs: Long, positionMs: Long): Boolean =
            durationMs > 0L && previousPositionMs >= durationMs - 5_000L && positionMs < 3_000L

        /** Whether the page should be moved to the player's position now. */
        fun shouldAlign(pageMs: Long, localMs: Long, sinceLastAlignMs: Long): Boolean =
            kotlin.math.abs(pageMs - localMs) > DRIFT_MS && sinceLastAlignMs >= ALIGN_INTERVAL_MS

        /**
         * The page plays a track other than the one asked for: it went on by
         * itself (its own track ended first, or Spotify continued with related
         * tracks), so it is paused rather than followed.
         */
        fun wentOnByItself(pageUri: String?, wantUri: String, ad: Boolean, paused: Boolean): Boolean =
            !ad && !paused && pageUri != null &&
                pageUri.startsWith("spotify:track:") && pageUri != wantUri

        /** Whether a start should wait instead of being sent again. */
        fun waitForAd(adShowing: Boolean, adSince: Long, now: Long): Boolean =
            adShowing && adSince > 0L && now - adSince < AD_WAIT_MS
    }
}
