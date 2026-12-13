package com.test1.player

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val track: Int,
    val durationMs: Long,
    val uri: Uri,
    /** Original file name, e.g. "Artist - Title (Official Audio).mp3". Metadata lookups use this. */
    val fileName: String = "",
    /** Artwork found by the file-name lookup (null until the background lookup reaches this song). */
    val artworkUrl: String? = null,
    /** True for songs saved by the in-app download (Music/Test1), so the feed can show them up front. */
    val downloaded: Boolean = false,
    /** When the file was added to the device (seconds since epoch, from MediaStore); 0 if unknown. */
    val addedAt: Long = 0L,
)

fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id.toString())
    .setUri(uri)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            // Shown by the notification and lock screen.
            .setArtworkUri(artworkUrl?.let { Uri.parse(it) })
            .build()
    )
    .build()
