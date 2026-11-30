package com.mownload.app

/** Storage manager logic (pure + unit-tested): biggest files and likely duplicates in the history. */
object StorageReport {

    fun totalBytes(items: List<HistoryItem>) = items.sumOf { it.sizeBytes }

    fun biggest(items: List<HistoryItem>, n: Int = 10) = items.sortedByDescending { it.sizeBytes }.take(n)

    /** "07 - My Song (Official Video)" and "My song  (official video)" are the same title. */
    fun normalizeTitle(t: String): String =
        t.lowercase().replace(Regex("^\\s*\\d{1,4}\\s*-\\s*"), "").replace(Regex("\\s+"), " ").trim()

    /**
     * Groups of 2+ downloads that are probably the same thing: same source link, or the same title
     * with sizes within 5% (e.g. downloaded twice). The newest of each group is listed first.
     */
    fun duplicates(items: List<HistoryItem>): List<List<HistoryItem>> {
        val groups = mutableListOf<MutableList<HistoryItem>>()
        for (it in items.sortedByDescending { h -> h.time }) {
            val g = groups.firstOrNull { g -> g.any { o -> sameThing(o, it) } }
            if (g != null) g += it else groups += mutableListOf(it)
        }
        return groups.filter { it.size > 1 }
    }

    private fun sameThing(a: HistoryItem, b: HistoryItem): Boolean {
        val sameKind = a.fileName.substringAfterLast('.').equals(b.fileName.substringAfterLast('.'), true)
        if (!sameKind) return false
        if (a.sourceUrl.isNotEmpty() && a.sourceUrl == b.sourceUrl && a.quality == b.quality) return true
        if (normalizeTitle(a.title) != normalizeTitle(b.title)) return false
        val big = maxOf(a.sizeBytes, b.sizeBytes).coerceAtLeast(1)
        return kotlin.math.abs(a.sizeBytes - b.sizeBytes) * 100 / big <= 5
    }
}
