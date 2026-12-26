package io.github.fanqieyuedu.reader.ui.reader.engine

import io.github.fanqieyuedu.reader.bridge.RustCoreRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TextPage(
    val layout: ChapterLayout,
    val pageIndex: Int,
    val globalPage: Int,
    val globalTotalPages: Int,
    val progressFraction: Float,
) {
    val chapterIndex: Int get() = layout.chapterIndex
    val chapterTitle: String get() = layout.title
    val pageCountInChapter: Int get() = layout.pageCount
    val charOffset: Int get() = layout.startOffset(pageIndex)
    val pageHint: PageHint get() = PageHint(layout.params.key, pageIndex, layout.pageCount)
}

sealed interface TextSpot {
    data class Offset(val charOffset: Int) : TextSpot
    data object LastPage : TextSpot
}

/**
 * Coordinates async chapter loading, StaticLayout pagination, neighbor pre-layout,
 * and zero-jank synchronous intra-chapter page turning.
 */
class TextEngine(
    private val scope: CoroutineScope,
    private val repo: RustCoreRepository,
    val bookId: String,
    private val totalChapters: Int,
    startChapter: Int,
    startOffset: Int,
    private val onProgressChanged: (chapterIndex: Int, charOffset: Int, hint: PageHint) -> Unit,
) {
    private val estimator = PageEstimator(totalChapters)
    private val cache = LinkedHashMap<Int, ChapterLayout>()
    private val _page = MutableStateFlow<TextPage?>(null)
    val page: StateFlow<TextPage?> = _page.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var params: TextParams? = null
    private var target: Pair<Int, TextSpot> = startChapter.coerceIn(0, (totalChapters - 1).coerceAtLeast(0)) to TextSpot.Offset(startOffset)
    private var activeJob: Job? = null
    private var prefetchJob: Job? = null

    fun setParams(next: TextParams) {
        if (next == params || next.contentWidthPx <= 0 || next.contentHeightPx <= 0) return
        params = next
        cache.clear()
        estimator.reset()
        _page.value?.let { current ->
            target = current.chapterIndex to TextSpot.Offset(current.charOffset)
        }
        loadTarget()
    }

    fun invalidateCurrentAndReload() {
        cache.clear()
        estimator.reset()
        _page.value?.let { current ->
            target = current.chapterIndex to TextSpot.Offset(current.charOffset)
        }
        loadTarget()
    }

    /** Returns false if already at the boundary of the entire book. */
    fun turn(forward: Boolean): Boolean {
        val current = _page.value ?: return true
        val nextPage = current.pageIndex + if (forward) 1 else -1
        if (nextPage in 0 until current.pageCountInChapter) {
            emitPage(current.layout, nextPage)
            return true
        }
        if (forward && current.chapterIndex + 1 < totalChapters) {
            jumpTo(current.chapterIndex + 1, TextSpot.Offset(0))
            return true
        }
        if (!forward && current.chapterIndex > 0) {
            jumpTo(current.chapterIndex - 1, TextSpot.LastPage)
            return true
        }
        return false
    }

    fun jumpTo(chapterIndex: Int, spot: TextSpot) {
        val safeChapter = chapterIndex.coerceIn(0, (totalChapters - 1).coerceAtLeast(0))
        target = safeChapter to spot
        val cached = cache[safeChapter]
        if (cached != null && cached.params == params) {
            val pageIdx = resolvePageIndex(cached, spot)
            emitPage(cached, pageIdx)
            prefetchNeighbors(safeChapter)
            return
        }
        loadTarget()
    }

    /** Called by TTS listener so the reader automatically flips pages to keep active sentence visible. */
    fun followSpeech(chapterIndex: Int, charOffset: Int) {
        val current = _page.value
        if (current != null && current.chapterIndex == chapterIndex) {
            val targetPage = current.layout.pageOfOffset(charOffset)
            if (targetPage != current.pageIndex) {
                emitPage(current.layout, targetPage)
            }
        } else {
            jumpTo(chapterIndex, TextSpot.Offset(charOffset))
        }
    }

    private fun loadTarget() {
        val currentParams = params ?: return
        val (chapterIdx, spot) = target
        activeJob?.cancel()
        activeJob = scope.launch {
            _isLoading.value = true
            _error.value = null
            try {
                val layout = layoutChapter(chapterIdx, currentParams)
                if (params != currentParams || target.first != chapterIdx) return@launch
                cache[chapterIdx] = layout
                trimCache(chapterIdx)
                val pageIdx = resolvePageIndex(layout, spot)
                emitPage(layout, pageIdx)
                prefetchNeighbors(chapterIdx)
            } catch (e: Exception) {
                _error.value = e.message ?: "章节加载失败"
            } finally {
                _isLoading.value = false
            }
        }
    }

    private fun prefetchNeighbors(centerChapter: Int) {
        val currentParams = params ?: return
        prefetchJob?.cancel()
        prefetchJob = scope.launch(Dispatchers.Default) {
            for (neighbor in listOf(centerChapter + 1, centerChapter - 1)) {
                if (neighbor !in 0 until totalChapters) continue
                if (cache.containsKey(neighbor)) continue
                runCatching {
                    val layout = layoutChapter(neighbor, currentParams)
                    withContext(Dispatchers.Main.immediate) {
                        if (params == currentParams) {
                            cache[neighbor] = layout
                            trimCache(centerChapter)
                        }
                    }
                }
            }
        }
    }

    private suspend fun layoutChapter(chapterIndex: Int, currentParams: TextParams): ChapterLayout {
        val doc = repo.loadChapter(bookId, chapterIndex)
        val built = withContext(Dispatchers.Default) {
            ChapterLayout.build(doc, currentParams)
        }
        estimator.recordChapterPages(chapterIndex, built.pageCount)
        return built
    }

    private fun resolvePageIndex(layout: ChapterLayout, spot: TextSpot): Int = when (spot) {
        is TextSpot.LastPage -> (layout.pageCount - 1).coerceAtLeast(0)
        is TextSpot.Offset -> layout.pageOfOffset(spot.charOffset)
    }

    private fun emitPage(layout: ChapterLayout, pageIndex: Int) {
        val safePage = pageIndex.coerceIn(0, layout.pageCount - 1)
        val textPage = TextPage(
            layout = layout,
            pageIndex = safePage,
            globalPage = estimator.estimateGlobalPage(layout.chapterIndex, safePage),
            globalTotalPages = estimator.estimateTotalPages(),
            progressFraction = estimator.progressFraction(layout.chapterIndex, safePage, layout.pageCount),
        )
        _page.value = textPage
        onProgressChanged(textPage.chapterIndex, textPage.charOffset, textPage.pageHint)
    }

    private fun trimCache(center: Int) {
        val keysToRemove = cache.keys.filter { kotlin.math.abs(it - center) > 2 }
        keysToRemove.forEach { cache.remove(it) }
    }
}
