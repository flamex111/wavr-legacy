/*
 * Ported from Spotishit's ConnectPlayerBridge (github.com/obeliskbots/spotishit,
 * AGPL-3.0) with the author's permission. Rewritten against wavr's own player.
 */
package com.music.bitchord.data.spotify.connect

import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.music.bitchord.data.DebugLog as Log
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.spotify.SpotifyImporter
import com.music.bitchord.data.spotify.SpotifyTrack
import com.music.bitchord.data.spotify.connect.protocol.TrackUri
import com.music.bitchord.playback.PlaybackService
import com.music.bitchord.playback.toMediaItem
import com.music.bitchord.playback.toSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/**
 * Connects [ConnectSessionCoordinator] to wavr's player through a
 * [MediaController] on [PlaybackService]: reads what is playing (including the
 * track's Spotify id, which every wavr media item carries) and executes the
 * transport commands Spotify's own apps send to a Connect device.
 */
class WavrConnectHost(context: Context) : ConnectHostControl {

    private val appContext = context.applicationContext

    @Volatile private var controller: MediaController? = null
    @Volatile private var connecting = false
    private val resolveGeneration = AtomicLong(0L)

    /**
     * Why the player last stopped, as [ConnectPauseReason] (Spotishit's
     * `recordPauseReason`, ConnectManager.onPlayerPlayingChanged). The snapshot
     * reports it, and it is the only thing that tells the coordinator a pause
     * was an audio-focus loss rather than a handover: without it the
     * FocusLossGuard never fired, so opening the Spotify app paused wavr and
     * nothing ever took playback back (1.11.66).
     */
    @Volatile private var lastPauseReason: Int = ConnectPauseReason.NONE

    fun recordPauseReason(reason: Int) {
        lastPauseReason = reason
    }

