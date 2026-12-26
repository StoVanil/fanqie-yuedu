package io.github.fanqieyuedu.reader.ui.reader.engine

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class FontChoice(
    val id: String,
    val label: String,
    val path: String? = null,
    val useSerif: Boolean = false,
)

object FontManager {
    private val typefaceCache = ConcurrentHashMap<String, Typeface>()

    fun builtinFonts(): List<FontChoice> = listOf(
        FontChoice(id = "system_sans", label = "系统黑体", path = null, useSerif = false),
        FontChoice(id = "system_serif", label = "系统宋体/衬线", path = null, useSerif = true),
    )

    fun resolveTypeface(fontPath: String?, useSerif: Boolean): Typeface {
        if (!fontPath.isNullOrBlank()) {
            typefaceCache[fontPath]?.let { return it }
            val file = File(fontPath)
            if (file.exists() && file.canRead()) {
                return try {
                    Typeface.createFromFile(file).also { typefaceCache[fontPath] = it }
                } catch (_: Exception) {
                    if (useSerif) Typeface.SERIF else Typeface.SANS_SERIF
                }
            }
        }
        return if (useSerif) Typeface.SERIF else Typeface.SANS_SERIF
    }

    /** Copies fonts (.ttf/.otf) from a SAF directory URI into app-private `fonts/` directory for fast Typeface loading. */
    fun importFontsFromTreeUri(context: Context, treeUri: Uri): List<FontChoice> {
        val targetDir = File(context.filesDir, "fonts").apply { mkdirs() }
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val resolver = context.contentResolver
        val imported = mutableListOf<FontChoice>()

        resolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            ),
            null,
            null,
            null,
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            while (cursor.moveToNext()) {
                val childId = cursor.getString(idIdx) ?: continue
                val name = cursor.getString(nameIdx) ?: continue
                val lower = name.lowercase()
                if (!lower.endsWith(".ttf") && !lower.endsWith(".otf")) continue
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                val outFile = File(targetDir, name)
                runCatching {
                    resolver.openInputStream(docUri)?.use { input ->
                        outFile.outputStream().use { output -> input.copyTo(output) }
                    }
                    imported += FontChoice(
                        id = outFile.absolutePath,
                        label = name.substringBeforeLast('.'),
                        path = outFile.absolutePath,
                    )
                }
            }
        }
        return imported
    }

    fun listInstalledFonts(context: Context): List<FontChoice> {
        val dir = File(context.filesDir, "fonts")
        if (!dir.exists()) return builtinFonts()
        val external = dir.listFiles()
            ?.filter { it.isFile && (it.name.endsWith(".ttf", true) || it.name.endsWith(".otf", true)) }
            ?.sortedBy { it.name.lowercase() }
            ?.map { FontChoice(id = it.absolutePath, label = it.nameWithoutExtension, path = it.absolutePath) }
            .orEmpty()
        return builtinFonts() + external
    }
}
