package com.onde.music.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream

/** Une ligne de paroles. [timeMs] = -1 pour des paroles non synchronisées. */
data class LyricLine(val timeMs: Long, val text: String)

data class Lyrics(val lines: List<LyricLine>, val synced: Boolean, val source: String)

private val TIME_TAG = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
private val WORD_TAG = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")
private val OFFSET_TAG = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
private val META_TAG = Regex("""^\[[a-zA-Z#]+:.*]$""")

/** Lit du LRC ([mm:ss.xx] texte). Sans horodatage, renvoie des paroles simples. */
fun parseLrc(raw: String, source: String): Lyrics? {
    val text = raw.replace("\r\n", "\n").replace('\r', '\n').trimStart('﻿').trim()
    if (text.isBlank()) return null
    val offset = OFFSET_TAG.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val timed = ArrayList<LyricLine>()
    val plain = ArrayList<String>()
    for (line in text.lines()) {
        val tags = TIME_TAG.findAll(line).toList()
        if (tags.isEmpty()) {
            val l = line.trim()
            if (META_TAG.matches(l)) continue
            plain += l
            continue
        }
        val content = line.substring(tags.last().range.last + 1).replace(WORD_TAG, "").trim()
        for (t in tags) {
            val m = t.groupValues[1].toLong()
            val s = t.groupValues[2].toLong()
            val f = t.groupValues[3]
            val ms = when (f.length) {
                0 -> 0L
                1 -> f.toLong() * 100
                2 -> f.toLong() * 10
                else -> f.take(3).toLong()
            }
            timed += LyricLine((m * 60_000 + s * 1_000 + ms - offset).coerceAtLeast(0), content)
        }
    }
    if (timed.size >= 2) return Lyrics(timed.sortedBy { it.timeMs }, true, source)
    val lines = plain.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
    return if (lines.isEmpty()) null else Lyrics(lines.map { LyricLine(-1, it) }, false, source)
}

