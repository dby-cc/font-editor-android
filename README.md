# 字体编辑器 · FontEditor

## 项目手记

### 路见：出门前那一屏，把该看的都看完

> #项目 路见：出门前那一屏，把该看的都看完
>
> 我给「路见」定的目标很简单：出门前 30 秒，不用在几个 App 之间来回切。打开页面，定位会自动落到当前城市，油价、充电价、天气、路况和一句路上的话排在同一屏里。
>
> 油价按省份取当地参考价，顺手算加满 50L 大约要多少钱；充电价按市区快充、高速服务区和家用谷电分场景估算，还能算出充满 60 度和每公里电费。天气换算成能见度与路面情况，时段换算成路段状况，12122 和地图路况入口也直接放在手边。
>
> 整个项目是纯前端：没有后端、没有账号、不收集数据。下载 index.html 双击就能用，也可以装成约 160KB 的 WebView 小 App。
>
> github.com/dby-cc/lujian

![路见功能界面](docs/project-lujian-ui.png)

### FontEditor：把字体编辑完整搬进手机

> #项目 FontEditor：把字体编辑完整搬进手机
>
> 「字体编辑器 FontEditor」是一款纯本机 Android 字体工具：导入、改字号和字重、替换字形、导出 TTF，全程不联网，也不上传任何字体文件。
>
> 编辑器支持 TTF/OTF/TTC/MTZ/HWT 和 ZIP，自动拆开 TTC 子字体、解包 MTZ/HWT 内部字体；双联预览可以同时看原字体和修改后，字号 10–200、字距和预览文字都能调。粗细滑杆覆盖 100–900，导出时会把字号与粗细真正烘焙进轮廓，而不是只在预览里做样子。
>
> 字符页更实用：导入第二支字体作为替换源，按共同码位整批或逐个替换，还能保留原字宽，排版不至于走形。
>
> github.com/dby-cc/font-editor-android

![字体编辑器功能界面](docs/project-font-editor-ui.png)

一个纯本机的 Android 字体编辑工具：导入系统字体、按字号/粗细重新烘焙轮廓、换字形，然后导出 TTF。
全部在手机上完成，没有服务器、没有 WebView、不上传任何文件。

![图标](图标预览.png)

## 功能

**① 编辑器**

- 导入 `.ttf / .otf / .ttc / .mtz / .hwt`（`.zip` 一样认）
- TTC 自动拆子字体、MTZ/HWT 自动解包内部字体，横向切换要哪一支
- 双联预览：原字体 / 修改后，字号 10–200，字距、自定义预览文字可调
- 多行自动断行、水平垂直居中、超高时等比缩小，不裁字
- 显示原字体度量：字重（OS/2）、em、上伸/下伸、轮廓类型
- 粗细滑杆 100–900（400 为原样），每 10 一格、带振动反馈
- **导出会把字号/粗细真正写进轮廓**，文件名自动带上参数

**② 字符**

- 原字体 + 替换源（再导入一支字体），自动统计两套字体的共同码位
- 「全部同码位替换」或逐个挑选字符
- 「保留原字宽」：新字形缩放居中到原字宽，排版不变形
- 应用替换后直接导出 TTF

**③ 设置**

- 主题：跟随系统 / 浅色 / 深色
- 导出文件名前缀
- 操作记录（导入 / 导出自动记录，最多 60 条，可清空）

## 下载

已签名的安装包见仓库根目录：`字体编辑器-1.10.2.apk`

- minSdk 26（Android 8.0）
- targetSdk 34
- 可直接覆盖安装旧版本

## 自己编译

需要 JDK 17、Android SDK（compileSdk 34）、Gradle 8.7。仓库没有带 wrapper，
用本机 Gradle 即可（工程路径含中文时，`gradle.properties` 里的
`android.overridePathCheck=true` 是必需的）：

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk

gradle assembleRelease --no-daemon
```

产物在 `app/build/outputs/apk/release/`。

要产出**已签名**的包，把 keystore 放在仓库外，然后用环境变量告诉 Gradle：

```bash
export RELEASE_STORE_FILE=/path/to/release.jks
export RELEASE_STORE_PASSWORD=******
export RELEASE_KEY_ALIAS=fonteditor
export RELEASE_KEY_PASSWORD=******
```

不配这些变量时 `assembleRelease` 依然能跑，只是产物未签名。

单测（纯 JVM，用系统字体跑，无需模拟器）：

```bash
gradle test --no-daemon
```

## 代码结构

```
app/src/main/java/com/fe/fonteditor/
├── MainActivity.kt
├── font/
│   ├── SfntFont.kt        SFNT 解析 + TTF 重打包（校验和 / head.checkSumAdjustment）
│   ├── FontModel.kt       cmap / loca / hmtx / name / 复合字形
│   ├── GlyphCodec.kt      简单字形 ↔ 点集编解码
│   ├── FontConverter.kt   容器识别、TTC 拆包、MTZ/HWT/ZIP 解包、OTF 转 TTF
│   ├── FontBaker.kt       字号/粗细烘焙进轮廓（缩放 + 轮廓外扩加粗）
│   └── FontReplacer.kt    字形移植（缩放 / 居中 / 字宽策略）
├── store/Prefs.kt         设置与操作记录
└── ui/
    ├── AppShell.kt        三个分页 + 文件选择/保存
    ├── EditorScreen.kt
    ├── CharsScreen.kt
    ├── SettingsScreen.kt
    ├── FontPreview.kt     用字体自身轮廓手动排版绘制（粗细可调）
    ├── GlyphPathBuilder.kt 点集 → Android Path
    └── Theme.kt
```

## 已知限制

- CFF 轮廓的 OTF：能读字体信息，但不做字形预览、不做替换源、不能转 TTF
  （CFF→TrueType 要逐条解释 Type2 charstring 再重画轮廓）。
- glyf 轮廓的 OTF 可以正常转 TTF。
- 加粗/变细用「轮廓法线偏移」：外轮廓朝外、孔洞朝内，点数不变，只改坐标，
  文件体积基本不变。偏移量 = (粗细 − 原字重) / 20000 × em（拉满 ±500 为 ±2.5% em）。
  极小字号或极尖锐笔画可能出现轻微自交，属近似加粗。

## 说明

- 只处理你自己有权使用的字体。修改商业字体并分发可能违反其授权。
- 应用不联网，导入的字体只在设备内存与临时目录里流转。
