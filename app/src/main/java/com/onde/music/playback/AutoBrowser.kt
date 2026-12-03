package com.onde.music.playback

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService.LibraryParams
import com.onde.music.OndeApp
import com.onde.music.R
import com.onde.music.data.Library
import com.onde.music.data.SmartKind
import com.onde.music.data.Song
import com.onde.music.data.decodeArtwork
import com.onde.music.data.plural
import com.onde.music.data.searchSongs
import java.io.File
import java.io.FileNotFoundException

/**
 * Arborescence proposée à Android Auto (et aux autoradios / montres qui savent parcourir une bibliothèque).
 * Identifiants : dossiers « fav », « al:12 », « pl:3 », « ar:Nova »… ; titres « <idChanson>@<dossier> »,
 * pour que la voiture lance tout le dossier à partir du titre choisi ; « shuffle@<dossier> » = lecture aléatoire.
 */
@OptIn(UnstableApi::class)
class AutoBrowser(private val app: OndeApp) {
    companion object {
        const val ROOT = "onde.root"
        private const val FOR_YOU = "foryou"
        private const val PLAYLISTS = "pl"
        private const val ALBUMS = "al"
        private const val ARTISTS = "ar"
        private val SMART = mapOf(
            "fav" to SmartKind.FAVORITES, "mix" to SmartKind.DAILY_MIX, "recent" to SmartKind.RECENT_PLAYED,
            "added" to SmartKind.RECENT_ADDED, "top" to SmartKind.MOST_PLAYED, "discover" to SmartKind.NEVER_PLAYED,
        )
    }

    private fun style(browsable: Int, playable: Int) = Bundle().apply {
        putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, browsable)
        putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, playable)
    }

    fun rootParams(): LibraryParams = LibraryParams.Builder()
        .setExtras(style(MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM))
        .build()

    fun root(): MediaItem = folder(ROOT, app.getString(R.string.app_name), null, null, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)

    private fun folder(id: String, title: String, subtitle: String?, art: Uri?, type: Int, extras: Bundle? = null): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setArtworkUri(art)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(type)
                    .setExtras(extras)
                    .build()
            )
            .build()

    private fun songItem(s: Song, parent: String): MediaItem = s.toMediaItem().buildUpon().setMediaId("${s.id}@$parent").build()

    private fun shuffleItem(parent: String, count: Int): MediaItem = MediaItem.Builder()
        .setMediaId("shuffle@$parent")
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle("Lecture aléatoire").setSubtitle(plural(count, "titre"))
                .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST).build()
        )
        .build()

    /** Titres d'un dossier (null si l'identifiant n'est pas un dossier de titres). */
    suspend fun songsOf(parent: String, lib: Library): List<Song>? {
        SMART[parent]?.let { return app.repo.smartSongs(it) }
        return when {
            parent == "all" -> lib.songs
            parent.startsWith("pl:") -> parent.removePrefix("pl:").toLongOrNull()?.let { id ->
                app.repo.playlists.value.firstOrNull { it.id == id }?.songIds?.mapNotNull { lib.byId[it] }
            }
            parent.startsWith("al:") -> parent.removePrefix("al:").toLongOrNull()?.let { lib.albumById[it]?.songs }
            parent.startsWith("ar:") -> lib.artistByName[parent.removePrefix("ar:")]?.songs
            parent.startsWith("search:") -> searchSongs(lib, parent.removePrefix("search:"))
            else -> null
        }
    }

    suspend fun children(parent: String, lib: Library): List<MediaItem> {
        val grid = style(MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
        return when (parent) {
            ROOT -> listOf(
                folder(FOR_YOU, "Pour toi", null, null, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                folder(PLAYLISTS, "Playlists", null, null, MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, grid),
                folder(ALBUMS, "Albums", null, null, MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, grid),
                folder(ARTISTS, "Artistes", null, null, MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS, grid),
            )
            FOR_YOU -> listOf(shuffleItem("all", lib.songs.size)) + SMART.map { (id, kind) ->
                folder(id, kind.title, kind.subtitle, null, MediaMetadata.MEDIA_TYPE_PLAYLIST)
            }
            PLAYLISTS -> app.repo.playlists.value.map { p ->
                val first = p.songIds.firstNotNullOfOrNull { lib.byId[it] }
                folder("pl:${p.id}", p.name, plural(p.songIds.size, "titre"), first?.let { ArtProvider.uriFor(it.id) }, MediaMetadata.MEDIA_TYPE_PLAYLIST)
            }
            ALBUMS -> lib.albums.map { a ->
                folder("al:${a.id}", a.title, a.artist, ArtProvider.uriFor(a.songs.first().id), MediaMetadata.MEDIA_TYPE_ALBUM)
            }
            ARTISTS -> lib.artists.map { a ->
                folder("ar:${a.name}", a.name, plural(a.songs.size, "titre"), ArtProvider.uriFor(a.songs.first().id), MediaMetadata.MEDIA_TYPE_ARTIST)
            }
            else -> {
                val songs = songsOf(parent, lib) ?: return emptyList()
                if (songs.isEmpty()) emptyList() else listOf(shuffleItem(parent, songs.size)) + songs.map { songItem(it, parent) }
            }
        }
    }

    /** Transforme un élément choisi dans la voiture en file de lecture (tout le dossier, à partir du titre choisi). */
    suspend fun expand(mediaId: String, lib: Library): Pair<List<MediaItem>, Int>? {
        if (!mediaId.contains('@')) return null
        val (head, parent) = mediaId.split('@', limit = 2)
        val songs = songsOf(parent, lib)?.takeIf { it.isNotEmpty() } ?: return null
        if (head == "shuffle") return songs.shuffled().map { it.toMediaItem() } to 0
        val idx = songs.indexOfFirst { it.id.toString() == head }.coerceAtLeast(0)
        return songs.map { it.toMediaItem() } to idx
    }

    fun item(mediaId: String, lib: Library): MediaItem? = when {
        mediaId == ROOT -> root()
        mediaId.contains('@') -> mediaId.substringBefore('@').toLongOrNull()?.let { lib.byId[it] }?.toMediaItem()
        else -> mediaId.toLongOrNull()?.let { lib.byId[it] }?.toMediaItem()
    }
}

/** Pochettes servies en JPEG (Android Auto, contrôles média du système) : content://com.onde.music.art/song/<id>. */
class ArtProvider : ContentProvider() {
    companion object {
        const val AUTHORITY = "com.onde.music.art"
        fun uriFor(songId: Long): Uri = Uri.parse("content://$AUTHORITY/song/$songId")
        fun audioUri(artUri: Uri): Uri? = artUri.lastPathSegment?.toLongOrNull()?.let {
            ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, it)
        }
    }

    override fun onCreate() = true
    override fun getType(uri: Uri) = "image/jpeg"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException()
        val id = uri.lastPathSegment?.toLongOrNull() ?: throw FileNotFoundException()
        val file = File(ctx.cacheDir, "pochettes/$id.jpg")
        if (!file.exists()) {
            val bmp = audioUri(uri)?.let { decodeArtwork(ctx, it, 512) } ?: throw FileNotFoundException("pas de pochette")
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "$id.tmp")
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            tmp.renameTo(file)
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
}
