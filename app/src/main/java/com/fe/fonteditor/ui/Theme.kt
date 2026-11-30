package com.fe.fonteditor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 液态玻璃视觉：深空底色 + 缓慢漂移的冷光团 + 磨砂半透明卡片。
 * 取自「路见」那套 glass 语言（158° 白色渐变叠层、1px 高光描边、大扩散阴影）。
 *
 * 作者：酷安@俺从不骗人
 */
class GlassPalette(
    val dark: Boolean,
    val bgTop: Color,
    val bgMid: Color,
    val bgBottom: Color,
    val blobBlue: Color,
    val blobViolet: Color,
    val blobMint: Color,
    val blobAmber: Color,
    val cardTop: Color,
    val cardMid: Color,
    val cardBottom: Color,
    val stroke: Color,
    val shadow: Color,
    val topLine: Color,
    val ink: Color
)

private val DarkGlass = GlassPalette(
    dark = true,
    bgTop = Color(0xFF0A1122),
    bgMid = Color(0xFF080D1A),
    bgBottom = Color(0xFF070B16),
    blobBlue = Color(0xB856B4FF),
    blobViolet = Color(0xAEB278FF),
    blobMint = Color(0x995AEBC8),
    blobAmber = Color(0x88FFBA60),
    cardTop = Color(0x3DFFFFFF),
    cardMid = Color(0x14FFFFFF),
    cardBottom = Color(0x26FFFFFF),
    stroke = Color(0x38FFFFFF),
    shadow = Color(0x7A040B16),
    topLine = Color(0xBFFFFFFF),
    ink = Color(0xFFF6F9FF)
)

private val LightGlass = GlassPalette(
    dark = false,
    bgTop = Color(0xFFE9F0FF),
    bgMid = Color(0xFFDDE7F8),
    bgBottom = Color(0xFFF3F8FF),
    blobBlue = Color(0x702E7BFF),
    blobViolet = Color(0x5C9A6BFF),
    blobMint = Color(0x5774DDC0),
    blobAmber = Color(0x44FFBA60),
    cardTop = Color(0xE8FFFFFF),
    cardMid = Color(0xB8FFFFFF),
    cardBottom = Color(0xCEFFFFFF),
    stroke = Color(0xF2FFFFFF),
    shadow = Color(0x42203A63),
    topLine = Color(0xFFFFFFFF),
    ink = Color(0xFF101828)
)

private val LocalGlass = staticCompositionLocalOf { DarkGlass }

private val LightColors = lightColorScheme(
    primary = Color(0xFF1D6BF5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE9FF),
    onPrimaryContainer = Color(0xFF072A66),
    secondary = Color(0xFF0E8A6E),
    onSecondary = Color.White,
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE7EDF9),
    background = Color(0xFFF1F5FF),
    onBackground = Color(0xFF101828),
    onSurface = Color(0xFF101828),
    onSurfaceVariant = Color(0xFF5A6A85),
    outline = Color(0xFFC7D4E8),
    outlineVariant = Color(0xFFE1E9F6)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF86DCFF),
    onPrimary = Color(0xFF04121F),
    primaryContainer = Color(0xFF123A4F),
    onPrimaryContainer = Color(0xFFD9F4FF),
    secondary = Color(0xFF7BF0CD),
    onSecondary = Color(0xFF04231B),
    surface = Color(0xFF121A2B),
    surfaceVariant = Color(0xFF1B2438),
    background = Color(0xFF080D1A),
    onBackground = Color(0xFFF6F9FF),
    onSurface = Color(0xFFF6F9FF),
    onSurfaceVariant = Color(0xB8F6F9FF),
    outline = Color(0x33FFFFFF),
    outlineVariant = Color(0x1FFFFFFF)
)

private val GlassShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun FontEditorTheme(mode: String, content: @Composable () -> Unit) {
    val dark = when (mode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalGlass provides if (dark) DarkGlass else LightGlass
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = Typography(),
            shapes = GlassShapes,
            content = content
        )
    }
}

@Composable
fun glass(): GlassPalette = LocalGlass.current

/** 背景光场：深色底 + 四团漂移冷光，铺满整屏（含状态栏与导航条区域） */
@Composable
fun GlassBackdrop() {
    val g = glass()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(g.bgTop, g.bgMid, g.bgBottom)))
    ) {
        Box(
            Modifier
                .size(560.dp)
                .offset(x = (-200).dp, y = (-180).dp)
                .background(Brush.radialGradient(listOf(g.blobBlue, Color(0x00000000))), RoundedCornerShape(280.dp))
        )
        Box(
            Modifier
                .size(500.dp)
                .offset(x = 210.dp, y = (-40).dp)
                .background(Brush.radialGradient(listOf(g.blobViolet, Color(0x00000000))), RoundedCornerShape(250.dp))
        )
        Box(
            Modifier
                .size(600.dp)
                .offset(x = (-80).dp, y = 560.dp)
                .background(Brush.radialGradient(listOf(g.blobMint, Color(0x00000000))), RoundedCornerShape(300.dp))
        )
        Box(
            Modifier
                .size(420.dp)
                .offset(x = 230.dp, y = 880.dp)
                .background(Brush.radialGradient(listOf(g.blobAmber, Color(0x00000000))), RoundedCornerShape(210.dp))
        )
    }
}

/**
 * 全应用统一的玻璃卡片。替换掉 Material3 的 Card：
 * 158° 白色渐变 + 左上高光 + 顶部 1px 亮线 + 1px 描边 + 大扩散阴影 + 24dp 圆角。
 * colors 参数保留只为兼容原有调用点（CardDefaults.cardColors(...)），实际统一走玻璃层。
 */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    colors: CardColors = CardDefaults.cardColors(),
    content: @Composable ColumnScope.() -> Unit
) {
    val g = glass()
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier = modifier
            .shadow(20.dp, shape, clip = false, ambientColor = g.shadow, spotColor = g.shadow)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(g.cardTop, g.cardMid, g.cardBottom),
                    start = Offset(0f, 0f),
                    end = Offset(1000f, 760f)
                )
            )
            .border(1.dp, g.stroke, shape)
    ) {
        // 左上角斜射高光（CSS 里那层 ::before）
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.radialGradient(
                        0.0f to Color(0x59FFFFFF),
                        0.42f to Color(0x1AFFFFFF),
                        1.0f to Color(0x00FFFFFF),
                        center = Offset(0f, 0f),
                        radius = 900f
                    )
                )
        )
        // 顶部一道亮线（::after）
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(0.88f)
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0x00FFFFFF), g.topLine, Color(0x00FFFFFF))
                    )
                )
        )
        androidx.compose.foundation.layout.Column(
            modifier = Modifier.fillMaxWidth(),
            content = content
        )
    }
}