/** Paroles intégrées aux MP3 : cadres ID3v2 SYLT (synchronisées) et USLT (texte, parfois au format LRC). */
object Id3Lyrics {
    fun read(ctx: Context, uri: Uri): Lyrics? = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { parse(BufferedInputStream(it)) }
    }.getOrNull()

    private fun parse(input: InputStream): Lyrics? {
        val header = ByteArray(10)
        if (readFully(input, header) < 10) return null
        if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) return null
        val major = header[3].toInt()
        if (major !in 2..4) return null
        val flags = header[5].toInt() and 0xff
        val size = syncsafe(header, 6)
        if (size <= 0 || size > 64 * 1024 * 1024) return null
        var tag = ByteArray(size)
        if (readFully(input, tag) < size) return null
        if (flags and 0x80 != 0 && major < 4) tag = unsync(tag)
        var p = 0
        if (flags and 0x40 != 0 && major >= 3) p += if (major == 4) syncsafe(tag, 0) else int32(tag, 0) + 4
        val idLen = if (major == 2) 3 else 4
        val hdrLen = if (major == 2) 6 else 10
        var uslt: Lyrics? = null
        var sylt: Lyrics? = null
        while (p + hdrLen <= tag.size && tag[p].toInt() != 0) {
            val id = String(tag, p, idLen, Charsets.ISO_8859_1)
            val frameSize = when (major) {
                2 -> ((tag[p + 3].toInt() and 0xff) shl 16) or ((tag[p + 4].toInt() and 0xff) shl 8) or (tag[p + 5].toInt() and 0xff)
                4 -> syncsafe(tag, p + 4)
                else -> int32(tag, p + 4)
            }
            val frameFlags = if (major >= 3) ((tag[p + 8].toInt() and 0xff) shl 8) or (tag[p + 9].toInt() and 0xff) else 0
            p += hdrLen
            if (frameSize <= 0 || p + frameSize > tag.size) break
            var data = tag.copyOfRange(p, p + frameSize)
            p += frameSize
            if (id != "USLT" && id != "ULT" && id != "SYLT" && id != "SLT") continue
            if (major == 4) {
                if (frameFlags and 0x000C != 0) continue // compressé / chiffré
                if (frameFlags and 0x0002 != 0) data = unsync(data)
                if (frameFlags and 0x0001 != 0 && data.size > 4) data = data.copyOfRange(4, data.size)
            } else if (major == 3 && frameFlags and 0x00C0 != 0) continue
            runCatching {
                when (id) {
                    "USLT", "ULT" -> if (uslt == null) uslt = parseUslt(data)
                    else -> if (sylt == null) sylt = parseSylt(data)
                }
            }
        }
        return listOfNotNull(sylt, uslt).firstOrNull { it.synced } ?: uslt ?: sylt
    }

    private fun parseUslt(d: ByteArray): Lyrics? {
        if (d.size < 5) return null
        val enc = d[0].toInt()
        val descEnd = terminator(d, 4, enc)
        val start = (descEnd + termLen(enc)).coerceAtMost(d.size)
        return parseLrc(decode(d, start, d.size, enc), "Paroles intégrées au fichier")
    }

    private fun parseSylt(d: ByteArray): Lyrics? {
        if (d.size < 7) return null
        val enc = d[0].toInt()
        if (d[4].toInt() != 2) return null // horodatage en millisecondes uniquement
        var p = terminator(d, 6, enc) + termLen(enc)
        val lines = ArrayList<LyricLine>()
        while (p < d.size) {
            val end = terminator(d, p, enc)
            val text = decode(d, p, end, enc).trim('\n', '\r', ' ')
            p = end + termLen(enc)
            if (p + 4 > d.size) break
            val t = int32(d, p).toLong()
            p += 4
            lines += LyricLine(t, text)
        }
        return if (lines.size >= 2) Lyrics(lines.sortedBy { it.timeMs }, true, "Paroles synchronisées intégrées") else null
    }

    private fun termLen(enc: Int) = if (enc == 1 || enc == 2) 2 else 1

    private fun terminator(d: ByteArray, from: Int, enc: Int): Int {
        if (enc == 1 || enc == 2) {
            var i = from
            while (i + 1 < d.size) {
                if (d[i].toInt() == 0 && d[i + 1].toInt() == 0) return i
                i += 2
            }
            return d.size
        }
        var i = from
        while (i < d.size) {
            if (d[i].toInt() == 0) return i
            i++
        }
        return d.size
    }

    private fun decode(d: ByteArray, from: Int, to: Int, enc: Int): String {
        if (to <= from) return ""
        val cs = when (enc) {
            0 -> Charsets.ISO_8859_1
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        return String(d, from, to - from, cs)
    }

    private fun syncsafe(b: ByteArray, o: Int) =
        ((b[o].toInt() and 0x7f) shl 21) or ((b[o + 1].toInt() and 0x7f) shl 14) or ((b[o + 2].toInt() and 0x7f) shl 7) or (b[o + 3].toInt() and 0x7f)

    private fun int32(b: ByteArray, o: Int) =
        ((b[o].toInt() and 0xff) shl 24) or ((b[o + 1].toInt() and 0xff) shl 16) or ((b[o + 2].toInt() and 0xff) shl 8) or (b[o + 3].toInt() and 0xff)

    private fun unsync(b: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(b.size)
        var i = 0
        while (i < b.size) {
            out.write(b[i].toInt())
            if ((b[i].toInt() and 0xff) == 0xff && i + 1 < b.size && b[i + 1].toInt() == 0) i++
            i++
        }
        return out.toByteArray()
    }

    private fun readFully(input: InputStream, buf: ByteArray): Int {
        var n = 0
        while (n < buf.size) {
            val r = input.read(buf, n, buf.size - n)
            if (r < 0) break
            n += r
        }
        return n
    }
}

/**
 * Trouve les paroles d'un titre, par ordre de priorité :
 * fichier .lrc importé pour ce titre → .lrc à côté du MP3 → dossier de paroles choisi → paroles intégrées (ID3).
 * Les paroles synchronisées sont toujours préférées au texte simple.
 */
