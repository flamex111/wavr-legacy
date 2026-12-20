package com.music.bitchord.data.discord

import android.content.Context
import com.music.bitchord.R
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.data.model.spotifyShareUrl
import com.music.bitchord.data.model.youTubeThumbnailFallback
import com.my.kizzy.rpc.KizzyRPC
import com.my.kizzy.rpc.RpcImage
import java.util.Locale

/**
 * Publishes what's playing to Discord as a Rich Presence activity.
 *
 * This talks to Discord as a *user*, over the same gateway its own client
 * uses — there is no official API for a third-party app to set a user's
 * presence, so the token in [token] is the account's own bearer token and the
 * socket identifies itself as Discord Android (see [SuperProperties]). That is
 * the only way this feature can exist, and it is why the settings screen warns
 * about it before asking for a login.
 *
 * The presence Discord renders from one [updateSong] call:
 *
 * ```
 *   Listening to wavr          <- activityName, or the app's own name
 *   ┌────┐  Song title             <- details
 *   │art │  Artist                 <- state
 *   └────┘  Hi-Res Lossless · FLAC · 4608 kbps · 24-bit · 96 kHz
 *           ▁▁▁▁▁▁ 1:04 / 3:47     <- from the timestamps
 *   [ Play on Spotify         ]    <- button 1
 *   [ Visit wavr           ]   <- button 2
 * ```
 */
