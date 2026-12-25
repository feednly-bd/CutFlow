package com.example.model

/**
 * Pure ordering logic for the media picker. Videos and photos are queried as two separate
 * newest-first pages; the grid shows one list, so the pages are merged by date without
 * re-sorting the whole library. A first page merged this way is exactly the head of the
 * full merged list, so items never jump position when the background full load lands.
 */
object GalleryMerge {

    /** Merge two lists that are each sorted by [date] descending into one descending list. Ties keep [a] first. */
    fun <T> newestFirst(a: List<T>, b: List<T>, date: (T) -> Long): List<T> {
        if (a.isEmpty()) return b
        if (b.isEmpty()) return a
        val out = ArrayList<T>(a.size + b.size)
        var i = 0
        var j = 0
        while (i < a.size && j < b.size) {
            if (date(a[i]) >= date(b[j])) out += a[i++] else out += b[j++]
        }
        while (i < a.size) out += a[i++]
        while (j < b.size) out += b[j++]
        return out
    }
}
