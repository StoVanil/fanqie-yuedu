package io.github.fanqieyuedu.reader.ui.theme

import android.app.Activity
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

val LocalEInkMode = staticCompositionLocalOf { false }

private object NoIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        object : Modifier.Node(), DrawModifierNode {
            override fun ContentDrawScope.draw() {
                drawContent()
            }
        }

    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = System.identityHashCode(this)
}

val ColorSchemeModeOptions = listOf(
    "跟随系统",
    "浅色模式",
    "深色模式",
    "Monet 动态跟随",
    "Monet 浅色",
    "Monet 深色",
)

fun colorSchemeModeForIndex(index: Int): ColorSchemeMode = when (index) {
    1 -> ColorSchemeMode.Light
    2 -> ColorSchemeMode.Dark
    3 -> ColorSchemeMode.MonetSystem
    4 -> ColorSchemeMode.MonetLight
    5 -> ColorSchemeMode.MonetDark
    else -> ColorSchemeMode.System
}

@Composable
fun FanqieYueduTheme(
    colorSchemeModeIndex: Int,
    eInkMode: Boolean,
    squircleEnabled: Boolean = true,
    overrideDarkStatusBarIcons: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val effectiveMode = if (eInkMode) ColorSchemeMode.Light else colorSchemeModeForIndex(colorSchemeModeIndex)
    val systemDark = isSystemInDarkTheme()
    val effectiveDark = when (effectiveMode) {
        ColorSchemeMode.Light, ColorSchemeMode.MonetLight -> false
        ColorSchemeMode.Dark, ColorSchemeMode.MonetDark -> true
        ColorSchemeMode.System, ColorSchemeMode.MonetSystem -> systemDark
    }

    val keyColor = if (eInkMode) Color(0xFF000000) else Color(0xFFFF5E3A)
    val controller = remember(effectiveMode, effectiveDark, keyColor) {
        ThemeController(
            colorSchemeMode = effectiveMode,
            keyColor = keyColor,
            paletteStyle = ThemePaletteStyle.Vibrant,
            isDark = effectiveDark,
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        val darkIcons = overrideDarkStatusBarIcons ?: !effectiveDark
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = darkIcons
            insetsController.isAppearanceLightNavigationBars = darkIcons
        }
    }

    MiuixTheme(controller = controller) {
        if (eInkMode) {
            CompositionLocalProvider(
                LocalSquircleEnabled provides false,
                LocalEInkMode provides true,
                LocalIndication provides NoIndication,
            ) {
                content()
            }
        } else {
            CompositionLocalProvider(
                LocalSquircleEnabled provides squircleEnabled,
                LocalEInkMode provides false,
            ) {
                content()
            }
        }
    }
}
