package com.onde.music.data

import android.net.Uri
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val duration: Long,
    val uri: Uri,
    val path: String,
    val folder: String,
    val dateAdded: Long,
    val track: Int,
    val year: Int,
    val genre: String,
    val size: Long,
    val mime: String,
) {
    val trackNo: Int get() = track % 1000
    val disc: Int get() = track / 1000
}

data class Album(val id: Long, val title: String, val artist: String, val year: Int, val songs: List<Song>) {
    val art: Uri get() = songs.first().uri
    val duration: Long get() = songs.sumOf { it.duration }
    val latestAdded: Long get() = songs.maxOf { it.dateAdded }
}

data class Artist(val name: String, val songs: List<Song>, val albums: List<Album>) {
    val art: Uri get() = songs.first().uri
}

data class Folder(val path: String, val name: String, val songs: List<Song>)
data class Genre(val name: String, val songs: List<Song>)
data class Playlist(val id: Long, val name: String, val created: Long, val songIds: List<Long>)

data class PlayRecord(
    val id: Long,
    val songId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val startedAt: Long,
    val listenedMs: Long,
    val durationMs: Long,
)

enum class SmartKind(val title: String, val subtitle: String) {
    FAVORITES("Titres likés", "Tes coups de cœur"),
    DAILY_MIX("Mix du jour", "Tes favoris et quelques pépites, renouvelé chaque jour"),
    MOST_PLAYED("Les plus écoutés", "Ton top 100 de tous les temps"),
    RECENT_PLAYED("Écoutés récemment", "Ce que tu as écouté dernièrement"),
    RECENT_ADDED("Ajouts récents", "Les derniers titres arrivés sur ton téléphone"),
    NEVER_PLAYED("À découvrir", "Des titres jamais écoutés en entier"),
}

/** Bibliothèque indexée. Classe (et non data class) : l'égalité par identité évite des comparaisons coûteuses. */
class Library(
    val songs: List<Song> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val genres: List<Genre> = emptyList(),
) {
    val byId: Map<Long, Song> = songs.associateBy { it.id }
    val albumById: Map<Long, Album> = albums.associateBy { it.id }
    val artistByName: Map<String, Artist> = artists.associateBy { it.name }

    companion object {
        val collator: Collator = Collator.getInstance(Locale.FRENCH).apply { strength = Collator.PRIMARY }

        fun build(all: List<Song>): Library {
            val c = collator
            val songs = all.sortedWith(compareBy(c) { it.title })
            val albums = all.groupBy { it.albumId }.map { (id, list) ->
                val artist = list.groupingBy { it.artist }.eachCount().maxByOrNull { it.value }?.key ?: ""
                Album(
                    id = id,
                    title = list.first().album,
                    artist = artist,
                    year = list.maxOf { it.year },
                    songs = list.sortedWith(compareBy<Song>({ it.disc }, { it.trackNo }).thenBy(c) { it.title }),
                )
            }.sortedWith(compareBy(c) { it.title })
            val albumById = albums.associateBy { it.id }
            val artists = all.groupBy { it.artist }.map { (name, list) ->
                val ids = list.map { it.albumId }.toSet()
                Artist(
                    name = name,
                    songs = list.sortedWith(compareBy(c) { it.title }),
                    albums = ids.mapNotNull { albumById[it] }.sortedByDescending { it.year },
                )
            }.sortedWith(compareBy(c) { it.name })
            val folders = all.groupBy { it.folder }.map { (path, list) ->
                Folder(path, path.substringAfterLast('/').ifBlank { path }, list.sortedWith(compareBy(c) { it.title }))
            }.sortedWith(compareBy(c) { it.name })
            val genres = all.filter { it.genre.isNotBlank() }.groupBy { it.genre.trim() }.map { (name, list) ->
                Genre(name, list.sortedWith(compareBy(c) { it.title }))
            }.sortedByDescending { it.songs.size }
            return Library(songs, albums, artists, folders, genres)
        }
    }
}

// ---------- Formatage ----------

fun formatDuration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec)
    else String.format(Locale.ROOT, "%d:%02d", m, sec)
}

fun formatListen(ms: Long): String {
    val totalMin = ms / 60000
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        ms in 1L until 60000L -> "< 1 min"
        h == 0L -> "$m min"
        m == 0L -> "$h h"
        else -> "$h h $m min"
    }
}

fun formatHours(ms: Long): String {
    val h = ms / 3_600_000
    return if (h >= 1) "$h h" else formatListen(ms)
}

fun plural(n: Int, word: String) = "$n $word${if (n > 1) "s" else ""}"

fun songsSummary(count: Int, ms: Long) = "${plural(count, "titre")} · ${formatListen(ms)}"

private val DIACRITICS = Regex("\\p{Mn}+")
fun String.normalized(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD).replace(DIACRITICS, "").lowercase(Locale.ROOT)

fun String.capitalizeFirst(): String = replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.FRENCH) else it.toString() }

fun letterOf(s: String): Char {
    val c = s.trim().firstOrNull() ?: return '#'
    val n = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first().uppercaseChar()
    return if (n in 'A'..'Z') n else '#'
}

fun prettyPath(path: String): String = path.removePrefix("/storage/emulated/0").ifBlank { "/" }

val SORT_LABELS = listOf("Titre", "Artiste", "Album", "Ajout récent", "Durée", "Plus écoutés")

fun sortSongs(list: List<Song>, mode: Int, counts: Map<Long, Int>): List<Song> {
    val c = Library.collator
    return when (mode) {
        1 -> list.sortedWith(compareBy<Song, String>(c) { it.artist }.thenBy(c) { it.album }.thenBy { it.track })
        2 -> list.sortedWith(compareBy<Song, String>(c) { it.album }.thenBy { it.albumId }.thenBy { it.track })
        3 -> list.sortedByDescending { it.dateAdded }
        4 -> list.sortedByDescending { it.duration }
        5 -> list.sortedByDescending { counts[it.id] ?: 0 }
        else -> list
    }
}

/** Recherche plein texte (titre, artiste, album), insensible aux accents. Requête vide : tout, mélangé. */
fun searchSongs(lib: Library, query: String?, limit: Int = 200): List<Song> {
    val terms = query.orEmpty().normalized().split(' ').filter { it.isNotBlank() }
    if (terms.isEmpty()) return lib.songs.shuffled().take(limit)
    return lib.songs.filter { s ->
        val hay = "${s.title} ${s.artist} ${s.album}".normalized()
        terms.all { hay.contains(it) }
    }.take(limit)
}