class LyricsRepository(private val ctx: Context, private val settings: Settings) {
    private val none = Any()
    private val cache = LruCache<Long, Any>(80)
    private val dir = File(ctx.filesDir, "paroles").apply { mkdirs() }
    @Volatile private var index: Map<String, Uri>? = null
    @Volatile private var indexedTree: String? = null

    /** Change quand des paroles sont importées ou que le dossier change : l'interface recharge. */
    val version = MutableStateFlow(0)

    suspend fun get(song: Song): Lyrics? = withContext(Dispatchers.IO) {
        cache.get(song.id)?.let { return@withContext it as? Lyrics }
        val found = load(song)
        cache.put(song.id, found ?: none)
        found
    }

    private fun load(song: Song): Lyrics? {
        val candidates = sequence {
            File(dir, "${song.id}.lrc").takeIf { it.exists() }?.let { f ->
                runCatching { parseLrc(f.readText(), "Fichier .lrc importé") }.getOrNull()?.let { yield(it) }
            }
            runCatching {
                File(song.path.substringBeforeLast('.') + ".lrc").takeIf { it.canRead() }?.readText()
            }.getOrNull()?.let { t -> parseLrc(t, "Fichier .lrc")?.let { yield(it) } }
            folderLyrics(song)?.let { yield(it) }
            Id3Lyrics.read(ctx, song.uri)?.let { yield(it) }
        }
        var plain: Lyrics? = null
        for (c in candidates) {
            if (c.synced) return c
            if (plain == null) plain = c
        }
        return plain
    }

    private fun folderLyrics(song: Song): Lyrics? {
        val tree = settings.lyricsFolder.value ?: return null
        val idx = indexFor(tree)
        val base = song.path.substringAfterLast('/').substringBeforeLast('.')
        val keys = listOf(base, "${song.artist} - ${song.title}", "${song.title} - ${song.artist}", song.title)
        val uri = keys.firstNotNullOfOrNull { idx[key(it)] } ?: return null
        return runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull()?.let { parseLrc(it, "Dossier de paroles") }
    }

    private fun key(s: String) = s.normalized().replace(Regex("[^a-z0-9]+"), " ").trim()

    @Synchronized
    private fun indexFor(tree: String): Map<String, Uri> {
        if (indexedTree == tree) index?.let { return it }
        val out = HashMap<String, Uri>()
        runCatching {
            val treeUri = Uri.parse(tree)
            val stack = ArrayDeque<String>()
            stack.add(DocumentsContract.getTreeDocumentId(treeUri))
            var visited = 0
            while (stack.isNotEmpty() && visited < 3000) {
                val docId = stack.removeLast()
                visited++
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
                ctx.contentResolver.query(
                    children,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                    ),
                    null, null, null,
                )?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) stack.add(id)
                        else if (name.endsWith(".lrc", ignoreCase = true)) {
                            out[key(name.substringBeforeLast('.'))] = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                        }
                    }
                }
            }
        }
        index = out
        indexedTree = tree
        return out
    }

    /** Nombre de fichiers .lrc trouvés dans le dossier choisi. */
    suspend fun folderCount(): Int = withContext(Dispatchers.IO) {
        settings.lyricsFolder.value?.let { indexFor(it).size } ?: 0
    }

    /** Associe un fichier .lrc choisi par l'utilisateur à un titre. */
    suspend fun import(song: Song, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val text = runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull() ?: return@withContext false
        if (parseLrc(text, "") == null) return@withContext false
        File(dir, "${song.id}.lrc").writeText(text)
        cache.remove(song.id)
        version.value++
        true
    }

    suspend fun removeImported(song: Song) = withContext(Dispatchers.IO) {
        File(dir, "${song.id}.lrc").delete()
        cache.remove(song.id)
        version.value++
    }

    fun hasImported(song: Song) = File(dir, "${song.id}.lrc").exists()

    /** À appeler quand le dossier de paroles change. */
    fun reset() {
        index = null
        indexedTree = null
        cache.evictAll()
        version.value++
    }
}
