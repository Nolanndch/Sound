package com.onde.music.data

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

class Repository(private val ctx: Context, val db: OndeDb, private val settings: Settings) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val io = Dispatchers.IO

    val library = MutableStateFlow(Library())
    val scanning = MutableStateFlow(false)
    val scanned = MutableStateFlow(false)
    val playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val favorites = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val playCounts = MutableStateFlow<Map<Long, Int>>(emptyMap())
    val statsVersion = MutableStateFlow(0)

    private var started = false
    private var refreshJob: Job? = null

    fun start() {
        if (started) return
        started = true
        refresh()
        loadUserData()
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { refresh(2500) }
        }
        runCatching {
            ctx.contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        }
    }

    fun refresh(delayMs: Long = 0) {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(delayMs)
            scanning.value = true
            val songs = withContext(io) {
                runCatching {
                    MediaScanner.scan(ctx, settings.minDuration.value, settings.hideVoice.value, settings.excluded.value)
                }.getOrDefault(emptyList())
            }
            val lib = withContext(Dispatchers.Default) { Library.build(songs) }
            val remapped = withContext(io) {
                runCatching { db.remapSongIds(lib.songs.associate { it.id to songKey(it) }) }.getOrDefault(false)
            }
            library.value = lib
            if (remapped) { loadUserData(); notifyStatsChanged() }
            scanning.value = false
            scanned.value = true
        }
    }

    private fun loadUserData() {
        scope.launch {
            playlists.value = withContext(io) { db.playlists() }
            favorites.value = withContext(io) { db.favorites() }
            playCounts.value = withContext(io) { db.playCounts() }
        }
    }

    fun notifyStatsChanged() {
        statsVersion.value = statsVersion.value + 1
        scope.launch { playCounts.value = withContext(io) { db.playCounts() } }
    }

    // ---------- Favoris ----------

    fun isFavorite(id: Long) = favorites.value.containsKey(id)

    fun toggleFavorite(id: Long) {
        val now = favorites.value
        val liked = now.containsKey(id)
        favorites.value = if (liked) now - id else mapOf(id to System.currentTimeMillis()) + now
        scope.launch(io) { if (liked) db.removeFavorite(id) else db.addFavorite(id) }
    }

    // ---------- Playlists ----------

    private suspend fun reloadPlaylists() { playlists.value = withContext(io) { db.playlists() } }

    fun createPlaylist(name: String, songIds: List<Long> = emptyList(), onDone: (Long) -> Unit = {}) {
        scope.launch {
            val id = withContext(io) {
                db.createPlaylist(name).also { if (songIds.isNotEmpty()) db.setPlaylistSongs(it, songIds.distinct()) }
            }
            reloadPlaylists()
            onDone(id)
        }
    }

    fun renamePlaylist(id: Long, name: String) {
        scope.launch { withContext(io) { db.renamePlaylist(id, name) }; reloadPlaylists() }
    }

    fun deletePlaylist(id: Long) {
        scope.launch { withContext(io) { db.deletePlaylist(id) }; reloadPlaylists() }
    }

    fun addToPlaylist(id: Long, songIds: List<Long>, onDone: (Int) -> Unit = {}) {
        scope.launch {
            val current = playlists.value.firstOrNull { it.id == id }?.songIds ?: emptyList()
            val existing = current.toSet()
            val toAdd = songIds.distinct().filter { it !in existing }
            if (toAdd.isNotEmpty()) {
                withContext(io) { db.setPlaylistSongs(id, current + toAdd) }
                reloadPlaylists()
            }
            onDone(toAdd.size)
        }
    }

    fun setPlaylistSongs(id: Long, songIds: List<Long>) {
        playlists.value = playlists.value.map { if (it.id == id) it.copy(songIds = songIds) else it }
        scope.launch { withContext(io) { db.setPlaylistSongs(id, songIds) } }
    }

    fun removeFromPlaylist(id: Long, position: Int) {
        val pl = playlists.value.firstOrNull { it.id == id } ?: return
        if (position !in pl.songIds.indices) return
        setPlaylistSongs(id, pl.songIds.toMutableList().apply { removeAt(position) })
    }

    // ---------- Statistiques ----------

    suspend fun homeData(lib: Library): HomeData = withContext(io) {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = Long.MAX_VALUE
        HomeData(
            todayMs = db.totals(ms(today), end).ms,
            weekMs = db.totals(ms(today.with(DayOfWeek.MONDAY)), end).ms,
            yearMs = db.totals(ms(today.withDayOfYear(1)), end).ms,
            recent = db.recentSongIds(20).mapNotNull { lib.byId[it] },
            top = db.topSongs(ms(today.minusDays(30)), end, 10).mapNotNull { lib.byId[it.songId] }.distinctBy { it.id },
        )
    }

    suspend fun periodStats(kind: PeriodKind, offset: Int): PeriodStats = withContext(io) {
        val zone = ZoneId.systemDefault()
        val r = rangeOf(kind, offset, db.firstPlay())
        val rows = db.rows(r.from, r.to)
        val buckets = LongArray(r.labels.size)
        val hours = LongArray(24)
        val days = HashSet<Long>()
        for ((t, listened) in rows) {
            val b = bucketOf(kind, t, zone, r.firstYear)
            if (b in buckets.indices) buckets[b] += listened
            val d = Instant.ofEpochMilli(t).atZone(zone)
            hours[d.hour] += listened
            if (listened > 0) days += d.toLocalDate().toEpochDay()
        }
        val tot = db.totals(r.from, r.to)
        // Pour la période en cours, on compare au même moment de la période précédente (pas à la période entière).
        val prev = if (kind == PeriodKind.ALL) null else rangeOf(kind, offset - 1, null).let { p ->
            val to = if (offset == 0) p.from + (System.currentTimeMillis() - r.from) else p.to
            db.totals(p.from, minOf(to, p.to)).ms
        }
        fun map(l: List<TopRow>) = l.map { TopItem(it.songId, it.title, it.artist, it.album, it.ms, it.plays) }
        PeriodStats(
            title = r.title,
            totalMs = tot.ms,
            plays = tot.plays,
            songs = tot.songs,
            artists = tot.artists,
            buckets = buckets.toList(),
            labels = r.labels,
            labelStep = r.labelStep,
            highlight = r.highlight,
            hours = hours.toList(),
            topSongs = map(db.topSongs(r.from, r.to, 10)),
            topArtists = map(db.topArtists(r.from, r.to, 5)),
            topAlbums = map(db.topAlbums(r.from, r.to, 5)),
            prevMs = prev,
            avgPerDayMs = if (r.elapsedDays > 0) tot.ms / r.elapsedDays else 0,
            activeDays = days.size,
        )
    }

    suspend fun streaks(): Streaks = withContext(io) {
        val zone = ZoneId.systemDefault()
        val perDay = HashMap<Long, Long>()
        for ((t, listened) in db.rows(0, Long.MAX_VALUE)) {
            val d = Instant.ofEpochMilli(t).atZone(zone).toLocalDate().toEpochDay()
            perDay[d] = (perDay[d] ?: 0) + listened
        }
        val active = perDay.filterValues { it >= 30_000 }.keys
        if (active.isEmpty()) return@withContext Streaks(0, 0, 0)
        val today = LocalDate.now(zone).toEpochDay()
        var cur = 0
        var d = if (today in active) today else today - 1
        while (d in active) { cur++; d-- }
        var best = 0
        var run = 0
        var last = Long.MIN_VALUE
        for (day in active.sorted()) {
            run = if (day == last + 1) run + 1 else 1
            if (run > best) best = run
            last = day
        }
        Streaks(cur, best, active.size)
    }

    suspend fun history(limit: Int): List<PlayRecord> = withContext(io) { db.history(limit) }

    suspend fun songStats(id: Long): Pair<Int, Long> = withContext(io) { db.songStats(id) }

    fun clearHistory() {
        scope.launch { withContext(io) { db.clearHistory() }; notifyStatsChanged() }
    }

    suspend fun smartSongs(kind: SmartKind): List<Song> = withContext(Dispatchers.Default) {
        val lib = library.value
        val counts = playCounts.value
        val day = LocalDate.now().toEpochDay()
        when (kind) {
            SmartKind.FAVORITES -> favorites.value.entries.sortedByDescending { it.value }.mapNotNull { lib.byId[it.key] }
            SmartKind.MOST_PLAYED -> counts.entries.filter { it.value > 0 }.sortedByDescending { it.value }
                .mapNotNull { lib.byId[it.key] }.take(100)
            SmartKind.RECENT_ADDED -> lib.songs.sortedByDescending { it.dateAdded }.take(100)
            SmartKind.RECENT_PLAYED -> withContext(io) { db.recentSongIds(100) }.mapNotNull { lib.byId[it] }
            SmartKind.NEVER_PLAYED -> lib.songs.filter { (counts[it.id] ?: 0) == 0 }.shuffled(Random(day))
            SmartKind.DAILY_MIX -> {
                val rnd = Random(day)
                val loved = (counts.entries.filter { it.value > 0 }.sortedByDescending { it.value }.take(60).mapNotNull { lib.byId[it.key] } +
                    favorites.value.keys.mapNotNull { lib.byId[it] }).distinctBy { it.id }.shuffled(rnd).take(30)
                val gems = lib.songs.shuffled(rnd).take(40)
                (loved + gems).distinctBy { it.id }.shuffled(rnd).take(50)
            }
        }
    }

    // ---------- Sauvegarde ----------

    private fun songKey(s: Song) = "${s.title.normalized()}|${s.artist.normalized()}|${s.album.normalized()}"

    suspend fun exportBackup(uri: Uri): Boolean = withContext(io) {
        runCatching {
            val lib = library.value
            fun songJson(id: Long) = JSONObject().apply {
                put("id", id)
                lib.byId[id]?.let { put("title", it.title); put("artist", it.artist) }
            }
            val root = JSONObject()
            root.put("app", "onde"); root.put("version", 1); root.put("exported", System.currentTimeMillis())
            root.put("playlists", JSONArray().apply {
                db.playlists().forEach { p ->
                    put(JSONObject().apply {
                        put("name", p.name); put("created", p.created)
                        put("songs", JSONArray().apply { p.songIds.forEach { put(songJson(it)) } })
                    })
                }
            })
            root.put("favorites", JSONArray().apply {
                db.favorites().forEach { (id, added) -> put(songJson(id).put("added", added)) }
            })
            root.put("plays", JSONArray().apply {
                db.allPlays().forEach { r ->
                    put(JSONArray().apply {
                        put(r.songId); put(r.title); put(r.artist); put(r.album)
                        put(r.startedAt); put(r.listenedMs); put(r.durationMs)
                    })
                }
            })
            ctx.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(root.toString()) }
            true
        }.getOrDefault(false)
    }

    suspend fun importBackup(uri: Uri): String = withContext(io) {
        runCatching {
            val text = ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val root = JSONObject(text)
            require(root.optString("app") == "onde") { "fichier invalide" }
            val lib = library.value
            val byKey = lib.songs.associateBy { "${it.title.normalized()}|${it.artist.normalized()}" }
            fun resolve(o: JSONObject): Long? {
                val id = o.optLong("id", -1)
                val title = o.optString("title", "")
                val artist = o.optString("artist", "")
                val direct = lib.byId[id]
                if (direct != null && (title.isEmpty() || direct.title.normalized() == title.normalized())) return id
                // Pas de repli sur un id identique mais un autre titre : ce serait un autre morceau.
                return byKey["${title.normalized()}|${artist.normalized()}"]?.id
            }
            val pls = root.optJSONArray("playlists") ?: JSONArray()
            val existing = db.playlists().map { "${it.name}|${it.created}" }.toSet()
            var plCount = 0
            for (i in 0 until pls.length()) {
                val p = pls.getJSONObject(i)
                if ("${p.getString("name")}|${p.optLong("created")}" in existing) continue
                plCount++
                val songs = p.getJSONArray("songs")
                val ids = (0 until songs.length()).mapNotNull { resolve(songs.getJSONObject(it)) }
                val id = db.createPlaylist(p.getString("name"), p.optLong("created", System.currentTimeMillis()))
                db.setPlaylistSongs(id, ids)
            }
            val favs = root.optJSONArray("favorites") ?: JSONArray()
            var favCount = 0
            for (i in 0 until favs.length()) {
                val o = favs.getJSONObject(i)
                resolve(o)?.let { if (db.addFavorite(it, o.optLong("added", System.currentTimeMillis()))) favCount++ }
            }
            val plays = root.optJSONArray("plays") ?: JSONArray()
            val records = (0 until plays.length()).map { i ->
                val a = plays.getJSONArray(i)
                val title = a.getString(1)
                val artist = a.getString(2)
                val sid = resolve(JSONObject().put("id", a.getLong(0)).put("title", title).put("artist", artist)) ?: -1L
                PlayRecord(0, sid, title, artist, a.getString(3), a.getLong(4), a.getLong(5), a.getLong(6))
            }
            val added = db.insertPlays(records)
            withContext(Dispatchers.Main) { loadUserData(); notifyStatsChanged() }
            "Importé : ${plural(plCount, "playlist")}, $favCount titres likés, ${plural(added, "écoute")}"
        }.getOrElse { "Import impossible : ${it.message ?: "fichier illisible"}" }
    }
}