class DiscordRPC(
    val context: Context,
    // Kept for the 4004 check: the gateway outcome and the REST verdict are
    // about this credential, and the push is where the outcome is seen.
    private val token: String,
) : KizzyRPC(
    token = token,
    os = "Android",
    browser = "Discord Android",
    device = android.os.Build.DEVICE,
    userAgent = SuperProperties.userAgent,
    superPropertiesBase64 = SuperProperties.superPropertiesBase64,
) {
    /**
     * Pushes [song] to Discord as the current activity.
     *
     * [currentPlaybackTimeMillis] and [durationMillis] are turned into a
     * start/end timestamp pair rather than a progress value, because Discord
     * counts the bar down on its own clock from those two instants. So a
     * presence set once stays correct for the rest of the track, and the only
     * reason to send another is that something about the track *changed* —
     * which is also why [playbackSpeed] has to be divided out of both: at 1.5x
     * the wall-clock time left is not the media time left, and a presence that
     * ignored it would finish its countdown while the song was still playing.
     */
    suspend fun updateSong(
        song: Song,
        currentPlaybackTimeMillis: Long,
        durationMillis: Long,
        playbackSpeed: Float = 1.0f,
        useDetails: Boolean = false,
        status: String = "online",
        button1Text: String = "",
        button1Visible: Boolean = true,
        button2Text: String = "",
        button2Visible: Boolean = true,
        activityType: String = "listening",
        activityName: String = "",
        audioQuality: String? = null,
    ): Result<Unit> {
        // Measured before the push, not inside it: the "sent" line below reports
        // the socket state the push started from, and both of these have to
        // still be in scope when onSuccess runs.
        //
        // socketBefore is expected to be false on the first card of a session -
        // the push connects the socket itself and waits for it - so the pair of
        // states is what tells a card that never appeared apart from a socket
        // that never came up.
        val artworkUrl = song.artworkAt(ART_PX)
            ?.let { youTubeThumbnailFallback(it) ?: it }
            ?.takeIf { it.startsWith("http") }
        val socketBefore = isRpcRunning()
        return runCatching {
        val currentTime = System.currentTimeMillis()

        val speed = if (playbackSpeed > 0f) playbackSpeed else 1.0f
        val adjustedPlaybackTime = (currentPlaybackTimeMillis.coerceAtLeast(0) / speed).toLong()
        val calculatedStartTime = currentTime - adjustedPlaybackTime

        val songTitleWithRate = if (speed != 1.0f) {
            "${song.title} [${String.format(Locale.ROOT, "%.2fx", speed)}]"
        } else {
            song.title
        }

        val remainingDuration = (durationMillis - currentPlaybackTimeMillis).coerceAtLeast(0)
        val adjustedRemainingDuration = (remainingDuration / speed).toLong()

        val buttonsList = mutableListOf<Pair<String, String>>()
        if (button1Visible) {
            buttonsList.add(buttonLabel(button1Text, DEFAULT_BUTTON_1, song) to spotifyUrl(song))
        }
        if (button2Visible) {
            buttonsList.add(buttonLabel(button2Text, DEFAULT_BUTTON_2, song) to PROJECT_URL)
        }

        val type = when (activityType) {
            "playing" -> Type.PLAYING
            "watching" -> Type.WATCHING
            "competing" -> Type.COMPETING
            else -> Type.LISTENING
        }

        val name = activityName.ifEmpty { appName() }

        // What actually goes out, and over which socket, is measured before the
        // push and hoisted above it: the "sent" line after the push reports
        // both, and a value declared inside the runCatching lambda is out of
        // scope by the time onSuccess runs.
        TrackLog.d(
            "BitChord",
            "Discord presence push: socketBefore=$socketBefore app=${DiscordApplication.ID} " +
                "type=$type artIn=${artworkUrl?.take(24) ?: "none"} " +
                "button1=${buttonsList.firstOrNull()?.second ?: "-"}",
            about = song.videoId,
        )

        setActivity(
            name = name.take(128),
            details = songTitleWithRate.take(128),
            state = song.artist.take(128),
            detailsUrl = spotifyUrl(song),
            // Asked for at a size Discord's own card actually draws — the row
            // thumbnail our lists use is 160px and reads soft blown up to the
            // 96dp sleeve in a presence card.
            //
            // A track with no artwork — or with artwork Discord can't reach,
            // which is anything that isn't an http URL — sends none, and Discord
            // draws the BitChord application's own icon in its place.
            // Discord fetches it with no fallback, so a YouTube cover goes at
            // the size every video has rather than one an old upload 404s on.
            largeImage = artworkUrl?.let(RpcImage::ExternalImage),
            // The round wavr badge on the sleeve, the way Apple Music's card
            // draws the app mark. Discord positions small_image itself (inset,
            // bottom right), so there is nothing to place. The logo is mirrored
            // through /external-assets once and ArtworkCache keeps the mp: key
            // for the rest of the process; a mirror that misses resolves to null
            // and the card goes out without a badge rather than with a raw URL
            // Discord would drop.
            smallImage = RpcImage.ExternalImage(BADGE_URL),
            // The card's optional third information line. Kept absent for
            // ordinary lossy streams so Discord only calls attention to a
            // measured premium format.
            largeText = audioQuality?.take(128),
            smallText = "wavr",
            buttons = if (buttonsList.isNotEmpty()) buttonsList else null,
            type = type,
            statusDisplayType = if (useDetails) StatusDisplayType.DETAILS else StatusDisplayType.STATE,
            since = currentTime,
            startTime = calculatedStartTime,
            endTime = currentTime + adjustedRemainingDuration,
            applicationId = DiscordApplication.ID,
            status = status,
        )
    }.onSuccess {
        // The socket state *after* the push, which is the one that matters: the
        // push connects and waits for the session itself, so a false here means
        // the gateway never came up inside that wait and the card went nowhere.
        // Everything a single Copy Log has to answer after release, on one
        // line: which application the card went to, what artwork and badge it
        // carried, and whether the socket was up before and after. The
        // resolved asset keys themselves are logged by KizzyRPC when it maps
        // the URL to an mp: key, so a card that arrives blank can be told
        // apart from one that never arrived at all.
        // A 4004 is the gateway refusing the credential, and the push is the
        // one place that outcome is seen with the token in hand. The REST
        // verdict goes out once per token (DiscordTokenCheck), and rides on
        // this line from then on, so one Copy Log answers "is the token dead
        // or is the frame wrong" without a second round trip.
        val gateway = gatewayOutcome()
        if (gateway.contains("4004")) {
            DiscordTokenCheck.onGatewayRejected(context, token)
        }
        TrackLog.d(
            "BitChord",
            "Discord presence sent: ${song.title} app=${DiscordApplication.ID} " +
                "large=${artworkUrl?.take(48) ?: "none"} small=${BADGE_URL.take(48)} " +
                "socketBefore=$socketBefore socketAfter=${isRpcRunning()} gateway=$gateway " +
                "tokenCheck=${DiscordTokenCheck.lastVerdict() ?: "-"}",
            about = song.videoId,
        )
    }.onFailure {
        // Cancellation is not a failure (1.11.52): the old log line
        // "Discord presence failed: StandaloneCoroutine was cancelled"
        // was the effect restarting mid-send, not Discord refusing.
        // TrackLog, not android.util.Log (1.11.55): the wavr log
        // export must show sent/failed, Tension window had neither.
        if (it is kotlinx.coroutines.CancellationException) throw it
        TrackLog.w("BitChord", "Discord presence failed: ${it.message}", about = song.videoId)
    }
    }

    /**
     * The name Discord puts after "Listening to". Taken from the app's own
     * label so it tracks a rename, with the dev flavor's suffix dropped —
     * a side-by-side dev install should still look like bitchord to everyone
     * else on Discord.
     */
    private fun appName(): String =
        context.getString(R.string.app_name).removeSuffix(" Dev")

    companion object {
        const val PROJECT_URL = "https://github.com/flamex111/wavr"

        const val DEFAULT_BUTTON_1 = "Play on Spotify"
        const val DEFAULT_BUTTON_2 = "Visit wavr"

        /** Discord draws the sleeve at roughly 96dp; 480px covers it on any density. */
        private const val ART_PX = 480

        /**
         * The wavr badge as a square PNG the site already serves: 512×512, the
         * same mark the app icon and the site use. Mirrored to Discord once per
         * process (see smallImage above); it is deliberately not a raw URL in
         * the payload, because Discord drops an activity whose asset key does
         * not resolve.
         */
        private const val BADGE_URL = "https://flamex111.github.io/wavr/assets/1-wavr-badge.png"

        /** Button 1 / details link: the track on Spotify, never YouTube Music. */
        fun spotifyUrl(song: Song): String = song.spotifyShareUrl()

        /** Kept for existing callers; now resolves to the Spotify link. */
        fun watchUrl(song: Song): String = spotifyUrl(song)

        /** Discord drops a whole activity whose button label isn't 1 to 32 characters. */
        const val BUTTON_LABEL_MAX = 32

        /**
         * A button's label with its variables filled in, kept to what Discord
         * accepts: cut to fit with an ellipsis, and [fallback] when it comes
         * out empty (an {album_name} for a single), so a long or blank song
         * name never takes the whole card down. Restored from upstream
         * BitChord (1.11.55): wavr had replaced it with a bare take(32), which
         * lets an empty label through and Discord then drops the activity -
         * frame sent, no card.
         */
        fun buttonLabel(text: String, fallback: String, song: Song): String {
            val label = resolveVariables(text.ifEmpty { fallback }, song).trim()
            if (label.isEmpty()) return fallback
            if (label.codePointCount(0, label.length) <= BUTTON_LABEL_MAX) return label
            val end = label.offsetByCodePoints(0, BUTTON_LABEL_MAX - 1)
            return label.substring(0, end).trimEnd() + "…"
        }

        /**
         * Resolves template variables in text.
         * Supported: {song_name}, {artist_name}, {album_name}
         */
        fun resolveVariables(text: String, song: Song): String {
            return text
                .replace("{song_name}", song.title)
                .replace("{artist_name}", song.artist)
                .replace("{album_name}", song.albumName ?: "")
        }
    }
}
