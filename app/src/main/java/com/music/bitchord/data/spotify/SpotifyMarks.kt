package com.music.bitchord.data.spotify

import android.content.Context

/**
 * What this device has saved or followed on Spotify from wavr.
 *
 * The account is the truth, but a page has to be able to say "Following" or
 * "Saved" on its first frame, before any read has come back, and Spotify's own
 * follow state costs a round trip a cold artist page cannot wait for. So a tap
 * is written here as well as sent, the way Spotishit keeps its followed artists
 * on the device, and the button reads this until the account disagrees.
 *
 * Keys are bare Spotify ids: an artist id for a follow, an album id for a save.
 * Nothing here is a credential, so it lives in the ordinary preference file
 * rather than the encrypted store.
 */
object SpotifyMarks {
    private const val FILE = "spotify_marks"
    private const val ARTIST_FOLLOWS = "artist_follows"
    private const val ALBUM_SAVES = "album_saves"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun isArtistFollowed(context: Context, artistId: String): Boolean =
        artistId.isNotBlank() &&
            artistId in prefs(context).getStringSet(ARTIST_FOLLOWS, emptySet()).orEmpty()

    fun setArtistFollowed(context: Context, artistId: String, followed: Boolean) {
        if (artistId.isBlank()) return
        write(context, ARTIST_FOLLOWS, artistId, followed)
    }

    fun isAlbumSaved(context: Context, albumId: String): Boolean =
        albumId.isNotBlank() &&
            albumId in prefs(context).getStringSet(ALBUM_SAVES, emptySet()).orEmpty()

    fun setAlbumSaved(context: Context, albumId: String, saved: Boolean) {
        if (albumId.isBlank()) return
        write(context, ALBUM_SAVES, albumId, saved)
    }

    /**
     * A whole new set rather than a mutation: [android.content.SharedPreferences]
     * hands back a live set that must not be modified in place, and a lost
     * update here would show the wrong state on the next open.
     */
    private fun write(context: Context, key: String, id: String, on: Boolean) {
        val current = prefs(context).getStringSet(key, emptySet()).orEmpty().toMutableSet()
        val changed = if (on) current.add(id) else current.remove(id)
        if (changed) prefs(context).edit().putStringSet(key, current).apply()
    }
}
