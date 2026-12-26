package io.github.fanqieyuedu.reader.ui.reader.engine

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import uniffi.reader_core.ChapterBlock
import uniffi.reader_core.ChapterBlockKind
import uniffi.reader_core.ChapterDocument
import kotlin.math.ceil

data class PageSlice(
    val pageIndex: Int,
    val startLine: Int,
    val endLine: Int, // exclusive
    val startCharOffset: Int,
    val endCharOffset: Int,
    val topPx: Float,
)

/**
 * Pure Kotlin helper for pagination math so it can be unit-tested on JVM without Android framework.
 */
object PaginationMath {
    fun splitLinesIntoPages(
        lineTops: IntArray,
        lineBottoms: IntArray,
        lineStarts: IntArray,
        lineEnds: IntArray,
        viewportHeightPx: Int,
    ): List<PageSlice> {
        val lineCount = lineTops.size
        if (lineCount == 0 || viewportHeightPx <= 0) {
            return listOf(PageSlice(0, 0, 0, 0, 0, 0f))
        }
        val pages = mutableListOf<PageSlice>()
        var pageStartLine = 0
        while (pageStartLine < lineCount) {
            val pageTop = lineTops[pageStartLine]
            var line = pageStartLine
            while (line < lineCount) {
                val height = lineBottoms[line] - pageTop
                if (height > viewportHeightPx && line > pageStartLine) {
                    break
                }
                line++
            }
            val endLine = line.coerceAtLeast(pageStartLine + 1)
            pages += PageSlice(
                pageIndex = pages.size,
                startLine = pageStartLine,
                endLine = endLine,
                startCharOffset = lineStarts[pageStartLine],
                endCharOffset = lineEnds[endLine - 1],
                topPx = pageTop.toFloat(),
            )
            pageStartLine = endLine
        }
        return pages
    }

    fun findPageIndexForOffset(pages: List<PageSlice>, charOffset: Int): Int {
        if (pages.isEmpty()) return 0
        val idx = pages.indexOfFirst { charOffset >= it.startCharOffset && charOffset < it.endCharOffset }
        if (idx >= 0) return idx
        if (charOffset >= pages.last().endCharOffset) return pages.lastIndex
        return 0
    }
}

/**
 * Inspired by shuchao's ChapterLayout: builds one StaticLayout per chapter (no WebView),
 * slices into exact pages, and keeps UTF-16 offsets identical to Rust's `plain_text`.
 */
