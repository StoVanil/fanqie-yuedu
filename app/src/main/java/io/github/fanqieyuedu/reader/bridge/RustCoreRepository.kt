package io.github.fanqieyuedu.reader.bridge

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.reader_core.BookSortOrder
import uniffi.reader_core.BookSummary
import uniffi.reader_core.BookmarkItem
import uniffi.reader_core.ChapterDocument
import uniffi.reader_core.ChapterMeta
import uniffi.reader_core.CoreEngine
import uniffi.reader_core.ProviderConfigInfo
import uniffi.reader_core.ReadingProgress
import uniffi.reader_core.AudioProgress
import uniffi.reader_core.ReplaceRuleItem
import uniffi.reader_core.ShelfInfo
import uniffi.reader_core.StorageStats
import uniffi.reader_core.TtsSentence
import java.io.File
import java.util.UUID

class RustCoreRepository(private val context: Context) {
    private val engine: CoreEngine by lazy {
        val dir = File(context.filesDir, "reader_core").apply { mkdirs() }
        CoreEngine(dir.absolutePath)
    }

    suspend fun listBooks(
        shelfId: String?,
        query: String? = null,
        sortOrder: BookSortOrder = BookSortOrder.RECENT_READ,
    ): List<BookSummary> = withContext(Dispatchers.IO) {
        engine.listBooks(shelfId, query, sortOrder)
    }

    suspend fun getBook(bookId: String): BookSummary = withContext(Dispatchers.IO) {
        engine.getBook(bookId)
    }

    suspend fun deleteBook(bookId: String) = withContext(Dispatchers.IO) {
        engine.deleteBook(bookId)
    }

    suspend fun setBookPinned(bookId: String, pinned: Boolean) = withContext(Dispatchers.IO) {
        engine.setBookPinned(bookId, pinned)
    }

    suspend fun listShelves(): List<ShelfInfo> = withContext(Dispatchers.IO) {
        engine.listShelves()
    }

    suspend fun createShelf(name: String): ShelfInfo = withContext(Dispatchers.IO) {
        engine.createShelf(name)
    }

    suspend fun deleteShelf(shelfId: String) = withContext(Dispatchers.IO) {
        engine.deleteShelf(shelfId)
    }

    suspend fun setBookShelves(bookId: String, shelfIds: List<String>) = withContext(Dispatchers.IO) {
        engine.setBookShelves(bookId, shelfIds)
    }

    suspend fun seedDemoBook(): BookSummary = withContext(Dispatchers.IO) {
        engine.seedDemoBook()
    }

    suspend fun importDocumentUri(uri: Uri): BookSummary = withContext(Dispatchers.IO) {
        val displayName = resolveDisplayName(uri) ?: "imported_${System.currentTimeMillis()}.txt"
        val lower = displayName.lowercase()
        val ext = when {
            lower.endsWith(".epub") -> "epub"
            else -> "txt"
        }
        val titleHint = displayName.substringBeforeLast('.', missingDelimiterValue = displayName)
        val dstDir = File(engine.getImportedBooksDir()).apply { mkdirs() }
        val dstFile = File(dstDir, "${UUID.randomUUID()}.$ext")
        context.contentResolver.openInputStream(uri)?.use { input ->
            dstFile.outputStream().use { output -> input.copyTo(output) }
        } ?: error("无法读取所选文件：$displayName")

        if (ext == "epub") {
            engine.importLocalEpub(dstFile.absolutePath, titleHint)
        } else {
            engine.importLocalTxt(dstFile.absolutePath, titleHint, null)
        }
    }

    suspend fun listChapters(bookId: String): List<ChapterMeta> = withContext(Dispatchers.IO) {
        engine.listChapters(bookId)
    }

    suspend fun loadChapter(bookId: String, chapterIndex: Int): ChapterDocument = withContext(Dispatchers.IO) {
        engine.loadChapter(bookId, chapterIndex.toUInt())
    }

    suspend fun getChapterSentences(bookId: String, chapterIndex: Int): List<TtsSentence> = withContext(Dispatchers.IO) {
        engine.getChapterSentences(bookId, chapterIndex.toUInt())
    }

    suspend fun saveReadingProgress(bookId: String, chapterIndex: Int, charOffset: Int, pageHintJson: String?) =
        withContext(Dispatchers.IO) {
            engine.saveReadingProgress(
                ReadingProgress(
                    bookId = bookId,
                    chapterIndex = chapterIndex.toUInt(),
                    charOffset = charOffset.coerceAtLeast(0).toUInt(),
                    pageHintJson = pageHintJson,
                ),
            )
        }

    suspend fun saveAudioProgress(bookId: String, chapterIndex: Int, positionMs: Long) =
        withContext(Dispatchers.IO) {
            engine.saveAudioProgress(
                AudioProgress(
                    bookId = bookId,
                    chapterIndex = chapterIndex.toUInt(),
                    positionMs = positionMs.coerceAtLeast(0L),
                ),
            )
        }

    suspend fun addBookmark(
        bookId: String,
        chapterIndex: Int,
        chapterTitle: String,
        charOffset: Int,
        snippet: String,
        note: String? = null,
    ): BookmarkItem = withContext(Dispatchers.IO) {
        engine.addBookmark(bookId, chapterIndex.toUInt(), chapterTitle, charOffset.coerceAtLeast(0).toUInt(), snippet, note)
    }

    suspend fun listBookmarks(bookId: String): List<BookmarkItem> = withContext(Dispatchers.IO) {
        engine.listBookmarks(bookId)
    }

    suspend fun deleteBookmark(bookmarkId: String) = withContext(Dispatchers.IO) {
        engine.deleteBookmark(bookmarkId)
    }

    suspend fun listReplaceRules(): List<ReplaceRuleItem> = withContext(Dispatchers.IO) {
        engine.listReplaceRules()
    }

    suspend fun upsertReplaceRule(rule: ReplaceRuleItem): ReplaceRuleItem = withContext(Dispatchers.IO) {
        engine.upsertReplaceRule(rule)
    }

    suspend fun deleteReplaceRule(ruleId: String) = withContext(Dispatchers.IO) {
        engine.deleteReplaceRule(ruleId)
    }

    suspend fun clearTempCache(): Int = withContext(Dispatchers.IO) {
        engine.clearTempCache().toInt()
    }

    suspend fun clearOfflineCache(bookId: String? = null): Int = withContext(Dispatchers.IO) {
        engine.clearOfflineCache(bookId).toInt()
    }

    suspend fun getStorageStats(): StorageStats = withContext(Dispatchers.IO) {
        engine.getStorageStats()
    }

    suspend fun listProviderConfigs(): List<ProviderConfigInfo> = withContext(Dispatchers.IO) {
        engine.listProviderConfigs()
    }

    suspend fun updateProviderEndpoint(providerId: String, endpointUrl: String, enabled: Boolean) =
        withContext(Dispatchers.IO) {
            engine.updateProviderEndpoint(providerId, endpointUrl, enabled)
        }

    fun resolveDisplayName(uri: Uri): String? {
        return context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment
    }
}
