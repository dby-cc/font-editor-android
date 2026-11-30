package com.fe.fonteditor.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fe.fonteditor.font.ContainerType
import com.fe.fonteditor.font.EmbeddedFont
import com.fe.fonteditor.font.FontModel

class LoadedFont(
    val label: String,
    val fileName: String,
    val bytes: ByteArray,
    val model: FontModel
)

class AppState {
    var tab by mutableStateOf(0)
    var themeMode by mutableStateOf("system")
    var exportPrefix by mutableStateOf("")

    var baseFont by mutableStateOf<LoadedFont?>(null)
    var sourceFont by mutableStateOf<LoadedFont?>(null)

    var candidates by mutableStateOf<List<EmbeddedFont>>(emptyList())
    var container by mutableStateOf(ContainerType.UNKNOWN)
    var pickedIndex by mutableStateOf(0)

    var previewText by mutableStateOf("我的爱 字体编辑 测试")
    var sizePx by mutableStateOf(70f)
    var weight by mutableStateOf(400f)
    /** 当前字体的原始字重，作为粗细滑杆的基准点 */
    var baseWeight by mutableStateOf(400f)
    var spacingPx by mutableStateOf(0f)
    var showOriginal by mutableStateOf(false)

    var keepAdvance by mutableStateOf(true)
    var overrideAll by mutableStateOf(false)
    var selectedCps by mutableStateOf<Set<Int>>(emptySet())
    var replacePreviewText by mutableStateOf("0123456789")

    var output by mutableStateOf<ByteArray?>(null)
    var outputName by mutableStateOf("")

    var status by mutableStateOf("")
    var busy by mutableStateOf(false)
    var records by mutableStateOf<List<String>>(emptyList())

    fun resetForNewFont() {
        output = null
        outputName = ""
        selectedCps = emptySet()
        overrideAll = false
        // 粗细滑杆落到这支字体自带的字重上（400 就落 400，480 就落 480）
        val w = baseFont?.model?.weightClass?.toFloat()?.coerceIn(100f, 900f) ?: 400f
        baseWeight = w
        weight = w
        sizePx = 70f
        spacingPx = 0f
        showOriginal = false
    }

    val baseModel: FontModel? get() = baseFont?.model
    val sourceModel: FontModel? get() = sourceFont?.model
}
