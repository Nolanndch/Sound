package com.onde.music.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class Totals(val ms: Long, val plays: Int, val songs: Int, val artists: Int)
data class TopRow(val songId: Long, val title: String, val artist: String, val album: String, val ms: Long, val plays: Int)

class OndeDb(ctx: Context) : SQLiteOpenHelper(ctx, "onde.db", null, 2) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE playlists(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, created INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE playlist_songs(playlist_id INTEGER NOT NULL, song_id INTEGER NOT NULL, position INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX idx_ps ON playlist_songs(playlist_id, position)")
        db.execSQL("CREATE TABLE favorites(song_id INTEGER PRIMARY KEY, added INTEGER NOT NULL)")
        db.execSQL(
            "CREATE TABLE plays(id INTEGER PRIMARY KEY AUTOINCREMENT, song_id INTEGER NOT NULL, title TEXT, artist TEXT, " +
                "album TEXT, started_at INTEGER NOT NULL, listened_ms INTEGER NOT NULL, duration_ms INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX idx_plays_time ON plays(started_at)")
        db.execSQL("CREATE INDEX idx_plays_song ON plays(song_id)")
        createKnownSongs(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createKnownSongs(db)
    }

    /** Identifiant stable (titre|artiste|album) de chaque id MediaStore déjà vu, pour survivre aux renumérotations. */
    private fun createKnownSongs(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS known_songs(song_id INTEGER PRIMARY KEY, skey TEXT NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_known_key ON known_songs(skey)")
    }

    /**
     * Après un scan : si des favoris / playlists / écoutes pointent vers un id MediaStore disparu mais dont
     * le titre|artiste|album existe sous un nouvel id (dossier déplacé, fichiers recopiés…), on les rattache.
     * Retourne true si quelque chose a été remappé.
     */
    fun remapSongIds(current: Map<Long, String>): Boolean {
        val db = writableDatabase
        val referenced = HashSet<Long>()
        for (sql in listOf("SELECT song_id FROM favorites", "SELECT DISTINCT song_id FROM playlist_songs", "SELECT DISTINCT song_id FROM plays WHERE song_id >= 0")) {
            db.rawQuery(sql, null).use { c -> while (c.moveToNext()) referenced += c.getLong(0) }
        }
        val missing = referenced.filter { it !in current }
        var changed = false
        db.beginTransaction()
        try {
            if (missing.isNotEmpty()) {
                val byKey = HashMap<String, Long>()
                current.forEach { (id, key) -> byKey.putIfAbsent(key, id) }
                for (old in missing) {
                    val key = db.rawQuery("SELECT skey FROM known_songs WHERE song_id = ?", arrayOf(old.toString())).use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    } ?: continue
                    val new = byKey[key] ?: continue
                    val args = arrayOf(new.toString(), old.toString())
                    db.execSQL("UPDATE OR IGNORE favorites SET song_id = ? WHERE song_id = ?", args)
                    db.execSQL("DELETE FROM favorites WHERE song_id = ?", arrayOf(old.toString()))
                    db.execSQL("UPDATE playlist_songs SET song_id = ? WHERE song_id = ?", args)
                    db.execSQL("UPDATE plays SET song_id = ? WHERE song_id = ?", args)
                    changed = true
                }
            }
            val stmt = db.compileStatement("INSERT OR REPLACE INTO known_songs(song_id, skey) VALUES (?, ?)")
            current.forEach { (id, key) -> stmt.bindLong(1, id); stmt.bindString(2, key); stmt.executeInsert(); stmt.clearBindings() }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return changed
    }

    fun deleteShortPlays() { writableDatabase.delete("plays", "listened_ms < 3000", null) }

    /** Une écoute « compte » si au moins 30 s (ou la moitié du titre s'il est plus court) ont été écoutées. */
    private val playOk =
        "(CASE WHEN listened_ms >= (CASE WHEN duration_ms > 0 THEN MIN(30000, duration_ms / 2) ELSE 30000 END) THEN 1 ELSE 0 END)"

    // ---------- Écoutes ----------

    fun insertPlay(songId: Long, title: String, artist: String, album: String, startedAt: Long, durationMs: Long): Long =
        writableDatabase.insert("plays", null, ContentValues().apply {
            put("song_id", songId); put("title", title); put("artist", artist); put("album", album)
            put("started_at", startedAt); put("listened_ms", 0L); put("duration_ms", durationMs)
        })

    fun updatePlay(id: Long, listened: Long, duration: Long) {
        writableDatabase.update("plays", ContentValues().apply {
            put("listened_ms", listened); put("duration_ms", duration)
        }, "id = ?", arrayOf(id.toString()))
    }

    fun deletePlay(id: Long) { writableDatabase.delete("plays", "id = ?", arrayOf(id.toString())) }

    fun clearHistory() { writableDatabase.delete("plays", null, null) }

    fun playCounts(): Map<Long, Int> {
        val m = HashMap<Long, Int>()
        readableDatabase.rawQuery("SELECT song_id, SUM($playOk) FROM plays GROUP BY song_id", null).use { c ->
            while (c.moveToNext()) m[c.getLong(0)] = c.getInt(1)
        }
        return m
    }

    fun totals(from: Long, to: Long): Totals =
        readableDatabase.rawQuery(
            "SELECT COALESCE(SUM(listened_ms),0), COALESCE(SUM($playOk),0), COUNT(DISTINCT song_id), COUNT(DISTINCT artist) " +
                "FROM plays WHERE started_at >= ? AND started_at < ?",
            arrayOf(from.toString(), to.toString())
        ).use { c -> if (c.moveToFirst()) Totals(c.getLong(0), c.getInt(1), c.getInt(2), c.getInt(3)) else Totals(0, 0, 0, 0) }

    fun rows(from: Long, to: Long): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        readableDatabase.rawQuery(
            "SELECT started_at, listened_ms FROM plays WHERE started_at >= ? AND started_at < ?",
            arrayOf(from.toString(), to.toString())
        ).use { c -> while (c.moveToNext()) out += c.getLong(0) to c.getLong(1) }
        return out
    }

    fun top(groupBy: String, orderBy: String, from: Long, to: Long, limit: Int): List<TopRow> {
        val out = ArrayList<TopRow>()
        readableDatabase.rawQuery(
            "SELECT song_id, title, artist, album, SUM(listened_ms) AS t, SUM($playOk) AS c FROM plays " +
                "WHERE started_at >= ? AND started_at < ? GROUP BY $groupBy HAVING t > 0 ORDER BY $orderBy LIMIT $limit",
            arrayOf(from.toString(), to.toString())
        ).use { c ->
            while (c.moveToNext()) out += TopRow(
                c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "", c.getLong(4), c.getInt(5)
            )
        }
        return out
    }

    fun topSongs(from: Long, to: Long, limit: Int) =
        top("CASE WHEN song_id >= 0 THEN song_id ELSE title END", "c DESC, t DESC", from, to, limit)
    fun topArtists(from: Long, to: Long, limit: Int) = top("artist", "t DESC", from, to, limit)
    fun topAlbums(from: Long, to: Long, limit: Int) = top("album, artist", "t DESC", from, to, limit)

    fun firstPlay(): Long? = readableDatabase.rawQuery("SELECT MIN(started_at) FROM plays", null).use { c ->
        if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
    }

    fun recentSongIds(limit: Int): List<Long> {
        val out = ArrayList<Long>()
        readableDatabase.rawQuery(
            "SELECT song_id, MAX(started_at) AS m FROM plays WHERE song_id >= 0 GROUP BY song_id ORDER BY m DESC LIMIT $limit", null
        ).use { c -> while (c.moveToNext()) out += c.getLong(0) }
        return out
    }

    fun history(limit: Int): List<PlayRecord> {
        val out = ArrayList<PlayRecord>()
        readableDatabase.rawQuery(
            "SELECT id, song_id, title, artist, album, started_at, listened_ms, duration_ms FROM plays ORDER BY started_at DESC LIMIT $limit", null
        ).use { c ->
            while (c.moveToNext()) out += PlayRecord(
                c.getLong(0), c.getLong(1), c.getString(2) ?: "", c.getString(3) ?: "", c.getString(4) ?: "",
                c.getLong(5), c.getLong(6), c.getLong(7)
            )
        }
        return out
    }

    fun songStats(songId: Long): Pair<Int, Long> = readableDatabase.rawQuery(
        "SELECT COALESCE(SUM($playOk),0), COALESCE(SUM(listened_ms),0) FROM plays WHERE song_id = ?", arrayOf(songId.toString())
    ).use { c -> if (c.moveToFirst()) c.getInt(0) to c.getLong(1) else 0 to 0L }

    fun allPlays(): List<PlayRecord> = history(Int.MAX_VALUE)

    fun insertPlays(list: List<PlayRecord>): Int {
        val db = writableDatabase
        val existing = HashSet<String>()
        db.rawQuery("SELECT started_at, title FROM plays", null).use { c ->
            while (c.moveToNext()) existing += "${c.getLong(0)}|${c.getString(1)}"
        }
        var n = 0
        db.beginTransaction()
        try {
            for (r in list) {
                if (!existing.add("${r.startedAt}|${r.title}")) continue
                db.insert("plays", null, ContentValues().apply {
                    put("song_id", r.songId); put("title", r.title); put("artist", r.artist); put("album", r.album)
                    put("started_at", r.startedAt); put("listened_ms", r.listenedMs); put("duration_ms", r.durationMs)
                })
                n++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return n
    }

    // ---------- Playlists ----------

    fun playlists(): List<Playlist> {
        val songs = HashMap<Long, MutableList<Long>>()
        readableDatabase.rawQuery("SELECT playlist_id, song_id FROM playlist_songs ORDER BY playlist_id, position", null).use { c ->
            while (c.moveToNext()) songs.getOrPut(c.getLong(0)) { mutableListOf() } += c.getLong(1)
        }
        val out = ArrayList<Playlist>()
        readableDatabase.rawQuery("SELECT id, name, created FROM playlists ORDER BY created DESC", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                out += Playlist(id, c.getString(1), c.getLong(2), songs[id] ?: emptyList())
            }
        }
        return out
    }

    fun createPlaylist(name: String, created: Long = System.currentTimeMillis()): Long =
        writableDatabase.insert("playlists", null, ContentValues().apply { put("name", name); put("created", created) })

    fun renamePlaylist(id: Long, name: String) {
        writableDatabase.update("playlists", ContentValues().apply { put("name", name) }, "id = ?", arrayOf(id.toString()))
    }

    fun deletePlaylist(id: Long) {
        writableDatabase.delete("playlist_songs", "playlist_id = ?", arrayOf(id.toString()))
        writableDatabase.delete("playlists", "id = ?", arrayOf(id.toString()))
    }

    fun setPlaylistSongs(id: Long, songIds: List<Long>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("playlist_songs", "playlist_id = ?", arrayOf(id.toString()))
            songIds.forEachIndexed { i, s ->
                db.insert("playlist_songs", null, ContentValues().apply {
                    put("playlist_id", id); put("song_id", s); put("position", i)
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---------- Favoris ----------

    fun favorites(): Map<Long, Long> {
        val m = LinkedHashMap<Long, Long>()
        readableDatabase.rawQuery("SELECT song_id, added FROM favorites ORDER BY added DESC", null).use { c ->
            while (c.moveToNext()) m[c.getLong(0)] = c.getLong(1)
        }
        return m
    }

    fun addFavorite(id: Long, added: Long = System.currentTimeMillis()): Boolean =
        writableDatabase.insertWithOnConflict("favorites", null, ContentValues().apply {
            put("song_id", id); put("added", added)
        }, SQLiteDatabase.CONFLICT_IGNORE) != -1L

    fun removeFavorite(id: Long) { writableDatabase.delete("favorites", "song_id = ?", arrayOf(id.toString())) }
}
