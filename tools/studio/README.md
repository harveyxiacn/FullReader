# FullReader Windows 配音台

这是一套在 Windows 本机运行的章节配音工作台。它把一本书的一章整理成旁白和人物台词，允许逐句修改人物、音色、情绪、停顿和语气提示，然后用本地 Qwen3-TTS 生成 `.frvoice` 音轨。生成过程在本机完成，手机端只负责校验、播放和进度记忆。

## 先试听

解压后双击 `FullReader-Studio.exe`。从源码运行时，在仓库根目录执行下列命令。

```powershell
python tools/studio/studio.py
```

工作台默认打开《雨停之前》的 17 句示例。Windows 打包版可直接点“试听本句”播放未修改的示例录音，无需安装模型。源码版没有预切分的试听文件。左侧可按“对白”“待确认”和“复听”筛选，右侧可以修改说话人、音色、表演提示、情绪、停顿毫秒数和增益。完成确认后点“生成本章配音”。

示例还包含《雾里的歌声》的 TXT、已校对脚本和 `.frvoice`，可用来练习两个角色和旁白之间的切换。

## 给自己的书制作广播剧

1. 点“打开书籍或脚本…”，选择 TXT、EPUB、MOBI、AZW3、PRC 或含文本的 PDF。也可以选择手机导出的单章 JSON。多章电子书打开后点“选择章节”。
2. 在“待确认”中核对人物。若有“双人校对”建议，按 F 可在下一次明确发言前交换双方，空格跳过当前发言。点“应用”后才会修改脚本，可以撤销。将已确认人物改回“未署名”，该句会重新进入“待确认”。
3. 选中一句后可改人物、音色、情绪、语气提示、停顿和增益。勾选“换音色时同步本章同一角色”会把音色应用到本章同名台词。想让某一句单独重录，点“换个读法”。切章之前请保存脚本副本，以便下次继续编辑。
4. 点击“试听本句”检查实际发音。生成时会缓存每句 WAV，改动一句只会重新生成这一句。点“复听”可以集中查看语速异常提示。生成本章时会写入 `.frvoice` 和同名 `.ogg` 试听文件。
5. 在手机书架点“＋”，同时选择书籍和配音包。书籍已经在书架时只选 `.frvoice`，应用会列出候选书让你确认。校验失败的文件会跳过，匹配的章节会显示导入回执。之后点书封面上的耳机按钮即可直接收听。

手机支持多个配音包一次导入。同批文件里每章采用第一个通过校验的版本。只改了前言长度时，只要章节编号、章节内容和逐句校验仍匹配，应用就会重新定位台词。PDF 在两端提取的文字有差异时，请在手机里打开对应章节，点“朗读” → “制作本章配音” → “导出脚本”，改用该脚本配音。没有配音的章节会使用系统语音，后续遇到有配音的章节会自动切回。系统语音需要相应语言的音色。

配音台会优先给再次出场或台词较多的人物分配独立音色。旁白之外最多可自动分配八种角色音色。出现未署名对白或角色过多时，会留一种共用的对白音色。自动推断的姓名、语气和语速建议需要试听核对。

## 运行环境

Windows 配音台的界面本身由 Python 标准库 Tk 组成。直接打开电子书需要 Java 17，脚本 JSON 和示例播放不需要 Java。安装包中的解析器来自 `:studio-reader:installReader`。

首次生成真实声音时，工作台会用 `uv` 创建独立的 Python 3.12 环境，并安装 PyTorch、Qwen3-TTS、NumPy、SciPy、SoundFile 和 loudness 工具。请预留约 15 GB 空间。带 NVIDIA CUDA 的电脑会使用 CUDA，其他电脑使用 CPU，CPU 合成会更慢。模型不会被打进 EXE。

