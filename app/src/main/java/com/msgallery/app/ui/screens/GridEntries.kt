package com.msgallery.app.ui.screens

import com.msgallery.app.data.MediaItem
import com.msgallery.app.data.SortOrder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One cell of the photo grid: either a full-width date header or a photo. */
sealed interface GridEntry {
    val key: String
}

data class HeaderEntry(val label: String, override val key: String) : GridEntry

/** [index] is the photo's position in the sorted list, which is what the viewer opens at. */
data class PhotoEntry(val item: MediaItem, val index: Int) : GridEntry {
    override val key: String get() = item.key
}

/**
 * Turns the sorted photo list into grid entries. For the date-based sort orders a header is
 * inserted whenever the day changes ("Today", "Yesterday", "Mon, 7 Dec", "7 Dec 2025").
 */
fun buildEntries(items: List<MediaItem>, sort: SortOrder): List<GridEntry> {
    if (!sort.groupsByDate) return items.mapIndexed { index, item -> PhotoEntry(item, index) }

    val useTaken = sort == SortOrder.TAKEN_NEWEST || sort == SortOrder.TAKEN_OLDEST
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val out = ArrayList<GridEntry>(items.size + 64)
    var lastDay: LocalDate? = null

    items.forEachIndexed { index, item ->
        val millis = if (useTaken) item.dateTaken else item.dateModified * 1000
        val day = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        if (day != lastDay) {
            out += HeaderEntry(dayLabel(day, today), "header_$day")
            lastDay = day
        }
        out += PhotoEntry(item, index)
    }
    return out
}

private fun dayLabel(day: LocalDate, today: LocalDate): String = when {
    day == today -> "Today"
    day == today.minusDays(1) -> "Yesterday"
    day.year == today.year -> day.format(DateTimeFormatter.ofPattern("EEE, d MMM"))
    else -> day.format(DateTimeFormatter.ofPattern("d MMM yyyy"))
}

/** The date label that applies at grid position [index] (the nearest header above it). */
fun labelAt(entries: List<GridEntry>, index: Int): String {
    var i = index.coerceIn(0, (entries.size - 1).coerceAtLeast(0))
    while (i >= 0) {
        val entry = entries.getOrNull(i)
        if (entry is HeaderEntry) return entry.label
        i--
    }
    return ""
}