    /**
     * A transfer accepted before its track has been matched runs here: the
     * match is a Spotify fetch plus a YouTube search, and holding the command
     * open for it is what made Spotify's own apps refuse the handover.
     */
    private val resolveScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
    )

    private fun controller(): MediaController? {
        controller?.let { if (it.isConnected) return it }
        if (connecting) return controller
        connecting = true
        runCatching {
            val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
            val future = MediaController.Builder(appContext, token).buildAsync()
            future.addListener({
                controller = runCatching { future.get() }.getOrNull()
                connecting = false
                Log.d(TAG, "media controller ${if (controller != null) "connected" else "unavailable"}")
            }, ContextCompat.getMainExecutor(appContext))
        }.onFailure {
            connecting = false
            Log.w(TAG, "media controller build failed: ${it.message}")
        }
        return controller
    }

    /**
     * The controller, waiting briefly for a build that is still in flight.
     *
     * A transfer from another Spotify app is the one command that arrives out
     * of nowhere, and the first one after the app has been idle found
     * [controller] still null while the MediaController was connecting - the
     * command was answered "wavr's player is not running" and the listener's
     * press of play in Spotify did nothing (the 17:17 "endpoint=transfer
     * handled=false" pair in the 1.11.62 log). Waiting up to [timeoutMs] turns
     * that into a handled command whenever the player is simply coming up.
     */
    private fun controllerWaiting(timeoutMs: Long = 1_500L): MediaController? {
        controller()?.let { return it }
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            runCatching { Thread.sleep(50) }
            val c = controller
            if (c != null && c.isConnected) return c
        }
        return controller?.takeIf { it.isConnected }
    }

    /** Called from the sample loop: the item list as Spotify uris, cached per list identity. */
    private var queueUriCache: Pair<Int, List<String>>? = null

    private fun queueUris(c: MediaController): List<String> {
        val count = c.mediaItemCount
        queueUriCache?.let { (cachedCount, uris) -> if (cachedCount == count) return uris }
        val uris = ArrayList<String>(count)
        for (i in 0 until count) {
            val song = runCatching { c.getMediaItemAt(i).toSong() }.getOrNull() ?: continue
            val id = song.spotifyId?.takeIf { TrackUri.isValidTrackId(it) }
                ?: SpotifyTrackResolver.cached(song)
            val uri = TrackUri.toTrackUri(id)
            if (uri != null) uris.add(uri) else if (song.videoId.isNotBlank()) uris.add(song.videoId)
        }
        queueUriCache = count to uris
        return uris
    }

    override fun currentSnapshot(): ConnectSnapshot {
        val c = controller()
            ?: return ConnectSnapshot(state = ConnectPlaybackState.IDLE, timestampElapsedMs = SystemClock.elapsedRealtime())
        val item = runCatching { c.currentMediaItem }.getOrNull()
        val song = runCatching { item?.toSong() }.getOrNull()
        // A row that did not come from Spotify has no id, and a mirror without
        // one is a device that plays nothing as far as Spotify's apps are
        // concerned. Ask for one in the background; the next snapshot carries
        // it and the mirror starts on its own.
        val knownId = song?.spotifyId?.takeIf { TrackUri.isValidTrackId(it) }
            ?: song?.let { SpotifyTrackResolver.cached(it) }
        if (song != null && knownId == null) {
            SpotifyTrackResolver.request(song) { }
        }
        val trackId = knownId
        val playing = runCatching { c.isPlaying }.getOrDefault(false)
        val position = runCatching { c.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
        val duration = runCatching { c.duration.coerceAtLeast(0L) }.getOrDefault(0L)
        val shuffle = runCatching { c.shuffleModeEnabled }.getOrDefault(false)
        val repeat = runCatching {
            when (c.repeatMode) {
                Player.REPEAT_MODE_ONE -> ConnectRepeatMode.TRACK
                Player.REPEAT_MODE_ALL -> ConnectRepeatMode.CONTEXT
                else -> ConnectRepeatMode.OFF
            }
        }.getOrDefault(ConnectRepeatMode.OFF)
        return ConnectSnapshot(
            state = when {
                song == null -> ConnectPlaybackState.IDLE
                playing -> ConnectPlaybackState.PLAYING
                else -> ConnectPlaybackState.PAUSED
            },
            spotifyTrackId = trackId,
            trackUri = trackId?.let { TrackUri.toTrackUri(it) } ?: song?.videoId,
            positionMs = position,
            durationMs = if (duration > 0) duration else (song?.durationText?.let { parseDuration(it) } ?: 0L),
            shuffleEnabled = shuffle,
            repeatMode = repeat,
            providerLabel = "wavr",
            // Only a track that carries a Spotify id can be reported as that
            // track. A row with none is looked up (see above) and reported from
            // the tick after the lookup lands; until then the device stays
            // registered and simply does not claim to be playing.
            reportableToExternalSync = trackId != null,
            queueUris = runCatching { queueUris(c) }.getOrDefault(emptyList()),
            queueIndex = runCatching { c.currentMediaItemIndex }.getOrDefault(0),
            contextUri = trackId?.let { TrackUri.toTrackUri(it) },
            pauseReason = if (playing) ConnectPauseReason.NONE else lastPauseReason,
            timestampElapsedMs = SystemClock.elapsedRealtime(),
        )
    }

    private fun parseDuration(text: String): Long {
        val parts = text.split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]) * 1000
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000
            else -> 0L
        }
    }

    /**
     * Whether anything else on the phone is playing music right now, which is
     * what decides whether a resume after a focus loss would talk over it.
     * Spotishit asks AudioManager; the port answered a flat false.
     */
    override fun isOtherAudioActive(): Boolean {
        val audio = appContext.getSystemService(android.content.Context.AUDIO_SERVICE)
            as? android.media.AudioManager ?: return false
        return runCatching { audio.isMusicActive }.getOrDefault(false)
    }

    override fun executeRemoteCommand(command: ConnectCommand): ConnectResult {
        val c = controller() ?: return ConnectResult.failure("wavr's player is not running")
        return runCatching {
            when (command.commandType) {
                ConnectCommandType.PAUSE -> c.pause()
                ConnectCommandType.RESUME -> c.play()
                ConnectCommandType.SKIP_NEXT -> c.seekToNextMediaItem()
                ConnectCommandType.SKIP_PREV -> c.seekToPreviousMediaItem()
                ConnectCommandType.SEEK -> c.seekTo(command.positionMs.coerceAtLeast(0L))
                ConnectCommandType.SET_SHUFFLE -> c.shuffleModeEnabled = command.boolValue
                ConnectCommandType.SET_REPEAT -> c.repeatMode = when (command.intValue) {
                    ConnectRepeatMode.TRACK -> Player.REPEAT_MODE_ONE
                    ConnectRepeatMode.CONTEXT -> Player.REPEAT_MODE_ALL
                    else -> Player.REPEAT_MODE_OFF
                }
                ConnectCommandType.PLAY -> {
                    val id = TrackUri.extractTrackId(command.trackUri)
                    if (id != null) playSpotifyTrack(c, id, command.positionMs, startPaused = false)
                    else { c.play(); ConnectResult.ok() }
                }
                ConnectCommandType.TRANSFER -> {
                    if (command.positionMs > 0) c.seekTo(command.positionMs)
                    if (!command.boolValue) c.play()
                    ConnectResult.ok()
                }
                else -> ConnectResult.ok()
            }
            ConnectResult.ok()
        }.getOrElse { ConnectResult.failure(it.message ?: "command failed") }
    }

    override fun playWithContext(
        contextUri: String?,
        trackUri: String?,
        trackIndex: Int,
        positionMs: Long,
        startPaused: Boolean,
    ): ConnectResult {
        val c = controllerWaiting() ?: return ConnectResult.failure("wavr's player is not running")
        val id = TrackUri.extractTrackId(trackUri) ?: TrackUri.extractTrackId(contextUri)
            ?: return ConnectResult.failure("no Spotify track in the request")
        return playSpotifyTrack(c, id, positionMs, startPaused)
    }

    override fun transferPlayback(
        targetDeviceId: String?,
        trackUri: String?,
        positionMs: Long,
        startPaused: Boolean,
    ): ConnectResult {
        val c = controllerWaiting() ?: return ConnectResult.failure("wavr's player is not running")
        val id = TrackUri.extractTrackId(trackUri)
        if (id != null) return playSpotifyTrack(c, id, positionMs, startPaused)
        if (positionMs > 0) c.seekTo(positionMs)
        if (!startPaused) c.play()
        return ConnectResult.ok()
    }

    override fun setShuffle(enabled: Boolean): ConnectResult {
        val c = controller() ?: return ConnectResult.failure("wavr's player is not running")
        return runCatching { c.shuffleModeEnabled = enabled; ConnectResult.ok() }
            .getOrElse { ConnectResult.failure(it.message ?: "shuffle failed") }
    }

    override fun setRepeatMode(repeatMode: Int): ConnectResult {
        val c = controller() ?: return ConnectResult.failure("wavr's player is not running")
        return runCatching {
            c.repeatMode = when (repeatMode) {
                ConnectRepeatMode.TRACK -> Player.REPEAT_MODE_ONE
                ConnectRepeatMode.CONTEXT -> Player.REPEAT_MODE_ALL
                else -> Player.REPEAT_MODE_OFF
            }
            ConnectResult.ok()
        }.getOrElse { ConnectResult.failure(it.message ?: "repeat failed") }
    }

    override fun alignQueue(queueTrackUris: List<String>, currentIndex: Int): ConnectResult = ConnectResult.ok()

    /**
     * A Spotify track another device asked this phone to play: fetch its
     * metadata, match it to a wavr song, and start it on the local player.
     */
    private fun playSpotifyTrack(
        c: MediaController,
        spotifyId: String,
        positionMs: Long,
        startPaused: Boolean,
    ): ConnectResult {
        val generation = resolveGeneration.incrementAndGet()
        // Accepted first, matched behind it (1.11.66). The match is a Spotify
        // metadata fetch and a YouTube search, and answering handled=false
        // until it came back made Spotify's own apps give up on the handover:
        // in the 1.11.65 log the transfer was refused twice and the same
        // track resolved 43 seconds later, so Spotify showed nothing for wavr
        // while the phone went on playing. A resolve that lands later starts
        // the track then; one that finds nothing says so in the log and leaves
        // the phone on what it was playing.
        TrackLog.d(TAG, "spotify transfer: accepted $spotifyId; matching behind it")
        resolveScope.launch {
            val song = resolve(spotifyId)
            if (song == null) {
                TrackLog.w(
                    TAG,
                    "spotify transfer: no wavr match for $spotifyId; leaving the phone on what it was playing",
                )
                return@launch
            }
            // A later command has taken over; this one must not start a track.
            if (resolveGeneration.get() != generation) return@launch
            runCatching {
                c.setMediaItem(song.toMediaItem())
                c.prepare()
                if (positionMs > 0) c.seekTo(positionMs)
                if (!startPaused) c.play()
                TrackLog.d(TAG, "spotify transfer: started ${song.videoId} for $spotifyId")
            }.onFailure {
                TrackLog.w(TAG, "spotify transfer: start failed for $spotifyId: ${it.message}")
            }
        }
        return ConnectResult.ok()
    }

    private fun resolve(spotifyId: String): Song? = runBlocking(Dispatchers.IO) {
        withContext(Dispatchers.IO) {
            val track = fetchTrack(spotifyId) ?: return@withContext null
            SpotifyImporter.matchTrack(track)
        }
    }

    /** `GET /v1/tracks/{id}` with the web-player bearer wavr already mints. */
    private fun fetchTrack(id: String): SpotifyTrack? = runCatching {
        val bearer = runBlocking(Dispatchers.IO) { com.music.bitchord.data.canvas.SpotifyToken.accessToken() }
            ?: return@runCatching null
        val request = okhttp3.Request.Builder()
            .url("https://api.spotify.com/v1/tracks/$id")
            .header("Authorization", "Bearer $bearer")
            .header("Accept", "application/json")
            .build()
        com.music.bitchord.data.Http.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Log.w(TAG, "track $id fetch http ${response.code}")
                return@use null
            }
            val body = response.body?.string() ?: return@use null
            val json = JSONObject(body)
            val artists = json.optJSONArray("artists")
            val artistName = (0 until (artists?.length() ?: 0))
                .mapNotNull { artists?.optJSONObject(it)?.optString("name")?.takeIf(String::isNotBlank) }
                .joinToString(", ")
            SpotifyTrack(
                id = json.optString("id", id),
                title = json.optString("name"),
                artist = artistName,
                album = json.optJSONObject("album")?.optString("name"),
                durationMs = json.optInt("duration_ms"),
                imageUrl = json.optJSONObject("album")
                    ?.optJSONArray("images")?.optJSONObject(0)?.optString("url"),
            )
        }
    }.getOrNull()

    private companion object {
        const val TAG = "WavrConnectHost"
    }
}
