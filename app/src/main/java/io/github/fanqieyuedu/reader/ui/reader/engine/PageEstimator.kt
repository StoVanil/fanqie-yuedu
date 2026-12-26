package io.github.fanqieyuedu.reader.ui.reader.engine

import kotlin.math.roundToInt

/**
 * Dynamically estimates overall book page count and current global page number
 * without forcing full-book layout at open time (inspired by shuchao's PageEstimator).
 */
class PageEstimator(private val totalChapters: Int) {
    private val chapterPages = mutableMapOf<Int, Int>()

    fun reset() {
        chapterPages.clear()
    }

    fun recordChapterPages(chapterIndex: Int, pageCount: Int) {
        if (pageCount > 0) {
            chapterPages[chapterIndex] = pageCount
        }
    }

    fun estimateTotalPages(): Int {
        if (totalChapters <= 0) return 1
        if (chapterPages.isEmpty()) return totalChapters * 10
        val avg = chapterPages.values.average()
        val known = chapterPages.values.sum()
        val unknownCount = (totalChapters - chapterPages.size).coerceAtLeast(0)
        return (known + unknownCount * avg).roundToInt().coerceAtLeast(1)
    }

    fun estimateGlobalPage(chapterIndex: Int, pageInChapter: Int): Int {
        val avg = if (chapterPages.isEmpty()) 10.0 else chapterPages.values.average()
        var before = 0.0
        for (i in 0 until chapterIndex.coerceIn(0, totalChapters)) {
            before += chapterPages[i]?.toDouble() ?: avg
        }
        return (before + pageInChapter + 1).roundToInt().coerceAtLeast(1)
    }

    fun progressFraction(chapterIndex: Int, pageInChapter: Int, pagesInChapter: Int): Float {
        if (totalChapters <= 0) return 0f
        val chapterFrac = (pageInChapter + 1).toFloat() / pagesInChapter.coerceAtLeast(1).toFloat()
        return ((chapterIndex + chapterFrac) / totalChapters.toFloat()).coerceIn(0f, 1f)
    }
}
