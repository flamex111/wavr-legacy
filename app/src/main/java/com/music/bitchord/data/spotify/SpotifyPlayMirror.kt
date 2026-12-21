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
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import com.music.bitchord.data.TrackLog as Log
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

    /** A stopped mirror keeps its page this long before unloading it. */
    private const val IDLE_UNLOAD_MS = 180_000L
    private var webView: WebView? = null
    private var mirroredTrackId: String? = null
    private var wantPlaying = false
    private var mirroredPositionMs = 0L

    /** The page's own clock, as last probed. -1 means it has no media element yet. */
    private var pagePositionMs = -1L
    private var lastPagePositionMs = -1L
    private var pageDurationMs = 0L
    private var pagePaused = true
    private var pageBuffering = false
    /** Wall-clock time [pagePositionMs] was true at (page.js `timestamp`).
     *  The page reports positionAsOfTimestamp: an anchor that does NOT
     *  advance between player events. Spotishit extrapolates it
     *  (PlayCountPage.PageState.positionAt); wavr used the raw anchor, so
     *  the page looked stuck at 2-5s while it played, drift fired every
     *  align interval, and each seek restarted the page track - history
     *  registered, minutes never accumulated. */
    private var pageTimestampMs = 0L
    private var pageStateSeen = false
    /** No align/went-on reaction to our own commands until this time. */
    private var echoUntilMs = 0L
    private var alignsForTrack = 0
    private var lastSeekTargetMs = -1L
    private var lastSeekAtMs = 0L
    /** A seek restarted the page track: never seek this track again, let
     *  it play through so the listen actually counts. */
    private var seekRestartsTrack = false
    private var pageUri: String? = null
    private var pageAdShowing = false
    private var adSinceMs = 0L
    private var lastAlignAtMs = 0L
    private var startsForTrack = 0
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

    /** Page device ids seen this process (Spotishit PlayCountMirror.deviceIds). */
    @Volatile var deviceIds: Set<String> = emptySet(); private set
    @Volatile private var pageDeviceId: String? = null
    private var landed = false
    private var lastSkipReason: String? = null
    private var pageReady = false
    private var landCheck: Runnable? = null

    /** Blanks the kept page after a long idle (Spotishit: 3 minutes). */
    private var idleUnload: Runnable? = null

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
            // cannot run was the state Kris was left in. Once per reason:
            // the Connect tick calls this every second (Spotishit onLocal).
            if (skip != lastSkipReason) Log.d(TAG, "mirror skipped: $skip")
            lastSkipReason = skip
            if (mirroredTrackId != null) stop()
            return
        }
        lastSkipReason = null
        idleUnload?.let { mainHandler.removeCallbacks(it) }; idleUnload = null
        val wasPlaying = wantPlaying
        mirroredPositionMs = positionMs
        wantPlaying = isPlaying
        if (spotifyId == mirroredTrackId && webView != null) {
            // Spotishit onLocal tick (about once a second from the Connect
            // snapshot): the position stays fresh for alignment, a page
            // that became ready after the song started starts now, and
            // pause/resume only on a real transition - not a resume
            // command every second.
            if (isPlaying && !landed && startsForTrack == 0 && pageReady && pageDeviceId != null) {
                sendStart()
            } else if (isPlaying != wasPlaying) {
                applyPlayState()
            } else if (isPlaying) {
                maybeAlign()
            }
            refreshState()
            return
        }
        if (spotifyId != mirroredTrackId) {
            startsForTrack = 0
            alignsForTrack = 0
            seekRestartsTrack = false
            lastSeekTargetMs = -1L
            pageStateSeen = false
            pagePositionMs = -1L
            lastPagePositionMs = -1L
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
        val view = ensureWebView() ?: return
        // No setHolds here: holds starts in sendStart(), when the page
        // device actually exists. Claiming the hold before the page is
        // ready inactivated the Connect device with nothing to take the
        // slot (the 1.11.68 clusterActive=none symptom).
        Log.d(TAG, "mirror track synced: spotify:track:$spotifyId at ${positionMs}ms device=${appContext?.let { com.music.bitchord.data.spotify.connect.ConnectDeviceName.of(it) } ?: android.os.Build.MODEL} (muted web player)")
        Log.d(TAG, "mirror page started for spotify:track:$spotifyId")
        lastAlignAtMs = 0L
        adSinceMs = 0L
        startProbe()
        refreshState()
        landed = false
        if (pageDeviceId != null && pageReady) {
            sendStart()
        } else {
            // Also when the shell reported ready but no device id ever
            // arrived: reload the shell so registration runs again instead
            // of sitting dead (the old else-if left that state with no
            // start and no load, forever).
            pageReady = false
            pageDeviceId = null
            // Load the player shell (Spotishit /preferences, not /track/<id>):
            // page.js intercepts device registration and reports the device id,
            // then onPageDevice/onPageReady call sendStart(). No autoplay hope.
            view.loadUrl("https://open.spotify.com/preferences")
        }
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
        landed = false
        pageStateSeen = false
        alignsForTrack = 0
        seekRestartsTrack = false
        setHolds(false)
        startsForTrack = 0
        stopProbe()
        landCheck?.let { mainHandler.removeCallbacks(it) }; landCheck = null
        refreshState()
        val view = webView ?: return
        // Spotishit release: pause, keep the page and its device. Blanking
        // here forced a full shell reload + registration race on the next
        // track (every id-less row in between cost the next song its
        // start). The page is only unloaded after a long idle.
        runCatching { view.evaluateJavascript(PAUSE_SCRIPT, null) }
        idleUnload?.let { mainHandler.removeCallbacks(it) }
        val unload = Runnable {
            idleUnload = null
            if (mirroredTrackId == null) {
                pageReady = false
                pageDeviceId = null
                runCatching { webView?.loadUrl("about:blank") }
            }
        }
        idleUnload = unload
        mainHandler.postDelayed(unload, IDLE_UNLOAD_MS)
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
                "sp_dc=$cookie; Domain=.spotify.com; Path=/; Secure; HttpOnly; SameSite=Lax",
            )
            // The other half of the session. sp_dc alone is accepted only while
            // the pair agrees; sending both is what a rotated login needs.
            if (key.isNotBlank()) {
                setCookie(
                    "https://open.spotify.com/",
                    "sp_key=$key; Domain=.spotify.com; Path=/; Secure; HttpOnly; SameSite=Lax",
                )
            }
            flush()
        }
        return HiddenWebView(context).apply {
            // Never attached/drawn; HiddenWebView reports VISIBLE to Chromium.
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // Media must be allowed to start without a tap, or the mirror
            // would sit paused forever; it is muted in the page instead.
            settings.mediaPlaybackRequiresUserGesture = false
            settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
            settings.blockNetworkImage = true
            // The Web Player is offered to desktop browsers only
            // (Spotishit PlayCountPage): with the Android UA the page
            // never registers as the web/laptop device that counts the
            // play, and only wavr's smartphone Connect device shows in
            // Spotify. Same desktop UA the canvas/token paths already use.
            settings.userAgentString = com.music.bitchord.data.canvas.CANVAS_UA
            applyDesktopUaMetadata(this)
            cookies.setAcceptThirdPartyCookies(this, true)
            addJavascriptInterface(PageBridge(), "WavrPlayCount")
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) {
                    // Widevine protected media only; nothing else granted.
                    val allowed = request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
                    if (allowed.isEmpty()) request.deny() else request.grant(allowed.toTypedArray())
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    Log.d(TAG, "mirror shell loaded: $url")
                }
            }
            installPageScript(this, context)
            webView = this
        }
    }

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
                    // The probe reads the first media element in the DOM,
                    // which is not the player's clock (MSE/preview/ad
                    // elements share the page). Once page.js state has
                    // arrived it is the only position authority; the probe
                    // is a fallback for a page script that never ran, and
                    // it must never fight the state stream - two clocks
                    // alternating is what produced the realigning loop.
                    if (!pageStateSeen) {
                        lastPagePositionMs = pagePositionMs
                        pagePositionMs = o.optLong("pos", -1L)
                        pageTimestampMs = now
                        pageBuffering = false
                        pageDurationMs = o.optLong("dur", 0L)
                        pagePaused = o.optBoolean("paused", true)
                        pageUri = o.optString("uri").takeIf { it.isNotBlank() && it != "null" }
                        pageAdShowing = o.optBoolean("ad", false)
                    }
                    o.optString("device").takeIf { it.isNotBlank() && it != "null" }?.let { id ->
                        if (id != pageDeviceId) {
                            pageDeviceId = id
                            deviceIds = (deviceIds + id).let { if (it.size > 4) it.drop(it.size - 4).toSet() else it }
                            Log.d(TAG, "mirror page device ${id.take(8)}")
                            mirroredTrackId?.let { t -> if (wantPlaying) onTrackCurrent(t, true, mirroredPositionMs) }
                        }
                    }
                    if (!pageStateSeen) {
                        if (pageUri == "spotify:track:$mirroredTrackId" && !pagePaused) landed = true
                        applyPageRules(now)
                    }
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
        if (now < echoUntilMs) return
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
        // Alignment is decided on the local tick (maybeAlign, from
        // onTrackCurrent) like Spotishit's onLocal - never here. Page
        // callbacks carry an anchored position; reacting to them with a
        // seek is the restart loop this replaces.
    }

    /** Where the page stands now: anchor + elapsed while it plays. */
    private fun pagePositionAt(now: Long): Long {
        if (pagePositionMs < 0L) return -1L
        val extrapolated = if (pagePaused || pageBuffering || pageTimestampMs <= 0L) {
            pagePositionMs
        } else {
            pagePositionMs + (now - pageTimestampMs).coerceAtLeast(0L)
        }
        return if (pageDurationMs > 0L) extrapolated.coerceAtMost(pageDurationMs) else extrapolated
    }

    /**
     * Spotishit onLocal alignment, with two safety rails Spotishit does
     * not need because its position was already extrapolated: a seek
     * that visibly restarted the page track disables seeking for the
     * rest of the track, and aligns are capped per track. A page left
     * playing steadily is what Spotify counts; a page seeked every
     * 10 seconds never accumulates a counted listen.
     */
    private fun maybeAlign() {
        val trackId = mirroredTrackId ?: return
        if (!landed || !wantPlaying || pagePaused || pageBuffering || pageAdShowing) return
        if (pageUri != "spotify:track:$trackId") return
        val now = System.currentTimeMillis()
        if (now < echoUntilMs) return
        val pageMs = pagePositionAt(now)
        if (pageMs < 0L) return
        if (lastSeekTargetMs > 30_000L && pageMs < 5_000L && mirroredPositionMs > 30_000L &&
            now - lastSeekAtMs > PlayCountRules.ECHO_MS
        ) {
            if (!seekRestartsTrack) {
                seekRestartsTrack = true
                Log.w(
                    TAG,
                    "mirror seek restarted the page track (page=${pageMs}ms local=${mirroredPositionMs}ms); " +
                        "leaving it to play through so the listen counts",
                )
            }
            return
        }
        if (seekRestartsTrack || alignsForTrack >= PlayCountRules.MAX_ALIGNS) return
        val sinceAlign = if (lastAlignAtMs == 0L) Long.MAX_VALUE else now - lastAlignAtMs
        if (PlayCountRules.shouldAlign(pageMs, mirroredPositionMs, sinceAlign)) {
            Log.d(TAG, "mirror realigning $trackId: page=${pageMs}ms local=${mirroredPositionMs}ms")
            alignsForTrack++
            lastAlignAtMs = now
            seekPage(mirroredPositionMs)
        }
    }

    private fun seekPage(positionMs: Long) {
        lastSeekTargetMs = positionMs
        lastSeekAtMs = System.currentTimeMillis()
        echoUntilMs = lastSeekAtMs + PlayCountRules.ECHO_MS
        runPageCommand("seek", positionMs)
    }

    private fun runPageCommand(cmd: String, positionMs: Long? = null) {
        val view = webView ?: return
        if (!pageReady) return
        val arg = if (positionMs != null) "{cmd:'$cmd',positionMs:$positionMs}" else "{cmd:'$cmd'}"
        runCatching {
            view.evaluateJavascript("window.__wavrPlayCount && window.__wavrPlayCount.run($arg)", null)
        }
    }

    /** Spotishit sendStart + checkLanded: Connect command to page device,
     *  landed within LAND_MS or retry, max MAX_STARTS. */
    private fun sendStart() {
        val trackId = mirroredTrackId ?: return
        val device = pageDeviceId ?: return
        if (!wantPlaying || !pageReady) return
        if (startsForTrack >= PlayCountRules.MAX_STARTS) {
            Log.w(TAG, "mirror gave up on spotify:track:$trackId after $startsForTrack starts; plays in wavr only")
            runPageCommand("pause")
            setHolds(false)
            return
        }
        startsForTrack++
        landed = false
        echoUntilMs = System.currentTimeMillis() + PlayCountRules.ECHO_MS
        setHolds(true)
        runPageCommand("lowQuality")
        val positionMs = mirroredPositionMs
        Log.d(TAG, "mirror starting spotify:track:$trackId at ${positionMs}ms (try $startsForTrack)")
        Thread {
            val r = com.music.bitchord.data.spotify.connect.SpotifyConnect
                .playOnMirrorDevice(device, trackId, positionMs)
            Log.d(TAG, "mirror start on page device: ${r.isSuccess} ${r.message}")
            if (!r.isSuccess) {
                mainHandler.post {
                    if (mirroredTrackId == trackId && !landed) {
                        landCheck?.let { mainHandler.removeCallbacks(it) }
                        scheduleLandCheck(PlayCountRules.REFUSED_RETRY_MS)
                    }
                }
            }
        }.start()
        scheduleLandCheck(PlayCountRules.LAND_MS)
    }

    private fun scheduleLandCheck(delayMs: Long) {
        landCheck?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable { checkLanded() }
        landCheck = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun checkLanded() {
        val trackId = mirroredTrackId ?: return
        if (landed || !wantPlaying) return
        val now = System.currentTimeMillis()
        if (PlayCountRules.waitForAd(pageAdShowing, adSinceMs, now)) {
            scheduleLandCheck(PlayCountRules.LAND_MS)
            return
        }
        if (startsForTrack < PlayCountRules.MAX_STARTS) {
            Log.d(TAG, "mirror spotify:track:$trackId did not land; retrying")
            sendStart()
        } else {
            Log.w(TAG, "mirror spotify:track:$trackId did not land after $startsForTrack starts; plays in wavr only")
            runPageCommand("pause")
            setHolds(false)
        }
    }

    private fun onPageReady() {
        pageReady = true
        runPageCommand("lowQuality")
        if (mirroredTrackId != null && wantPlaying && !landed) sendStart()
    }

    private fun onPageDevice(id: String) {
        if (id == pageDeviceId) return
        pageDeviceId = id
        deviceIds = (deviceIds + id).let { if (it.size > 4) it.drop(it.size - 4).toSet() else it }
        Log.d(TAG, "mirror page device ${id.take(8)}")
        if (mirroredTrackId != null && wantPlaying && !landed) sendStart()
    }

    private fun onPageState(o: org.json.JSONObject) {
        val now = System.currentTimeMillis()
        pageStateSeen = true
        lastPagePositionMs = pagePositionAt(now)
        pagePositionMs = o.optLong("positionMs", -1L)
        pageTimestampMs = o.optLong("timestamp", now).takeIf { it > 0L } ?: now
        pageDurationMs = o.optLong("durationMs", 0L)
        pagePaused = o.optBoolean("paused", true)
        pageBuffering = o.optBoolean("buffering", false)
        pageUri = o.optString("uri").takeIf { it.isNotBlank() && it != "null" }
        pageAdShowing = o.optBoolean("ad", false)
        if (pageUri == "spotify:track:$mirroredTrackId" && !pagePaused) {
            if (!landed) Log.d(TAG, "mirror landed on spotify:track:$mirroredTrackId")
            landed = true
            landCheck?.let { mainHandler.removeCallbacks(it) }; landCheck = null
        }
        applyPageRules(now)
    }

    /** Bridge from page.js: window.WavrPlayCount.postMessage(json). */
    private class PageBridge {
        @JavascriptInterface
        fun postMessage(text: String) {
            mainHandler.post {
                runCatching {
                    val o = org.json.JSONObject(text)
                    when (o.optString("t")) {
                        "ready" -> onPageReady()
                        "device" -> o.optString("id").takeIf { it.isNotBlank() }?.let { onPageDevice(it) }
                        "state" -> onPageState(o)
                        "log", "error" -> Log.d(TAG, "mirror page: ${o.optString("m")}")
                    }
                }.onFailure { Log.d(TAG, "mirror bridge parse failed: ${it.message}") }
            }
        }
    }

    /**
     * Client-hints half of the desktop identity (Spotishit PlayCountPage):
     * platform Windows, not mobile. Reflection, like the document-start
     * install below, so an old WebView without the feature just keeps the
     * desktop UA string instead of crashing.
     */
    private fun applyDesktopUaMetadata(view: WebView) {
        runCatching {
            val feature = Class.forName("androidx.webkit.WebViewFeature")
            val supported = feature.getMethod("isFeatureSupported", String::class.java)
                .invoke(null, "USER_AGENT_METADATA") as Boolean
            if (!supported) return
            val brandClass = Class.forName("androidx.webkit.UserAgentMetadata\$BrandVersion")
            val brandCtor = brandClass.getConstructor(String::class.java, String::class.java)
            val brands = listOf(
                brandCtor.newInstance("Chromium", "122"),
                brandCtor.newInstance("Google Chrome", "122"),
                brandCtor.newInstance("Not(A:Brand", "24"),
            )
            val builderClass = Class.forName("androidx.webkit.UserAgentMetadata\$Builder")
            val builder = builderClass.getConstructor().newInstance()
            builderClass.getMethod("setBrandVersionList", List::class.java).invoke(builder, brands)
            builderClass.getMethod("setPlatform", String::class.java).invoke(builder, "Windows")
            builderClass.getMethod("setPlatformVersion", String::class.java).invoke(builder, "10.0.0")
            builderClass.getMethod("setArchitecture", String::class.java).invoke(builder, "x86")
            builderClass.getMethod("setBitness", Int::class.javaPrimitiveType).invoke(builder, 64)
            builderClass.getMethod("setMobile", Boolean::class.javaPrimitiveType).invoke(builder, false)
            builderClass.getMethod("setModel", String::class.java).invoke(builder, "")
            val metadata = builderClass.getMethod("build").invoke(builder)
            val compat = Class.forName("androidx.webkit.WebSettingsCompat")
            val metadataClass = Class.forName("androidx.webkit.UserAgentMetadata")
            compat.getMethod(
                "setUserAgentMetadata",
                android.webkit.WebSettings::class.java, metadataClass,
            ).invoke(null, view.settings, metadata)
        }.onFailure { Log.d(TAG, "mirror UA metadata skipped: ${it.message}") }
    }

    /**
     * Document-start injection via AndroidX WebKit when present on the
     * classpath/device; otherwise the script is evaluated on page start.
     * Reflection keeps this compiling whether or not androidx.webkit is a
     * declared dependency — push round: add the dependency if missing so
     * the document-start path is the one that runs.
     */
    private fun installPageScript(view: WebView, context: Context) {
        val script = runCatching {
            context.assets.open("playcount/page.js").bufferedReader().use { it.readText() }
        }.getOrDefault("")
            .replace(
                "__DEVICE_NAME__",
                com.music.bitchord.data.spotify.connect.ConnectDeviceName.of(context)
                    .replace("\\", "").replace("\"", ""),
            )
            .replace("__SHORT_ADS__", "1")
        if (script.isBlank()) {
            Log.w(TAG, "mirror page.js asset missing")
            return
        }
        val installed = runCatching {
            val compat = Class.forName("androidx.webkit.WebViewCompat")
            val feature = Class.forName("androidx.webkit.WebViewFeature")
            val supported = feature.getMethod("isFeatureSupported", String::class.java)
                .invoke(null, "DOCUMENT_START_SCRIPT") as Boolean
            if (!supported) return@runCatching false
            compat.getMethod(
                "addDocumentStartJavaScript",
                WebView::class.java, String::class.java, MutableSet::class.java,
            ).invoke(null, view, script, setOf("https://open.spotify.com"))
            true
        }.getOrDefault(false)
        Log.d(TAG, "mirror page script document-start=$installed")
        if (!installed) {
            // Fallback: inject as early as the client allows. Registration may
            // race; page.js also reports device from the device list after 15s.
            val previous = view.webViewClient
            view.webViewClient = object : WebViewClient() {
                override fun onPageStarted(v: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    if (url?.contains("open.spotify.com") == true) v.evaluateJavascript(script, null)
                    previous?.onPageStarted(v, url, favicon)
                }
                override fun onPageFinished(v: WebView, url: String?) {
                    previous?.onPageFinished(v, url)
                }
            }
        }
    }

    /**
     * Never attached to a window, never drawn — but Chromium is told it is
     * visible, otherwise the renderer suspends and media never starts
     * (Spotishit HiddenWebView, same contract).
     */
    private class HiddenWebView(context: Context) : WebView(context) {
        init { super.onWindowVisibilityChanged(View.VISIBLE) }
        override fun getVisibility(): Int = View.VISIBLE
        override fun getWindowVisibility(): Int = View.VISIBLE
        override fun onWindowVisibilityChanged(visibility: Int) {
            super.onWindowVisibilityChanged(View.VISIBLE)
        }
    }

    private fun applyPlayState() {
        val view = webView ?: return
        if (!enabled()) {
            stop()
            return
        }
        // App pause -> page pause; resume -> page resume (page.js player API).
        echoUntilMs = System.currentTimeMillis() + PlayCountRules.ECHO_MS
        runPageCommand(if (wantPlaying) "resume" else "pause")
    }

    // Mute every media element and press the player's own play button.
    // Retried a few times: the web player builds its controls after load.
    private const val PLAY_SCRIPT = """
        (function () {
          var tries = 0;
          var attempt = function () {
            tries++;
            document.querySelectorAll('audio,video').forEach(function (m) {
              m.muted = true; m.volume = 0;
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
            uri: uri,
            device: (function(){ try {
              var raw = localStorage.getItem('connect-device-id') || '';
              return raw || null;
            } catch(e){ return null; } })()
          });
        })();
    """

    private const val PAUSE_SCRIPT = """
        (function () {
          document.querySelectorAll('audio,video').forEach(function (m) {
            m.muted = true; m.volume = 0; try { m.pause(); } catch (e) {}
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

        /** Answers to a command sent to the page are expected within this
         *  time (Spotishit PlayCountRules.ECHO_MS): no alignment reaction
         *  to our own start/seek/resume echoes. */
        const val ECHO_MS = 2_500L

        /** Align seeks allowed per track. Past this the page is left to
         *  play steadily - steady play is what counts, not sync. */
        const val MAX_ALIGNS = 4

        /** A start must land on the page within this long, else retry. */
        const val LAND_MS = 9_000L

        /** A refused start is retried after this long. */
        const val REFUSED_RETRY_MS = 2_500L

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
