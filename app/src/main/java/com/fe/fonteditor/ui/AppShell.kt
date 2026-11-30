package com.fe.fonteditor.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.fe.fonteditor.R
import com.fe.fonteditor.font.ContainerType
import com.fe.fonteditor.font.FontConverter
import com.fe.fonteditor.font.FontException
import com.fe.fonteditor.font.FontMerger
import com.fe.fonteditor.font.FontModel
import com.fe.fonteditor.font.SfntFont
import com.fe.fonteditor.store.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AppShell(state: AppState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var pickTarget by remember { mutableStateOf(0) } // 0=原字体 1=替换源
    var pendingSave by remember { mutableStateOf<(() -> ByteArray)?>(null) }
    var pendingName by remember { mutableStateOf("font.ttf") }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("font/ttf")
    ) { uri ->
        val builder = pendingSave
        if (uri == null || builder == null) return@rememberLauncherForActivityResult
        scope.launch {
            state.busy = true
            // 烘焙字体可能要点时间，放到后台线程算，别卡住界面
            val res = withContext(Dispatchers.Default) { runCatching { builder() } }
            res.onFailure { e ->
                state.busy = false
                val msg = if (e is OutOfMemoryError) {
                    "导出失败：内存不够。这个字体太大（字形多又要加粗时体积会翻几倍），先关掉后台应用再试，或者只调字号不加粗。"
                } else {
                    "导出失败：" + (e.message ?: e.javaClass.simpleName)
                }
                state.status = msg
                Hint.show(ctx, msg)
            }
            res.onSuccess { bytes ->
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                            ?: throw FontException("无法写入目标文件")
                    }.isSuccess
                }
                state.busy = false
                if (ok) {
                    state.status = "已导出：${pendingName}（${bytes.size / 1024} KB）"
                    state.records = Prefs.addRecord(ctx, ts() + "  导出 " + pendingName)
                    Hint.show(ctx, "导出完成：$pendingName")
                } else {
                    state.status = "导出失败，请换个保存位置再试"
                    Hint.show(ctx, "导出失败，请换个保存位置再试")
                }
            }
        }
    }

    val openLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            state.busy = true
            state.status = "正在读取文件…"
            val pair = withContext(Dispatchers.IO) { readUri(ctx, uri) }
            val bytes = pair.first
            val name = pair.second
            if (bytes == null) {
                state.busy = false
                state.status = "读取失败：无法打开该文件"
                return@launch
            }
            state.status = "正在解析 ${name}…"
            val res = withContext(Dispatchers.Default) {
                runCatching {
                    val type = FontConverter.detect(bytes)
                    val fonts = FontConverter.explode(bytes, name)
                    Triple(type, fonts, name)
                }
            }
            state.busy = false
            res.onSuccess { (type, fonts, fileName) ->
                if (pickTarget == 1) {
                    val f = fonts.firstOrNull()
                    if (f == null) {
                        state.status = "替换源里没有可用字体"
                        return@onSuccess
                    }
                    val model = runCatching { FontModel(SfntFont.parse(f.bytes)) }.getOrNull()
                    if (model == null) {
                        state.status = "替换源解析失败"
                        return@onSuccess
                    }
                    state.sourceFont = LoadedFont(f.label, f.fileName, f.bytes, model)
                    state.status = "替换源已载入：${model.familyName} ${model.subFamily}"
                    state.records = Prefs.addRecord(ctx, ts() + "  载入替换源 " + fileName)
                } else {
                    val f = fonts.firstOrNull()
                    if (f == null) {
                        state.status = "没有解析出字体"
                        return@onSuccess
                    }
                    val model = FontModel(SfntFont.parse(f.bytes))
                    state.container = type
                    state.candidates = fonts
                    state.pickedIndex = 0
                    state.baseFont = LoadedFont(f.label, f.fileName, f.bytes, model)
                    state.resetForNewFont()
                    state.status = buildString {
                        append("已载入：")
                        append(model.familyName)
                        append("  ")
                        append(model.subFamily)
                        if (fonts.size > 1) append("（容器内共 ${fonts.size} 支字体，可切换）")
                    }
                    state.records = Prefs.addRecord(ctx, ts() + "  导入 " + fileName + "（" + type.name + "）")
                    // Magisk 模块：包里是拆开装的多支字体（英文 + 中文 SC/TC/JA/KR + 符号），
                    // 直接自动合并成一支，省得用户在候选里自己挑基座。
                    if (fonts.size > 1 && (type == ContainerType.MTZ || type == ContainerType.ZIP)) {
                        scope.launch {
                            state.busy = true
                            state.status = "模块内 ${fonts.size} 支字体，正在挑基座…"
                            val idx = withContext(Dispatchers.Default) {
                                runCatching { FontMerger.pickBaseIndex(fonts.map { it.bytes }) }.getOrDefault(0)
                            }
                            val baseCand = fonts[idx]
                            val sources = fonts.filterIndexed { i, _ -> i != idx }.map { it.bytes }
                            state.pickedIndex = idx
                            state.status = "正在合并：基座 ${baseCand.label}，其余 ${sources.size} 支只补缺字…"
                            val r = withContext(Dispatchers.Default) {
                                runCatching { FontMerger.merge(baseCand.bytes, sources) }
                            }
                            state.busy = false
                            r.onSuccess { m ->
                                val model = runCatching { FontModel(SfntFont.parse(m.bytes)) }.getOrNull()
                                if (model == null) {
                                    state.status = "合并完成但回读失败，结果未采纳"
                                    return@onSuccess
                                }
                                val nm = FontConverter.sanitize(FontConverter.baseName(baseCand.fileName)) +
                                    "-合并${fonts.size}支.ttf"
                                state.baseFont = LoadedFont(baseCand.label + "（合并）", nm, m.bytes, model)
                                state.candidates = emptyList()
                                state.pickedIndex = 0
                                state.resetForNewFont()
                                state.status = "模块已合并为单支：补入 ${m.addedCodepoints} 个码位 / " +
                                    "${m.addedGlyphs} 个字形，共 ${m.glyphCount} 个字形"
                                state.records = Prefs.addRecord(ctx, ts() + "  合并模块 " + nm)
                                Hint.show(ctx, "模块字体已合并成一支")
                            }.onFailure { e ->
                                state.status = "合并失败：" + (e.message ?: e.javaClass.simpleName)
                            }
                        }
                    }
                }
            }.onFailure { e ->
                state.status = "解析失败：" + (e.message ?: e.javaClass.simpleName)
            }
        }
    }

    val dark = when (state.themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }

    // 状态栏透明后，图标颜色要跟着主题走（浅色主题用深色图标，深色主题用浅色图标）
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? android.app.Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        GlassBackdrop()

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 4.dp)) {
                Text(
                    text = "字体编辑器",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "TTF 预览 · TTC/MTZ/HWT/OTF 转 TTF · 字形替换",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 12.dp)
            ) {
                val g = glass()
                val capsuleShape = RoundedCornerShape(30.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(20.dp, capsuleShape, clip = false, ambientColor = g.shadow, spotColor = g.shadow)
                        .clip(capsuleShape)
                        .background(
                            Brush.linearGradient(
                                colors = if (g.dark) {
                                    listOf(Color(0x3DFFFFFF), Color(0x17FFFFFF))
                                } else {
                                    listOf(Color(0xFAFFFFFF), Color(0xE6FFFFFF))
                                },
                                start = Offset(0f, 0f),
                                end = Offset(820f, 260f)
                            )
                        )
                        .border(1.dp, g.stroke, capsuleShape)
                ) {
                    NavigationBar(
                        containerColor = Color.Transparent,
                        tonalElevation = 0.dp,
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        modifier = Modifier.height(72.dp)
                    ) {
                NavigationBarItem(
                    selected = state.tab == 0,
                    onClick = { state.tab = 0 },
                    icon = { Icon(painterResource(R.drawable.ic_tab_editor), contentDescription = "编辑器") },
                    label = { Text("编辑器") }
                )
                NavigationBarItem(
                    selected = state.tab == 1,
                    onClick = { state.tab = 1 },
                    icon = { Icon(painterResource(R.drawable.ic_tab_chars), contentDescription = "字符") },
                    label = { Text("字符") }
                )
                NavigationBarItem(
                    selected = state.tab == 2,
                    onClick = { state.tab = 2 },
                    icon = { Icon(painterResource(R.drawable.ic_tab_settings), contentDescription = "设置") },
                    label = { Text("设置") }
                )
                    }
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            val pickBase = {
                pickTarget = 0
                openLauncher.launch(arrayOf("*/*"))
            }
            val pickSource = {
                pickTarget = 1
                openLauncher.launch(arrayOf("*/*"))
            }
            val save: (String, () -> ByteArray) -> Unit = { name, builder ->
                pendingSave = builder
                pendingName = name
                saveLauncher.launch(name)
            }
            // 容器内多支字体 → 合并成一支（Magisk 模块那种「英文 + 中文 + 符号」拆开装的场景）
            val mergeFonts: () -> Unit = {
                val cands = state.candidates
                if (cands.size > 1 && !state.busy) {
                    scope.launch {
                        state.busy = true
                        state.status = "正在合并 ${cands.size} 支字体…"
                        val baseIdx = state.pickedIndex.coerceIn(0, cands.size - 1)
                        val baseCand = cands[baseIdx]
                        val sources = cands.filterIndexed { i, _ -> i != baseIdx }.map { it.bytes }
                        val res = withContext(Dispatchers.Default) {
                            runCatching { FontMerger.merge(baseCand.bytes, sources) }
                        }
                        val model = res.getOrNull()?.let { r ->
                            withContext(Dispatchers.Default) {
                                runCatching { FontModel(SfntFont.parse(r.bytes)) }.getOrNull()
                            }
                        }
                        state.busy = false
                        if (res.isFailure) {
                            val e = res.exceptionOrNull()
                            val msg = if (e is OutOfMemoryError) {
                                "合并失败：内存不够。这个模块太大，先关掉后台应用再试。"
                            } else {
                                "合并失败：" + (e?.message ?: "未知原因")
                            }
                            state.status = msg
                            Hint.show(ctx, msg)
                        } else if (model == null) {
                            state.status = "合并完成但回读失败，结果未采纳"
                            Hint.show(ctx, "合并后校验失败")
                        } else {
                            val r = res.getOrThrow()
                            val name = FontConverter.sanitize(FontConverter.baseName(baseCand.fileName)) + "-合并${cands.size}支.ttf"
                            state.baseFont = LoadedFont(baseCand.label + "（合并）", name, r.bytes, model)
                            state.candidates = emptyList()
                            state.pickedIndex = 0
                            state.resetForNewFont()
                            state.status = buildString {
                                append("已合并：补入 ${r.addedCodepoints} 个码位 / ${r.addedGlyphs} 个字形，共 ${r.glyphCount} 个字形")
                                if (r.skipped.isNotEmpty()) append("；跳过 ${r.skipped.size} 支（${r.skipped.first()}）")
                            }
                            state.records = Prefs.addRecord(ctx, ts() + "  合并 " + name)
                            Hint.show(ctx, "合并完成，可以继续调字号/粗细")
                        }
                    }
                }
            }
            when (state.tab) {
                0 -> EditorScreen(state, onPick = pickBase, onSave = save, onMerge = mergeFonts)
                1 -> CharsScreen(state, onPickBase = pickBase, onPickSource = pickSource, onSave = save)
                else -> SettingsScreen(state, ctx)
            }
        }
    }
    }
}

private fun ts(): String = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())

private fun readUri(ctx: Context, uri: Uri): Pair<ByteArray?, String> {
    val name = displayName(ctx, uri)
    val bytes = try {
        ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    } catch (e: Exception) {
        null
    }
    return bytes to name
}

private fun displayName(ctx: Context, uri: Uri): String {
    try {
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) {
                val n = c.getString(idx)
                if (!n.isNullOrBlank()) return n
            }
        }
    } catch (e: Exception) {
        // ignore
    }
    return uri.lastPathSegment ?: "font.ttf"
}
