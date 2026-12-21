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
    /** No align/went-on reaction to our own commands until this time. */
    private var echoUntilMs = 0L
    private var alignsForTrack = 0
    private var lastSeekTargetMs = -1L
    private var lastSeekAtMs = 0L
    /** A seek restarted the page track: never seek this track again, let
     *  it play through so the listen actually counts. */
    private var seekRestartsTrack = false
    private var pageUri: String? = null
    /** Whether the page is Spotify Connect's active device (page.js `active`);
     *  null until the page reports it. Spotishit only counts a start as landed
     *  while the page device is not inactive: a state report from a page that
     *  is not the active device is not this song playing, and seeking such a
     *  page just reloads the track from the start. wavr ignored `active`, so
     *  it landed and aligned on a page that held nothing. */
    private var pageActive: Boolean? = null
    /** When the current track landed on the page; alignment waits out a
     *  settle window after this (see maybeAlign). */
    private var landedAtMs = 0L
    /** Wall-clock time [mirroredPositionMs] was sampled, so a resume only
     *  seeks the page when the local position it would seek to is fresh. */
    private var mirroredPositionAtMs = 0L
    /** Debounced start (Spotishit queueStart): fast skips reach the page as
     *  one start for the track that stays, not a start per skipped track. */
    private var pendingStart: Runnable? = null
    private var pageAdShowing = false
    private var adSinceMs = 0L
    /** Last resume sent to a paused advertisement item on the page. */
    private var lastAdResumeAtMs = 0L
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
        mirroredPositionAtMs = System.currentTimeMillis()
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
            pagePositionMs = -1L
            landedAtMs = 0L
            // Spotishit echo(PLAY_ECHO_MS) on every track change: answers to
            // the page's earlier track are not reacted to, and no alignment
            // seek is sent while the new start is still on its way. wavr had
            // no track-change echo and only 2.5s from sendStart, so the first
            // landed report (page=199ms, local=6286ms in Krishna's 1.11.76
            // log - plain startup lag) was treated as drift and seeked.
            echoUntilMs = System.currentTimeMillis() + PlayCountRules.PLAY_ECHO_MS
            pendingStart?.let { mainHandler.removeCallbacks(it) }; pendingStart = null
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
        // lastAlignAtMs is deliberately NOT reset here (Spotishit keeps it
        // across tracks): resetting it made sinceAlign infinite on every new
        // track, so the first tick after landing could align immediately.
        adSinceMs = 0L
        startProbe()
        refreshState()
        landed = false
        if (pageDeviceId != null && pageReady) {
            queueStart(PlayCountRules.START_DELAY_MS)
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
        landedAtMs = 0L
        pendingStart?.let { mainHandler.removeCallbacks(it) }; pendingStart = null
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
            // Spotify. The UA is built from this WebView's own Chrome
            // major (Spotishit's desktopUserAgent), not the fixed
            // Chrome/122 catalogue UA: a UA string and client hints that
            // disagree with the engine underneath are how the page kept
            // registering as a phone.
            settings.userAgentString = desktopUserAgent(context)
            applyDesktopUaMetadata(this, context)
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
                    // Device-id fallback only. Spotishit has no DOM probe:
                    // the page script's state report is the only position
                    // authority. wavr's probe also read the first media
                    // element in the DOM (not the player's clock - MSE,
                    // preview and ad elements share the page), marked the
                    // track landed from the now-playing link, and ran the
                    // page rules on that second clock until page.js state
                    // arrived. Two clocks alternating is a realigning loop,
                    // so position/landed/rules now come from page.js only.
                    o.optString("device").takeIf { it.isNotBlank() && it != "null" }?.let { id ->
                        if (id != pageDeviceId) {
                            pageDeviceId = id
                            deviceIds = (deviceIds + id).let { if (it.size > 4) it.drop(it.size - 4).toSet() else it }
                            Log.d(TAG, "mirror page device ${id.take(8)}")
                            mirroredTrackId?.let { t -> if (wantPlaying) onTrackCurrent(t, true, mirroredPositionMs) }
                        }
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
            // Spotishit resumes a paused advertisement item: Spotify starts
            // no track on the page until the ad item has played, and an ad
            // paused together with the previous song would hold every later
            // start. Throttled so state reports do not send a resume each.
            if (pagePaused && wantPlaying && now >= echoUntilMs &&
                now - lastAdResumeAtMs >= PlayCountRules.AD_RESUME_GAP_MS
            ) {
                lastAdResumeAtMs = now
                Log.d(TAG, "mirror resuming a paused ad on the page so the song can follow")
                runPageCommand("resume")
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
            landed = false
            landedAtMs = 0L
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
        if (pageActive == false) return
        if (pageUri != "spotify:track:$trackId") return
        val now = System.currentTimeMillis()
        if (now < echoUntilMs) return
        // Startup lag is not drift. The page lands seconds after wavr
        // started the song, at position ~0; aligning that first report
        // (page=199ms against local=6286ms) seeked a page whose media had
        // barely loaded, the seek reloaded the track, and the loop
        // repeated every align interval - continuous play never reached
        // the length Spotify counts. Spotishit's 6s start echo covers
        // most of this; the settle after landing covers a slow land.
        // Left alone, a page a few seconds behind still counts the listen.
        if (landedAtMs > 0L && now - landedAtMs < PlayCountRules.LAND_SETTLE_MS) return
        val pageMs = pagePositionAt(now)
        if (pageMs < 0L) return
        // A seek that visibly restarted the page track disables seeking for
        // the rest of the track. The old thresholds (target and local both
        // past 30s) were blind to exactly the early-track seeks the loop
        // consisted of, so it ran its full four aligns before stopping.
        if (lastSeekTargetMs > 5_000L && pageMs < 3_000L && mirroredPositionMs > lastSeekTargetMs &&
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

    /** Spotishit queueStart: a start for a track that just became current
     *  waits [PlayCountRules.START_DELAY_MS] so fast skips reach the page as
     *  one start; a page that became ready after the song started starts at
     *  once (delay 0, straight to sendStart). */
    private fun queueStart(delayMs: Long) {
        pendingStart?.let { mainHandler.removeCallbacks(it) }; pendingStart = null
        if (delayMs <= 0L) {
            sendStart()
            return
        }
        val r = Runnable {
            pendingStart = null
            if (mirroredTrackId != null && wantPlaying && !landed) sendStart()
        }
        pendingStart = r
        mainHandler.postDelayed(r, delayMs)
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
        landedAtMs = 0L
        // Spotishit echo(PLAY_ECHO_MS) on sendStart, not the 2.5s command
        // echo: the page needs seconds to load and start, and nothing -
        // alignment included - reacts to its reports meanwhile.
        echoUntilMs = System.currentTimeMillis() + PlayCountRules.PLAY_ECHO_MS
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
        pagePositionMs = o.optLong("positionMs", -1L)
        pageTimestampMs = o.optLong("timestamp", now).takeIf { it > 0L } ?: now
        pageDurationMs = o.optLong("durationMs", 0L)
        pagePaused = o.optBoolean("paused", true)
        pageBuffering = o.optBoolean("buffering", false)
        pageUri = o.optString("uri").takeIf { it.isNotBlank() && it != "null" }
        pageAdShowing = o.optBoolean("ad", false)
        pageActive = if (o.has("active") && !o.isNull("active")) o.optBoolean("active") else null
        // Spotishit landed rule: right track, playing, and the page device
        // is not inactive. Without the active check wavr counted a start as
        // landed (and seeked to align it) while Spotify still held the
        // account's playback on wavr's smartphone Connect device - the
        // Nothing Phone (2a) Krishna kept seeing instead of a web device.
        if (pageUri == "spotify:track:$mirroredTrackId" && !pagePaused && pageActive != false) {
            if (!landed) {
                landedAtMs = now
                Log.d(TAG, "mirror landed on spotify:track:$mirroredTrackId")
            }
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

    /** This WebView's Chrome major version, for a desktop UA that agrees
     *  with the engine underneath it (Spotishit PlayCountPage). */
    private fun chromeMajor(context: Context): String {
        val ua = runCatching {
            android.webkit.WebSettings.getDefaultUserAgent(context)
        }.getOrDefault("")
        return Regex("Chrome/(\\d+)").find(ua)?.groupValues?.get(1) ?: "131"
    }

    private fun desktopUserAgent(context: Context): String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/${chromeMajor(context)}.0.0.0 Safari/537.36"

    /**
     * Client-hints half of the desktop identity (Spotishit PlayCountPage):
     * platform Windows, not mobile, brands Chromium + Google Chrome at this
     * WebView's Chrome major with full versions. Reflection, like the
     * document-start install below, so an old WebView without the feature
     * just keeps the desktop UA string instead of crashing.
     *
     * The previous version built BrandVersion through a (String, String)
     * constructor that does not exist - AndroidX only offers
     * BrandVersion.Builder - so this always threw, was logged as "skipped",
     * and the page sent Android/mobile client hints (sec-ch-ua-mobile,
     * platform Android, the phone model) under a desktop UA string. That
     * mismatch is why Spotify showed the page as the Nothing Phone (2a)
     * smartphone instead of a web/laptop device.
     */
    private fun applyDesktopUaMetadata(view: WebView, context: Context) {
        runCatching {
            val feature = Class.forName("androidx.webkit.WebViewFeature")
            val supported = feature.getMethod("isFeatureSupported", String::class.java)
                .invoke(null, "USER_AGENT_METADATA") as Boolean
            if (!supported) {
                Log.d(TAG, "mirror UA metadata unsupported on this WebView")
                return
            }
            val major = chromeMajor(context)
            val brandBuilderClass = Class.forName("androidx.webkit.UserAgentMetadata\$BrandVersion\$Builder")
            fun brand(name: String): Any {
                val b = brandBuilderClass.getConstructor().newInstance()
                brandBuilderClass.getMethod("setBrand", String::class.java).invoke(b, name)
                brandBuilderClass.getMethod("setMajorVersion", String::class.java).invoke(b, major)
                brandBuilderClass.getMethod("setFullVersion", String::class.java).invoke(b, "$major.0.0.0")
                return brandBuilderClass.getMethod("build").invoke(b)
            }
            val brands = listOf(brand("Chromium"), brand("Google Chrome"))
            val builderClass = Class.forName("androidx.webkit.UserAgentMetadata\$Builder")
            val builder = builderClass.getConstructor().newInstance()
            builderClass.getMethod("setBrandVersionList", List::class.java).invoke(builder, brands)
            builderClass.getMethod("setFullVersion", String::class.java).invoke(builder, "$major.0.0.0")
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
            Log.d(TAG, "mirror UA metadata applied: Windows desktop, Chrome $major")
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
        // App pause -> page pause; resume -> seek to wavr's position, then
        // resume (Spotishit's resume, page.js player API). A bare resume
        // left the page wherever it had paused, and the drift was then
        // corrected by an alignment seek seconds later. The seek only runs
        // on a fresh local sample: onPlayingChanged alone carries the
        // position from before the pause, and seeking to that would move
        // the page backwards.
        echoUntilMs = System.currentTimeMillis() + PlayCountRules.ECHO_MS
        if (wantPlaying) {
            val fresh = System.currentTimeMillis() - mirroredPositionAtMs < 2_000L
            if (landed && pageActive != false && fresh) {
                runPageCommand("seek", mirroredPositionMs)
            }
            runPageCommand("resume")
        } else {
            runPageCommand("pause")
        }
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

    /** The page device id from local storage, as one JSON object. Fallback
     *  for a registration the page script missed; nothing else is read from
     *  the DOM (see readPageState). */
    private const val PROBE_SCRIPT = """
        (function () {
          return JSON.stringify({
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
         *  to our own seek/resume echoes. */
        const val ECHO_MS = 2_500L

        /** Echo window for a track change and for a start command
         *  (Spotishit's PLAY_ECHO_MS): the page takes seconds to load and
         *  start a song, and nothing reacts to its reports meanwhile. wavr
         *  used ECHO_MS for starts and nothing on track change, so startup
         *  lag was read as drift and seeked - the realigning loop. */
        const val PLAY_ECHO_MS = 6_000L

        /** Track starts closer together than this (fast skips) reach the
         *  page as one start (Spotishit PlayCountRules.START_DELAY_MS). */
        const val START_DELAY_MS = 400L

        /** No alignment seek this long after the track lands on the page:
         *  the first landed report is startup lag, not drift, and seeking
         *  a page whose media just loaded reloads the track. */
        const val LAND_SETTLE_MS = 4_000L

        /** Align seeks allowed per track. Past this the page is left to
         *  play steadily - steady play is what counts, not sync. */
        const val MAX_ALIGNS = 4

        /** A start must land on the page within this long, else retry. */
        const val LAND_MS = 9_000L

        /** A refused start is retried after this long. */
        const val REFUSED_RETRY_MS = 2_500L

        /** A start waits at most this long for an advertisement to end. */
        const val AD_WAIT_MS = 120_000L

        /** Shortest time between two resumes of a paused advertisement item
         *  on the page (Spotishit PlayCountRules.AD_RESUME_GAP_MS). */
        const val AD_RESUME_GAP_MS = 4_000L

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
