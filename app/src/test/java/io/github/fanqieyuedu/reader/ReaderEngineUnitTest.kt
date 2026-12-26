package io.github.fanqieyuedu.reader

import io.github.fanqieyuedu.reader.ui.reader.engine.PageEstimator
import io.github.fanqieyuedu.reader.ui.reader.engine.PageHint
import io.github.fanqieyuedu.reader.ui.reader.engine.PaginationMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ReaderEngineUnitTest {

    @Test
    fun paginationSplitsLinesByViewportHeight() {
        val tops = intArrayOf(0, 40, 80, 120, 160)
        val bottoms = intArrayOf(40, 80, 120, 160, 200)
        val starts = intArrayOf(0, 10, 20, 30, 40)
        val ends = intArrayOf(10, 20, 30, 40, 50)

        val pages = PaginationMath.splitLinesIntoPages(tops, bottoms, starts, ends, viewportHeightPx = 90)
        assertEquals(3, pages.size)
        assertEquals(0, pages[0].startCharOffset)
        assertEquals(20, pages[0].endCharOffset)
        assertEquals(20, pages[1].startCharOffset)
        assertEquals(40, pages[1].endCharOffset)
        assertEquals(40, pages[2].startCharOffset)
        assertEquals(50, pages[2].endCharOffset)

        assertEquals(0, PaginationMath.findPageIndexForOffset(pages, 5))
        assertEquals(1, PaginationMath.findPageIndexForOffset(pages, 25))
        assertEquals(2, PaginationMath.findPageIndexForOffset(pages, 49))
    }

    @Test
    fun pageHintRoundTripsJson() {
        val original = PageHint(key = "a1b2c3d4e5f6", page = 4, pages = 12)
        val parsed = PageHint.fromJson(original.toJson())
        assertNotNull(parsed)
        assertEquals(original, parsed)
    }

    @Test
    fun pageEstimatorProgressStaysBounded() {
        val estimator = PageEstimator(totalChapters = 4)
        estimator.recordChapterPages(0, 8)
        estimator.recordChapterPages(1, 12)
        assertEquals(40, estimator.estimateTotalPages())
        assertEquals(9, estimator.estimateGlobalPage(1, 0))
        val frac = estimator.progressFraction(chapterIndex = 3, pageInChapter = 9, pagesInChapter = 10)
        assertEquals(1.0f, frac, 0.001f)
    }
}
