# 📖 FullReader 全文阅读

[下载安装 APK](https://github.com/harveyxiacn/FullReader/releases/latest) · [配音台使用说明](tools/studio/README.md) · [Android CI](https://github.com/harveyxiacn/FullReader/actions/workflows/android.yml)

FullReader 是一款原生 Android 阅读器，支持 **TXT、EPUB、MOBI、AZW3 和 PDF**。可以用手机系统语音读书，也可以用配套的 [Windows 配音台](tools/studio/README.md) 逐句安排旁白、角色、情绪和停顿，再把生成的广播剧带到手机上离线播放。

**FullReader** is an Android e-book reader with system speech and synchronized offline audio drama. The Windows editor lets you cast, direct, preview and render individual lines on your own computer.

---

## ✨ 功能特性 Features

### 📚 阅读

| 功能 | 说明 |
|------|------|
| 多格式 | TXT（自动探测 GBK / GB18030 / UTF-8 / UTF-16）、EPUB、MOBI、AZW3、含文本的 PDF。扫描件可先用 Windows 配音台识别为 TXT。 |
| 翻页方式 | **仿真翻页**（书页折角 + 背面镜像 + 高光/投影）、覆盖、平移、无动画、**上下滚动** 五种模式 |
| 手势 | 左右滑动跟手翻页、点击左右 1/4 翻页、中部呼出工具栏、**左边缘上下滑调亮度**、**音量键翻页** |
| 排版 | 字号 / 行距 / 段间距 / 页边距 / 首行缩进 / 加粗 / 三种字体（衬线·黑体·系统） |
| 主题 | 米黄 · 羊皮纸 · 护眼绿 · 灰调 · 夜间 · 纯黑，**全局生效**（书架与设置页同步换肤） |
| 沉浸 | 真·全屏（隐藏系统栏，上滑唤出）、屏幕常亮、底部信息栏（章节 / 页码 / 进度 / 电量 / 时间） |
| 导航 | 目录与书签分页、目录自动定位当前章、章节筛选与正倒序、**全文搜索**（命中高亮 + 一键跳转） |
| 记忆 | 绝对字符偏移记进度，重新解析也不丢位置；书签增删与跳转 |

### 🗣️ 智能朗读

新书架点 **试听广播剧**，已有书籍时点右上角菜单中的 **打开广播剧示例**。《雨停之前》内置约 54 秒的 AI 配音，有旁白、林晚、陆川和轻微雨声，离线即可试听。点 **台词**，可按说话人筛选并跳到任意一句。

**给自己的书配音**

1. 在 [FullReader 配音台](tools/studio/README.md) 打开电子书，选择章节。也可以在手机上点正文中央 → 朗读 → 制作本章配音 → 导出脚本，把 JSON 交给配音台。
2. 在 **待确认** 里核对人物，通过 **试听本句** 调整表演提示和停顿，点 **生成本章配音**。
3. 手机书架点 **＋**，同时选择一本书及其一个或多个 `.frvoice`。书已在架上时只选配音包，再指定书籍。校验通过后点 **开始收听**。也可在阅读页停止朗读后导入。

配音台在电脑上合成声音，手机按章播放。开启 **广播剧 → 演绎音轨** 时，缺少配音的章节会使用手机系统语音。到达有配音的章节后自动切回。系统语音需安装相应语言的引擎和音色。导入有误、原文版本不符、文件损坏时会提示原因。

也可以从 [GitHub Releases](https://github.com/harveyxiacn/FullReader/releases/latest) 获取 `FullReader-demo.zip`，解压后在书架同时选中《雾里的歌声》的 TXT 和 `.frvoice`。两个原创示例都能在没有系统中文语音包时播放。

**直接用系统语音朗读**

- 自己导入的书默认使用**原文朗读**，保留“林晚低声说”等说话提示。可以在“更多设置”里单独开关分角色和情感朗读。
- 在有配音的章节关闭 **演绎音轨**，即可试听系统音色。自己的书会分别保存模式和音色设置。
- **广播剧**自动开启分角色和情感朗读。人物在本章首次出场时保留姓名提示。之后如果人物有独立音色，就把能明确识别的重复提示转成表演。例如“林晚低声说”会让接下来的对白读得更轻、更慢。动作描写、归属不清或共用音色的台词仍保留提示。切换模式不会修改书籍原文。
- **试听与换声**时，点音色旁的扬声器可听样音，播放中的正文会暂停。点音色名称可以换声。建议给旁白和两个主要人物各选一种容易分辨的离线音色。播音效果取决于设备语音包，人物归属和语气由本地规则推断。

| 功能 | 说明 |
|------|------|
| 情感化 | 结合说话提示、标点与加权词典判断语气，调整音高、语速、音量和句末停顿 |
| 反例纠正 | 「冷笑 / 苦笑 / 嘲笑」不再判为高兴，「天气 / 客气 / 力气」不再判为愤怒 |
| 分角色 | 自动识别引号对话与说话人，**面板显示真实人物名**（而非「角色 1/2/3」）与台词量 |
| 对白演绎 | 开播前预读附近的对话，给反复出场的人物分配音色。「低声说」「怒喝道」等前置或后置提示决定台词的读法，问句升调、省略号延长停顿。连续交替发言的两人最多推测两句无署名回复，面板标出推测。 |
| 旁白与音色 | 旁白保持更平稳的语调。自动配音按书籍语言选择设备上的离线音色，音色不足时用音高区别角色。可以手动试听或选择其他音色，标为「联网」的音色依赖引擎的网络服务。 |
| 性别配音 | 从上下文的「她 / 姑娘 / 少年 / 公子」等线索累计投票推断角色性别，自动挑选同性别音色 |
| 音色 | 列出设备全部可用中英文语音（不再按语言+性别去重），按语言分组，**逐条试听** |
| 文本规范化 | 数字读作中文（第3章→第三章、2024年→二〇二四年、5%→百分之五）、剔除 `====` 等装饰符与 URL、多音字纠音表 |
| 播放控制 | 暂停时可以逐句前进或回退，继续时从选中句开口。支持倍速与精调、多章节跳转、睡眠定时（15/30/60 分钟或本章读完） |
| 系统集成 | **MediaSession**（耳机线控 / 蓝牙 / 锁屏 / 车载）、音频焦点（来电自动暂停）、拔耳机暂停、前台服务后台朗读 |
| 跟读 | 正文中**高亮当前朗读句**，可选自动翻页 |

### 📕 书架

点封面打开正文，点耳机直接收听。正在播放时，书架顶端显示人物、台词和进度，可直接暂停或继续。搜索时可筛选 **已配音**，并与书名、作者、格式组合使用。目录也能只列出有配音的章节。

支持网格与列表、最近阅读 / 添加时间 / 书名排序、查看详情和移出书架。优先显示电子书自带的封面，缺失或损坏时按书名绘制山水封面。

---

## 🚀 构建 Build

环境要求：JDK 17、Android SDK (compileSdk 35, minSdk 26)。

```bash
./gradlew.bat :app:assembleDebug      # APK: app/build/outputs/apk/debug/
./gradlew.bat :app:assembleRelease    # R8 + 资源压缩，输出未签名 APK
./gradlew.bat :app:testDebugUnitTest :app:lintDebug
./gradlew.bat :studio-reader:test :studio-reader:installReader
```

> Windows 使用 `gradlew.bat`，macOS / Linux 使用 `./gradlew`。

### GitHub Actions 发布

主分支和拉取请求都会运行 Android、共享解析器及桌面配音测试，执行 Lint，构建 R8 优化的 APK。CI 无需下载语音模型，详见 [Android 工作流](.github/workflows/android.yml)。

发布时递增 `versionCode` 并更新 `versionName`，在 `docs/releases/` 添加对应的 `vX.Y.Z.md`。主分支通过验证后，将同名版本标签推到 GitHub。发布任务只接受已合入主分支、版本匹配的标签，使用 `android-release` 环境的签名凭据，验证证书指纹并核对下载文件的 SHA-256 后再公开 Release。正式签名与本地调试签名不同，已有调试版不能直接覆盖升级。

---

## 🏗️ 技术栈 Tech Stack

- **语言 / UI**：Kotlin 2.0 · Jetpack Compose (Material 3) · Navigation Compose
- **架构**：MVVM · 手动依赖注入（进程级单例容器）· DataStore 持久化
- **解析器**：jsoup + epublib (EPUB) · pdfbox-android (PDF) · 自研 TXT 编码探测与章节切分 · MOBI 文本提取
- **朗读** 使用 Android TextToSpeech、MediaPlayer 与 MediaSession。手机和桌面共用 Kotlin 章节切分、人物推断和原文定位代码。Windows 配音台用本地 Qwen3-TTS 制作音轨。
- **其他**：Coil（封面）· Coroutines · Gradle 8.7 / AGP 8.6 / Kotlin 2.0.21

### 关键设计 Design notes

- **分页**：`Paginator` 在 `Dispatchers.Default` 上按 4000 字窗口、以真实页宽测量并切页，长章不阻塞主线程；`PageLayout` 仅保存页起始偏移，查询 O(log n)。超长章节由 `Chapterizer` 预先切分，保证首屏可控。
- **一份文本**：`DisplayText` 把首行缩进落成真实字符并维护「显示偏移 ↔ 书内偏移」双向映射，使分页、渲染、朗读高亮、书签、进度**共用同一套坐标**，不会互相漂移。
- **朗读流水线**：服务端保持 2–4 句在 TTS 队列中，由 `onStart` 而非 `onDone` 驱动状态，消除句间停顿；暂停/跳句通过挂起门闸而非轮询。

### 目录结构 Structure

```
app/src/main/java/com/fullreader/app/
├── data/
│   ├── books/        # 模型、仓库、进度（防抖+原子写）与书签
│   ├── format/       # TXT / EPUB / MOBI / PDF 解析与章节化
│   └── text/         # 全文文本内存 + 磁盘缓存
├── tts/              # 情感 / 对话 / 角色 / 文本规范化 + 引擎 + 朗读服务
│   └── studio/       # 章节脚本、配音包校验、安装与时间轴播放
├── ui/
│   ├── reader/       # 分页、翻页动画、目录、搜索、朗读面板、窗口控制
│   ├── screens/      # 书架、设置
│   ├── components/   # 封面等通用组件
│   ├── settings/     # DataStore 设置
│   └── theme/        # 纸感设计系统与阅读主题
└── MainActivity.kt / FullReaderApp.kt / MainViewModel.kt
```

---

## 📜 开源许可 License

[MIT](LICENSE) © Harvey Xia

本项目完全开源，欢迎 Issue 与 PR。
