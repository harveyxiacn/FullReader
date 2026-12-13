"""Local, cancellable access to the same parsers that power the Android app."""

import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

from render import check_script
from runtime import FILES, HIDDEN

BOOK_TYPES = {".txt", ".text", ".epub", ".mobi", ".azw", ".azw3", ".prc", ".pdf"}
MAX_REPLY = 32 * 1024 * 1024


class ScannedDocument(ValueError):
    """Let the editor offer local OCR without silently creating any files."""


def find_java():
    if home := os.environ.get("JAVA_HOME"):
        binary = Path(home) / "bin" / ("java.exe" if os.name == "nt" else "java")
        if binary.is_file():
            return str(binary)
    return shutil.which("java")


def libraries():
    folder = FILES / "reader"
    if not getattr(sys, "frozen", False) and not (folder / "studio-reader.jar").is_file():
        folder = folder / "build" / "reader"
    return folder


def chapter_matches(chapters, query):
    """Match chapter titles, text and the one-based number displayed by the editor."""
    search = query.strip().casefold()
    for i, row in enumerate(chapters):
        if not search or search in str(i + 1) or search in row["title"].casefold():
            yield i


def consistent_voices(data):
    # Ignore actors who only share the narrator's voice, and intentional
    # one-line exceptions, when carrying a cast to the next chapter.
    choices = {}
    for row in data["cues"]:
        if row["speaker"] and not row.get("sharedVoice"):
            choices.setdefault(row["speaker"], set()).add(row["voice"])
    return {name: next(iter(ids)) for name, ids in choices.items() if len(ids) == 1}


class BookSession:
    """One process per book. No text is written to disk to switch chapters."""

    def __init__(self, path):
        self.path = Path(path)
        self.title = ""
        self.chapters = []
        self.actors = {}
        self.process = None
        self.closed = False

    def open(self):
        java, folder = find_java(), libraries()
        if not java:
            raise RuntimeError("直接打开电子书需要 Java 17 或更新版本。也可打开手机导出的 JSON 脚本。")
        if not (folder / "studio-reader.jar").is_file():
            raise RuntimeError("找不到电子书解析组件。请使用完整安装包，或先运行 :studio-reader:installReader。")
        if self.path.suffix.lower() not in BOOK_TYPES or not self.path.is_file():
            raise ValueError("请选择本地 TXT、EPUB、MOBI 或 PDF 电子书。")
        if self.closed or self.process:
            raise RuntimeError("请重新打开这本书。")
        self.process = subprocess.Popen([
            java, "-Xmx1500m", "-Dfile.encoding=UTF-8", "-Djava.awt.headless=true",
            "-cp", str(folder / "*"), "com.fullreader.studio.StudioReaderKt",
        ], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, creationflags=HIDDEN)
        try:
            if self.closed:
                raise InterruptedError()
            data = self._request(action="open", path=str(self.path.resolve()))
            self.title, self.chapters = data["title"], data["chapters"]
        except BaseException:
            self.close()
            raise
        return self

    def _request(self, **message):
        proc = self.process
        if self.closed or not proc or proc.poll() is not None:
            raise RuntimeError("本书已关闭，请重新打开。")
        proc.stdin.write((json.dumps(message, ensure_ascii=False) + "\n").encode("utf-8"))
        proc.stdin.flush()
        line = proc.stdout.readline(MAX_REPLY + 1)
        if len(line) > MAX_REPLY:
            self.close()
            raise ValueError("章节内容过长，请换一章或从手机导出脚本。")
        if not line:
            raise RuntimeError("无法启动解析组件或可用内存不足。请检查 Java 17 和书籍格式。")
        response = json.loads(line)
        if "error" in response:
            if response.get("code") == "NO_TEXT" and self.path.suffix.lower() == ".pdf":
                raise ScannedDocument(response["error"])
            raise ValueError(response["error"])
        return response

    def script(self, chapter):
        if not 0 <= chapter < len(self.chapters):
            raise ValueError("请在目录中选择一章。")
        result = self._request(action="script", chapter=chapter, actors=self.actors)["script"]
        check_script(result)
        return result

    def remember(self, data):
        for name, voice in consistent_voices(data).items():
            self.actors.pop(name, None)
            self.actors[name] = voice
        self.actors = dict(list(self.actors.items())[-256:])

    def close(self):
        self.closed = True
        proc, self.process = self.process, None
        if proc:
            if proc.poll() is None:
                proc.terminate()
            try:
                proc.wait(timeout=2)
            except subprocess.TimeoutExpired:
                proc.kill()
                proc.wait()
            proc.stdin.close()
            proc.stdout.close()

    def __enter__(self):
        return self.open()

    def __exit__(self, *_):
        self.close()


def ocr_paragraphs(lines):
    """WinRT tokenizes CJK characters with spaces. Preserve spaces within English."""
    for line in lines:
        text = re.sub(r"(?<=[\u3000-\u303f\u3400-\u9fff\uff01-\uff60“”‘’]) +"
                      r"| +(?=[\u3000-\u303f\u3400-\u9fff\uff01-\uff60“”‘’])", "", line.strip())
        if text:
            yield text


class LocalOcr:
    def __init__(self, source, target):
        self.source = Path(source)
        self.target = Path(target)
        self.process = None
        self.closed = False

    def close(self):
        self.closed = True
        if self.process and self.process.poll() is None:
            self.process.terminate()

    def run(self, progress):
        if os.name != "nt":
            raise RuntimeError("扫描本识别需要 Windows 中文文字识别功能。")
        if (self.source.suffix.lower() != ".pdf" or self.target.suffix.lower() != ".txt"
                or self.source.resolve() == self.target.resolve()):
            raise ValueError("请将识别结果另存为 TXT 文件。")
        command = Path(os.environ["SystemRoot"]) / "System32/WindowsPowerShell/v1.0/powershell.exe"
        with tempfile.TemporaryDirectory(dir=self.target.parent, prefix=".fr-ocr-") as temp:
            pending = Path(temp) / "result.txt"
            pages, count, nonempty = 0, 0, 0
            self.process = subprocess.Popen([
                str(command), "-NonInteractive", "-NoProfile", "-File", str(FILES / "windows_ocr.ps1"),
                "-Source", str(self.source.resolve()),
            ], stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, creationflags=HIDDEN)
            proc = self.process
            try:
                if self.closed:
                    raise InterruptedError()
                with pending.open("w", encoding="utf-8", newline="\n") as out:
                    for line in proc.stdout:
                        if self.closed:
                            raise InterruptedError()
                        row = json.loads(line)
                        if row.get("error") == "language":
                            raise RuntimeError("请在 Windows 语言选项中安装中文的基本键入和光学字符识别功能。")
                        pages += 1
                        if row["page"] != pages or count not in (0, row["count"]):
                            raise RuntimeError("识别的页码不连续，请重新尝试。")
                        count = row["count"]
                        text = "\n".join(ocr_paragraphs(row["lines"]))
                        if text:
                            if nonempty:
                                out.write("\n\n")
                            out.write(text)
                            nonempty += 1
                        progress(pages, count)
                if self.closed:
                    raise InterruptedError()
                if proc.wait() or pages != count or not nonempty:
                    raise RuntimeError("未能完成识别，请检查 PDF 和 Windows 中文文字识别功能。")
                pending.replace(self.target)
                return nonempty, pages
            finally:
                if proc.poll() is None:
                    proc.terminate()
                proc.wait()
                proc.stdout.close()
