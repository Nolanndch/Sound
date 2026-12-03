package com.onde.music.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class PeriodKind(val label: String) { WEEK("Semaine"), MONTH("Mois"), YEAR("Année"), ALL("Total") }

data class TopItem(val songId: Long, val title: String, val artist: String, val album: String, val ms: Long, val plays: Int)

data class PeriodStats(
    val title: String,
    val totalMs: Long,
    val plays: Int,
    val songs: Int,
    val artists: Int,
    val buckets: List<Long>,
    val labels: List<String>,
    val labelStep: Int,
    val highlight: Int,
    val hours: List<Long>,
    val topSongs: List<TopItem>,
    val topArtists: List<TopItem>,
    val topAlbums: List<TopItem>,
    val prevMs: Long?,
    val avgPerDayMs: Long,
    val activeDays: Int,
)

data class Streaks(val current: Int, val best: Int, val totalDays: Int)

data class HomeData(
    val todayMs: Long = 0,
    val weekMs: Long = 0,
    val yearMs: Long = 0,
    val recent: List<Song> = emptyList(),
    val top: List<Song> = emptyList(),
)

data class StatsRange(
    val from: Long,
    val to: Long,
    val title: String,
    val labels: List<String>,
    val labelStep: Int,
    val elapsedDays: Int,
    val highlight: Int,
    val firstYear: Int,
)

private val FR = Locale.FRENCH

private fun monthShort(d: LocalDate) = d.month.getDisplayName(TextStyle.SHORT, FR)

fun rangeOf(kind: PeriodKind, offset: Int, firstPlay: Long?): StatsRange {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
    fun elapsed(start: LocalDate, end: LocalDate): Int = when {
        today.isBefore(start) -> 0
        !today.isBefore(end) -> ChronoUnit.DAYS.between(start, end).toInt()
        else -> ChronoUnit.DAYS.between(start, today).toInt() + 1
    }
    return when (kind) {
        PeriodKind.WEEK -> {
            val start = today.with(DayOfWeek.MONDAY).plusWeeks(offset.toLong())
            val end = start.plusWeeks(1)
            val last = end.minusDays(1)
            val title = when (offset) {
                0 -> "Cette semaine"
                -1 -> "La semaine dernière"
                else -> "Du ${start.dayOfMonth} ${monthShort(start)} au ${last.dayOfMonth} ${monthShort(last)}"
            }
            StatsRange(ms(start), ms(end), title, listOf("L", "M", "M", "J", "V", "S", "D"), 1,
                elapsed(start, end), if (offset == 0) today.dayOfWeek.value - 1 else -1, today.year)
        }
        PeriodKind.MONTH -> {
            val start = today.withDayOfMonth(1).plusMonths(offset.toLong())
            val end = start.plusMonths(1)
            val name = start.month.getDisplayName(TextStyle.FULL_STANDALONE, FR).capitalizeFirst()
            val title = if (offset == 0) "Ce mois-ci · $name" else "$name ${start.year}"
            StatsRange(ms(start), ms(end), title, (1..start.lengthOfMonth()).map { it.toString() }, 5,
                elapsed(start, end), if (offset == 0) today.dayOfMonth - 1 else -1, today.year)
        }
        PeriodKind.YEAR -> {
            val start = today.withDayOfYear(1).plusYears(offset.toLong())
            val end = start.plusYears(1)
            StatsRange(ms(start), ms(end), if (offset == 0) "Cette année · ${start.year}" else "Année ${start.year}",
                listOf("J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D"), 1,
                elapsed(start, end), if (offset == 0) today.monthValue - 1 else -1, today.year)
        }
        PeriodKind.ALL -> {
            val first = firstPlay?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: today
            val years = (first.year..today.year).map { it.toString() }
            StatsRange(0L, Long.MAX_VALUE, "Depuis le début", years, 1,
                ChronoUnit.DAYS.between(first, today).toInt() + 1, years.lastIndex, first.year)
        }
    }
}

fun bucketOf(kind: PeriodKind, t: Long, zone: ZoneId, firstYear: Int): Int {
    val d = Instant.ofEpochMilli(t).atZone(zone)
    return when (kind) {
        PeriodKind.WEEK -> d.dayOfWeek.value - 1
        PeriodKind.MONTH -> d.dayOfMonth - 1
        PeriodKind.YEAR -> d.monthValue - 1
        PeriodKind.ALL -> d.year - firstYear
    }
}
