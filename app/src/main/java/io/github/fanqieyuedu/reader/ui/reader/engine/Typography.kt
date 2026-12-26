package io.github.fanqieyuedu.reader.ui.reader.engine

import android.graphics.Color
import android.graphics.Typeface
import java.security.MessageDigest

enum class PaperTheme(
    val id: String,
    val label: String,
    val backgroundColor: Int,
    val textColor: Int,
    val secondaryTextColor: Int,
    val highlightColor: Int,
    val isDark: Boolean,
) {
    PAPER_WHITE("white", "纯净白", 0xFFFCFCFA.toInt(), 0xFF1C1C1E.toInt(), 0xFF6E6E73.toInt(), 0x44FF5E3A, false),
    WARM_PARCHMENT("warm", "羊皮纸", 0xFFF4ECD8.toInt(), 0xFF33291E.toInt(), 0xFF7B6B56.toInt(), 0x44D97706, false),
    EYE_GREEN("green", "护眼绿", 0xFFCDE5D0.toInt(), 0xFF1F2D22.toInt(), 0xFF4F6653.toInt(), 0x442E7D32, false),
    NIGHT_GRAY("night", "柔和夜", 0xFF1C1D21.toInt(), 0xFFC8CBD2.toInt(), 0xFF7A7F8A.toInt(), 0x55FF7A59, true),
    OLED_BLACK("oled", "纯黑", 0xFF000000.toInt(), 0xFFB8BCC4.toInt(), 0xFF666A73.toInt(), 0x55FF7A59, true),
    EINK_HIGH_CONTRAST("eink", "墨水屏", Color.WHITE, Color.BLACK, Color.BLACK, 0x33000000, false);

    companion object {
        fun fromId(id: String): PaperTheme = entries.firstOrNull { it.id == id } ?: WARM_PARCHMENT
    }
}

enum class PageTurnMode(val id: String, val label: String) {
    INSTANT("instant", "瞬切"),
    SLIDE("slide", "平移"),
    COVER("cover", "覆盖"),
    SCROLL("scroll", "滚动");

    companion object {
        fun fromId(id: String): PageTurnMode = entries.firstOrNull { it.id == id } ?: SLIDE
    }
}

data class ReaderSettings(
    val fontSizeSp: Float = 19f,
    val lineSpacingMultiplier: Float = 1.6f,
    val paragraphSpacingDp: Float = 10f,
    val horizontalPaddingDp: Float = 20f,
    val verticalPaddingDp: Float = 16f,
    val fontPath: String? = null,
    val useSerif: Boolean = false,
    val indentFirstLine: Boolean = true,
    val fakeBold: Boolean = false,
    val paperTheme: PaperTheme = PaperTheme.WARM_PARCHMENT,
    val pageTurnMode: PageTurnMode = PageTurnMode.SLIDE,
    val volumeKeyPaging: Boolean = true,
    val eInkMode: Boolean = false,
) {
    fun effectiveTheme(): PaperTheme = if (eInkMode) PaperTheme.EINK_HIGH_CONTRAST else paperTheme
    fun effectiveTurnMode(): PageTurnMode = if (eInkMode) PageTurnMode.INSTANT else pageTurnMode
}

data class TextParams(
    val contentWidthPx: Int,
    val contentHeightPx: Int,
    val textSizePx: Float,
    val lineSpacingMultiplier: Float,
    val paragraphSpacingPx: Float,
    val indentFirstLine: Boolean,
    val fakeBold: Boolean,
    val textColor: Int,
    val typeface: Typeface,
    val fontKey: String,
    val key: String,
) {
    companion object {
        fun create(
            contentWidthPx: Int,
            contentHeightPx: Int,
            density: Float,
            scaledDensity: Float,
            settings: ReaderSettings,
            typeface: Typeface,
            fontKey: String,
        ): TextParams {
            val textSizePx = settings.fontSizeSp * scaledDensity
            val paraSpacePx = settings.paragraphSpacingDp * density
            val theme = settings.effectiveTheme()
            val raw = "$contentWidthPx|$contentHeightPx|${textSizePx.toInt()}|${settings.lineSpacingMultiplier}|${paraSpacePx.toInt()}|${settings.indentFirstLine}|${settings.fakeBold}|$fontKey"
            val key = sha1Short(raw)
            return TextParams(
                contentWidthPx = contentWidthPx,
                contentHeightPx = contentHeightPx,
                textSizePx = textSizePx,
                lineSpacingMultiplier = settings.lineSpacingMultiplier,
                paragraphSpacingPx = paraSpacePx,
                indentFirstLine = settings.indentFirstLine,
                fakeBold = settings.fakeBold,
                textColor = theme.textColor,
                typeface = typeface,
                fontKey = fontKey,
                key = key,
            )
        }

        private fun sha1Short(input: String): String {
            val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray())
            return digest.take(6).joinToString("") { "%02x".format(it) }
        }
    }
}

data class PageHint(
    val key: String,
    val page: Int,
    val pages: Int,
) {
    fun toJson(): String = """{"key":"$key","page":$page,"pages":$pages}"""

    companion object {
        fun fromJson(json: String?): PageHint? {
            if (json.isNullOrBlank()) return null
            val keyMatch = Regex(""""key"\s*:\s*"([^"]+)"""").find(json) ?: return null
            val pageMatch = Regex(""""page"\s*:\s*(\d+)""").find(json) ?: return null
            val pagesMatch = Regex(""""pages"\s*:\s*(\d+)""").find(json) ?: return null
            return PageHint(
                key = keyMatch.groupValues[1],
                page = pageMatch.groupValues[1].toIntOrNull() ?: 0,
                pages = pagesMatch.groupValues[1].toIntOrNull() ?: 1,
            )
        }
    }
}