安装 [uv](https://docs.astral.sh/uv/getting-started/installation/) 并重新打开工作台后，可以让它自动准备环境。若已安装引擎和模型，可按实际目录设置下列环境变量。

```powershell
$env:FULLREADER_PYTHON = "$HOME\fullreader-voice\.venv\Scripts\python.exe"
$env:FULLREADER_MODEL = "$HOME\models\Qwen3-TTS-12Hz-1.7B-CustomVoice"
python tools/studio/studio.py
```

取消“仅用本地模型”时，首次运行可下载依赖和公开模型。勾选它会强制离线运行，缺少环境或模型时直接提示。书中文字会通过临时脚本传给本机子进程。独立环境、逐句录音、试听默认保存在 `%LOCALAPPDATA%\FullReader\Studio` 下的 `py312`、`takes`、`previews`。脚本包含章节原文，录音中可听到原书内容，请妥善保管。关闭工作台后可以清理录音和试听缓存，后续会重新生成。

## 命令行检查和渲染

可在已安装引擎的环境中直接运行渲染器。只做脚本校验时仅需 Python 3.12。

```powershell
python tools/studio/render.py chapter.json --check
python tools/studio/render.py chapter.json --offline --cache .takes --listen
python tools/studio/render.py chapter.json --offline --cache .takes --preview 3
python tools/studio/render.py chapter.json --offline --cache .takes --mix-only --listen
```

`--check` 只校验脚本。`--preview N` 只生成第 N 句 WAV。`--mix-only` 只使用现有逐句缓存，适合没有 GPU 时重新混音。`--listen` 会另存 `.ogg` 试听。脚本限制为单章、最多 12,000 句、单句发音文本最多 1,024 字符、单句表演提示最多 500 字符，最终配音包最多 160 MiB、时长最多 3 小时。

## 扫描版 PDF

没有文本层的 PDF 会被识别为扫描件。Windows 配音台可以调用系统离线 OCR，识别结果另存为 UTF-8 TXT，原 PDF 不会覆盖。识别结果需要人工校对，随后按普通 TXT 流程生成脚本。OCR 需要 Windows 的中文识别语言包。

## 构建和测试

在仓库根目录执行下列命令。构建示例和运行测试只需轻量音频依赖，不需要下载 AI 模型。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17'
./gradlew.bat :studio-reader:test :studio-reader:installReader
uv venv --python 3.12 build/studio-tools
$python = '.\build\studio-tools\Scripts\python.exe'
uv pip install --python $python pyinstaller -r tools/studio/requirements-test.txt
& $python -m unittest discover -s tools/studio -v
./tools/studio/build_windows.ps1 -Python $python -AudioPython $python
```

构建脚本把 Tk 工作台、解析器、示例音频和渲染脚本合成 `FullReader-Studio.exe`。下列命令检查示例后打包。

```powershell
$test = Start-Process ./app/build/outputs/preview/FullReader-Studio.exe -ArgumentList '--self-test' -WindowStyle Hidden -Wait -PassThru
if ($test.ExitCode) { throw '配音台自检失败' }
& $python tools/studio/package_windows.py
```

打包脚本使用明确白名单，生成 `app/build/outputs/preview/FullReader-Studio.zip` 和手机示例 `app/build/outputs/preview/雾里的歌声.zip`。发布 ZIP 包含 EXE、使用说明、许可证和原创示例，不包含用户书籍、模型、虚拟环境或本机缓存。

## 格式和公开依赖

`.frvoice` 是 FullReader 的本地格式，包含版本、原文章节哈希、逐句索引和单声道 Ogg Vorbis 音频。Android 导入时会再次校验格式、大小、时长、章节哈希、逐句 SHA-256 和音频范围。

- [uv 安装文档](https://docs.astral.sh/uv/getting-started/installation/)
- [Qwen3-TTS-12Hz-1.7B-CustomVoice](https://huggingface.co/Qwen/Qwen3-TTS-12Hz-1.7B-CustomVoice)
- [PDFBox](https://pdfbox.apache.org/download.html)
- [Android MediaPlayer](https://developer.android.com/reference/android/media/MediaPlayer)

配音台是离线优先的本地工具。联网只用于用户选择允许下载依赖或模型时的包管理，具体网络策略由用户的 Python、uv 和模型缓存环境决定。
