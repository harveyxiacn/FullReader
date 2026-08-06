# 📖 FullReader 全文阅读

一款原生 Android 小说阅读器：支持 **TXT / EPUB / MOBI / PDF** 四种常见格式，内置**情感化、分角色朗读**（普通话 / 粤语），拥有暖色纸感阅读界面与书签、进度记忆等完整阅读体验。

**FullReader** — a native Android novel reader with TXT / EPUB / MOBI / PDF support, emotional **multi-voice reading aloud** (Mandarin & Cantonese), warm paper-toned reading themes, bookmarks and reading-progress memory.

---

## ✨ 功能特性 Features

| 功能 | 说明 |
|------|------|
| 📚 多格式阅读 | TXT（自动探测 GBK / UTF-8 编码）、EPUB、MOBI（转文本提取）、PDF（pdfbox 文本抽取） |
| 🗣️ 情感化朗读 | 纯 Kotlin 的句子切分 + 情感分析（高兴 / 悲伤 / 愤怒 / 平静…）拼装朗读文本 |
| 👥 分角色朗读 | 自动识别引号对话与角色，为旁白和各角色分配**不同的设备语音** |
| 🎙️ 多音色可选 | 列出设备上全部 TTS 语音，可为旁白和每个角色单独选择，支持**普通话 / 粤语**等任意系统语音 |
| 🎚️ 朗读控制 | 语速 / 音调调节、情感朗读开关、分角色开关、跟随原文自动翻页、后台朗读（前台服务） |
| 📖 阅读体验 | 四种主题（米黄 / 羊皮纸 / 护眼绿 / 夜间）、字号与行距调节、点击翻页、进度条 |
| 🔖 书签与进度 | 自动记忆阅读位置，支持书签增删、按书签跳转 |
| 🎨 设计 | Jetpack Compose Material 3，扁平 / 纸感风格，48dp 触摸目标，沉浸式边缘到边缘 |

> 朗读音色来自系统 TTS 引擎（如「Google 语音」等）。设备上安装的粤语 / 普通话语音越多，分角色效果越好。

---

## 🚀 构建 Build

环境要求：JDK 17、Android SDK (compileSdk 35, minSdk 26)。

```bash
./gradlew.bat :app:assembleDebug
# APK 输出：app/build/outputs/apk/debug/app-debug.apk
```

单元测试（格式解析器 + TTS 分析器）：

```bash
./gradlew.bat :app:testDebugUnitTest
```

> Windows 使用 `gradlew.bat`，macOS / Linux 使用 `./gradlew`。

---

## 🏗️ 技术栈 Tech Stack

- **语言 / UI**：Kotlin 2.0 · Jetpack Compose (Material 3) · Navigation Compose
- **架构**：MVVM · 手动依赖注入 · DataStore 持久化
- **解析器**：jsoup + epublib (EPUB) · pdfbox-android (PDF) · 自研 TXT 编码探测与章节切分 · MOBI 文本提取
- **朗读**：Android 系统 TextToSpeech + 自研纯 Kotlin 分析管线（情感 / 对话切分 / 角色追踪 / 朗读文本拼装）
- **其他**：Coil（封面）· Coroutines · Gradle 8.7 / AGP 8.6 / Kotlin 2.0.21

### 目录结构 Structure

```
app/src/main/java/com/fullreader/app/
├── data/
│   ├── books/        # Book 模型、仓库、进度与书签存储
│   ├── format/       # TXT / EPUB / MOBI / PDF 解析与章节化
│   └── text/         # 全文文本缓存
├── tts/              # 情感 / 对话 / 角色分析 + TTS 引擎 + 朗读前台服务
├── ui/
│   ├── reader/       # 阅读器（分页、目录、阅读设置、朗读面板）
│   ├── screens/      # 书架、设置
│   ├── components/   # 封面等通用组件
│   ├── settings/     # DataStore 设置
│   └── theme/        # 纸感设计系统
├── MainActivity.kt / FullReaderApp.kt / MainViewModel.kt
```

---

## 📜 开源许可 License

[MIT](LICENSE) © Harvey Xia

本项目完全开源，欢迎 Issue 与 PR。