class ChapterLayout(
    val bookId: String,
    val chapterIndex: Int,
    val title: String,
    val totalChapters: Int,
    val plainText: String,
    val params: TextParams,
    val staticLayout: StaticLayout,
    val pages: List<PageSlice>,
) {
    val pageCount: Int get() = pages.size.coerceAtLeast(1)

    fun startOffset(pageIndex: Int): Int =
        pages.getOrNull(pageIndex.coerceIn(0, pages.lastIndex))?.startCharOffset ?: 0

    fun pageOfOffset(charOffset: Int): Int = PaginationMath.findPageIndexForOffset(pages, charOffset)

    fun snippetAt(pageIndex: Int, maxChars: Int = 36): String {
        val slice = pages.getOrNull(pageIndex.coerceIn(0, pages.lastIndex)) ?: return title
        val s = slice.startCharOffset.coerceIn(0, plainText.length)
        val e = slice.endCharOffset.coerceIn(s, plainText.length)
        return plainText.substring(s, e).replace('\n', ' ').trim().take(maxChars)
    }

    fun drawPage(
        canvas: Canvas,
        pageIndex: Int,
        highlightStart: Int = -1,
        highlightEnd: Int = -1,
        highlightColor: Int = 0,
    ) {
        val safePage = pageIndex.coerceIn(0, pages.lastIndex)
        val slice = pages[safePage]
        val bottomPx = if (slice.endLine > slice.startLine) {
            staticLayout.getLineBottom(slice.endLine - 1).toFloat()
        } else {
            params.contentHeightPx.toFloat()
        }

        canvas.save()
        canvas.clipRect(0f, 0f, params.contentWidthPx.toFloat(), bottomPx - slice.topPx)
        canvas.translate(0f, -slice.topPx)

        // Draw active TTS sentence highlight directly beneath text glyphs
        if (highlightStart >= 0 && highlightEnd > highlightStart && highlightColor != 0) {
            val clampedStart = highlightStart.coerceIn(0, plainText.length)
            val clampedEnd = highlightEnd.coerceIn(clampedStart, plainText.length)
            if (clampedEnd > slice.startCharOffset && clampedStart < slice.endCharOffset) {
                val path = Path()
                staticLayout.getSelectionPath(clampedStart, clampedEnd, path)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = highlightColor
                    style = Paint.Style.FILL
                }
                canvas.drawPath(path, paint)
            }
        }

        staticLayout.draw(canvas)
        canvas.restore()
    }

    companion object {
        fun build(doc: ChapterDocument, params: TextParams): ChapterLayout {
            val ssb = buildSpannable(doc.blocks, params)
            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = params.textColor
                textSize = params.textSizePx
                typeface = params.typeface
                isFakeBoldText = params.fakeBold
                isSubpixelText = true
            }

            val builder = StaticLayout.Builder
                .obtain(ssb, 0, ssb.length, textPaint, params.contentWidthPx.coerceAtLeast(100))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, params.lineSpacingMultiplier)
                .setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
            }

            val layout = builder.build()
            val n = layout.lineCount
            val tops = IntArray(n) { layout.getLineTop(it) }
            val bottoms = IntArray(n) { layout.getLineBottom(it) }
            val starts = IntArray(n) { layout.getLineStart(it) }
            val ends = IntArray(n) { layout.getLineEnd(it) }
            val pages = PaginationMath.splitLinesIntoPages(
                lineTops = tops,
                lineBottoms = bottoms,
                lineStarts = starts,
                lineEnds = ends,
                viewportHeightPx = params.contentHeightPx,
            )

            return ChapterLayout(
                bookId = doc.bookId,
                chapterIndex = doc.chapterIndex.toInt(),
                title = doc.title,
                totalChapters = doc.totalChapters.toInt(),
                plainText = doc.plainText,
                params = params,
                staticLayout = layout,
                pages = pages,
            )
        }

        /**
         * Preserves EXACT UTF-16 character parity with Rust `join_blocks_plain_text(blocks)`
         * (single `\n` between blocks, zero extra injected characters).
         */
        private fun buildSpannable(blocks: List<ChapterBlock>, params: TextParams): SpannableStringBuilder {
            val ssb = SpannableStringBuilder()
            val indentPx = if (params.indentFirstLine) ceil(params.textSizePx * 2f).toInt() else 0
            val quoteIndentPx = ceil(params.textSizePx * 1.4f).toInt()

            blocks.forEachIndexed { index, block ->
                if (index > 0) {
                    ssb.append('\n')
                }
                val start = ssb.length
                ssb.append(block.text)
                val end = ssb.length
                if (end > start) {
                    when (block.kind) {
                        ChapterBlockKind.HEADING -> {
                            ssb.setSpan(RelativeSizeSpan(1.32f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            ssb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        ChapterBlockKind.QUOTE -> {
                            ssb.setSpan(LeadingMarginSpan.Standard(quoteIndentPx, quoteIndentPx), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            ssb.setSpan(StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        ChapterBlockKind.PARAGRAPH -> {
                            if (indentPx > 0 && !block.text.startsWith("　")) {
                                ssb.setSpan(LeadingMarginSpan.Standard(indentPx, 0), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            }
                        }
                        ChapterBlockKind.FOOTNOTE -> {
                            ssb.setSpan(RelativeSizeSpan(0.88f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        ChapterBlockKind.IMAGE -> {
                            ssb.setSpan(RelativeSizeSpan(0.85f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                    }
                }
            }
            return ssb
        }
    }
}
