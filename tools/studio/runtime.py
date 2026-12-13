"""Run synthesis outside the editor process, in a dedicated Python environment."""

import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

from editor import save_script
from render import MODEL, REVISION

FROZEN = getattr(sys, "frozen", False)
APP = Path(sys.executable if FROZEN else __file__).resolve().parent
FILES = Path(getattr(sys, "_MEIPASS", APP))
HIDDEN = getattr(subprocess, "CREATE_NO_WINDOW", 0)
RUNTIME = Path(os.getenv("LOCALAPPDATA", Path.home() / ".local")) / "FullReader" / "Studio" / "py312"


def interpreter(folder):
    return folder / ("Scripts/python.exe" if os.name == "nt" else "bin/python")


def find_python():
    explicit = os.getenv("FULLREADER_PYTHON")
    if explicit and Path(explicit).is_file():
        return Path(explicit)
    # Source checkout and the local Windows build can share the isolated engine.
    if not FROZEN:
        import importlib.util
        if all(importlib.util.find_spec(m) for m in ("torch", "qwen_tts", "pyloudnorm", "soundfile")):
            return Path(sys.executable)
    options = [APP / ".venv", RUNTIME]
    for parent in (APP, *APP.parents[:6]):
        if (parent / "gradlew.bat").is_file() and (parent / "tools/studio/render.py").is_file():
            options.append(parent / "build/local-voice/.venv")
            break
    for venv in options:
        if venv == RUNTIME and not (venv / ".ready").exists():
            continue
        if interpreter(venv).is_file():
            return interpreter(venv)
    return None


def cached_model():
    if os.environ.get("FULLREADER_MODEL"):
        return Path(os.environ["FULLREADER_MODEL"]).is_dir()
    home = Path(os.environ.get("HF_HOME", Path.home() / ".cache/huggingface"))
    cache = Path(os.environ.get("HF_HUB_CACHE", home / "hub"))
    folder = cache / ("models--" + MODEL.replace("/", "--")) / "snapshots" / REVISION
    return (folder / "model.safetensors").exists() and (folder / "speech_tokenizer/model.safetensors").exists()


def uv_command():
    uv = shutil.which("uv")
    user = Path.home() / ".local/bin/uv.exe"
    return uv or (str(user) if user.is_file() else None)


class RenderJob:
    def __init__(self, events):
        self.events = events
        self.process = None
        self.cancelled = False

    def stop(self):
        self.cancelled = True
        p = self.process
        if p and p.poll() is None:
            if os.name == "nt":
                # The Windows venv launcher owns a child Python process.
                subprocess.run(["taskkill.exe", "/PID", str(p.pid), "/T", "/F"],
                               stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                               creationflags=HIDDEN, check=False)
            else:
                p.terminate()

    def _command(self, command, phase):
        if self.cancelled:
            raise InterruptedError()
        env = {**os.environ, "PYTHONIOENCODING": "utf-8", "PYTHONUTF8": "1",
               "HF_HUB_DISABLE_TELEMETRY": "1", "GRADIO_ANALYTICS_ENABLED": "False"}
        self.events.put(("progress", phase))
        self.process = subprocess.Popen(
            [str(item) for item in command], env=env, creationflags=HIDDEN, stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, encoding="utf-8", errors="replace",
        )
        if self.cancelled:
            self.stop()
        last = ""
        with self.process as p:
            for raw in p.stdout:
                line = raw.strip()
                if not line:
                    continue
                last = line[-240:]
                if match := re.match(r"^\[(\d+)/(\d+)\] (\w+)", line):
                    self.events.put(("line", tuple(map(int, match.groups()[:2]))))
                elif match := re.match(r"^\[pace (\d+)\] (.+)$", line):
                    self.events.put(("pace", (int(match[1])-1, match[2])))
                elif line.startswith(("未检测到", "完成 ", "正在下载", "正在加载")):
                    self.events.put(("progress", line[:86]))
        if self.cancelled:
            raise InterruptedError()
        if p.returncode:
            raise RuntimeError(f"{phase}失败。{last or '请检查可用空间和本地运行环境'}")

    def _install(self):
        uv = uv_command()
        if not uv:
            raise RuntimeError("需要 uv 来准备独立的 Python 环境。请按使用说明安装 uv 后重新打开配音台。")
        exe = interpreter(RUNTIME)
        if not exe.is_file():
            self._command([uv, "venv", "--python", "3.12", RUNTIME], "正在准备 Python 3.12")
        pip = [uv, "pip", "install", "--python", exe]
        variant = "cu128" if shutil.which("nvidia-smi") else "cpu"
        self._command(pip + ["--index-url", "https://download.pytorch.org/whl/" + variant,
                             "torch==2.8.0", "torchaudio==2.8.0"], "正在安装 PyTorch")
        self._command(pip + ["-r", FILES / "requirements.txt"], "正在安装配音引擎")
        (RUNTIME / ".ready").touch()
        return exe

    def run(self, data, output, *, preview=None, offline=False, cache=None):
        try:
            python = find_python()
            if not python and offline:
                raise RuntimeError("尚未安装本地引擎。请先按使用说明完成安装，或取消「仅用本地模型」后再试。")
            if not python:
                python = self._install()
            with tempfile.TemporaryDirectory(prefix="fr-studio-") as td:
                script = Path(td) / "draft.json"
                save_script(data, script)
                cmd = [python, "-u", FILES / "render.py", script, "--output", output]
                if offline:
                    cmd.append("--offline")
                if model := os.environ.get("FULLREADER_MODEL"):
                    cmd.extend(["--model", model])
                if cache:
                    cmd.extend(["--cache", cache])
                if preview:
                    cmd.extend(["--preview", str(preview)])
                else:
                    cmd.append("--listen")
                self._command(cmd, "正在制作试听" if preview else "正在生成本章配音")
            self.events.put(("preview" if preview else "done", output))
        except InterruptedError:
            self.events.put(("cancel", None))
        except Exception as exc:
            self.events.put(("error", str(exc)))
