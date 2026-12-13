"""Render a FullReader chapter on this computer. No speech service is used."""

import argparse
import hashlib
import json
import math
import os
import re
import struct
import sys
import tempfile
from pathlib import Path

MODEL = "Qwen/Qwen3-TTS-12Hz-1.7B-CustomVoice"
REVISION = "0c0e3051f131929182e2c023b9537f8b1c68adfe"
VOICES = {"Serena", "Dylan", "Uncle_Fu", "Vivian", "Eric", "Ryan", "Aiden", "Ono_Anna", "Sohee"}
STYLES = {"GENTLE", "HAPPY", "ANGRY", "SAD", "EXCITED", "NEUTRAL"}
LANGUAGES = {"Auto", "Chinese", "English", "Japanese", "Korean", "French",
             "German", "Spanish", "Italian", "Portuguese", "Russian"}
RATE = 24000
MAX_SECONDS = 3 * 60 * 60
MAX_BYTES = 160 * 1024 * 1024


def sha(data):
    return hashlib.sha256(data).hexdigest()


def check_script(data):
    """Check the original offsets independently of editable spoken text."""
    if not isinstance(data, dict) or data.get("format") != "fullreader.script/1":
        raise ValueError("需要 FullReader 导出的章节脚本")
    if not isinstance(data.get("cues"), list) or not 0 < len(data["cues"]) <= 12000:
        raise ValueError("本章台词数量异常")
    if "title" in data and not isinstance(data["title"], str):
        raise ValueError("章节标题格式有误")
    if "parserVersion" in data and (type(data["parserVersion"]) is not int
                                    or not 0 < data["parserVersion"] < 2**31):
        raise ValueError("章节解析版本格式有误")
    if (not all(type(data.get(k)) is int for k in ("chapter", "start", "end"))
            or not 0 <= data["chapter"] < 2**31 or not 0 <= data["start"] < data["end"] < 2**31
            or not re.fullmatch("[0-9a-f]{64}", str(data.get("chapterSha256")))):
        raise ValueError("章节位置或校验值异常，请重新导出")
    if data.get("ambience") not in (None, "rain"):
        raise ValueError("环境声仅支持 rain，留空时请删除 ambience 字段")
    prev = data["start"]
    for i, row in enumerate(data["cues"], start=1):
        fields = ("source", "voice", "emotion", "text", "instruction", "speaker")
        if (not isinstance(row, dict)
                or not all(isinstance(row.get(k), str) for k in fields)
                or not all(type(row.get(k)) is int for k in ("start", "end", "pauseMs"))
                or type(row.get("inferred")) is not bool
                or any(k in row and type(row[k]) is not bool for k in ("dialogue", "reviewed", "sharedVoice"))):
            raise ValueError(f"第 {i} 句缺少必要字段或字段类型有误")
        source = row["source"]
        if not (prev <= row["start"] < row["end"] <= data["end"]
                and row["end"] - row["start"] == len(source.encode("utf-16le")) // 2 <= 2048
                and sha(source.encode()) == row.get("sha256")):
            raise ValueError(f"第 {i} 句的原文或位置被改动")
        if row["voice"] not in VOICES or row["emotion"] not in STYLES:
            raise ValueError(f"第 {i} 句的音色或情绪不受支持")
        if any(k in row and (type(row[k]) is not int or not 0 <= row[k] < 2**31)
               for k in ("scene", "turn")):
            raise ValueError(f"第 {i} 句的场次或发言编号无效")
        if (len(row["speaker"].encode("utf-16le")) > 80
                or re.search(r"[\x00-\x1f\x7f-\x9f]", row["speaker"])):
            raise ValueError(f"第 {i} 句的角色名过长或含控制字符")
        if not isinstance(row.get("language", "Chinese"), str) or row.get("language", "Chinese") not in LANGUAGES:
            raise ValueError(f"第 {i} 句的 language 不受支持")
        if type(row.get("seed", 0)) is not int or not 0 <= row.get("seed", 0) < 2**32:
            raise ValueError(f"第 {i} 句的 seed 应为 0 到 4294967295 的整数")
        db = row.get("gainDb", 0)
        if type(db) not in (int, float) or not -12 <= db <= 12:
            raise ValueError(f"第 {i} 句的 gainDb 应为 -12 到 12 的数字")
        if not row["text"].strip() or len(row["text"]) > 1024:
            raise ValueError(f"第 {i} 句的配音文本为空或过长")
        if not 0 <= row["pauseMs"] <= 5000 or len(row["instruction"]) > 500:
            raise ValueError(f"第 {i} 句的停顿或语气指令超出范围")
        prev = row["end"]


def load_engine(model_path=None, offline=False):
    # Only public model files are fetched. Text is processed by the local model.
    os.environ["HF_HUB_DISABLE_TELEMETRY"] = "1"
    if offline or model_path:
        os.environ["HF_HUB_OFFLINE"] = "1"
    import torch
    from huggingface_hub import snapshot_download
    from qwen_tts import Qwen3TTSModel
    print("正在加载本地语音模型…" if offline or model_path else "正在下载或读取语音模型…", flush=True)
    path = model_path or snapshot_download(
        MODEL, revision=REVISION, local_files_only=offline,
        allow_patterns=["*.json", "*.safetensors", "*.txt"],
    )
    gpu = torch.cuda.is_available()
    if not gpu:
        print("未检测到 CUDA，使用 CPU 合成，可能耗时较长。", flush=True)
    return Qwen3TTSModel.from_pretrained(
        str(path), device_map="cuda:0" if gpu else "cpu",
        dtype=(torch.bfloat16 if torch.cuda.is_bf16_supported() else torch.float16)
        if gpu else torch.float32, attn_implementation="sdpa",
    )


def take_key(row, model=None):
    # A retake only invalidates that one line. Names and spoken text stay out
    # of filenames and terminal logs. Pause changes do not require resynthesis.
    params = {k: row.get(k) for k in ("voice", "text", "instruction", "seed", "language")}
    model_id = str(model.resolve()) if model else REVISION
    return sha(json.dumps([model_id, params], sort_keys=True).encode())


def synthesize(engine, row):
    import torch
    import numpy as np
    from scipy.signal import resample_poly
    from math import gcd
    seed = int(row.get("seed", int(take_key(row)[:8], 16)))
    torch.manual_seed(seed)
    with torch.inference_mode():
        audio, sr = engine.generate_custom_voice(
            text=row["text"], speaker=row["voice"], language=row.get("language", "Chinese"),
            instruct=row["instruction"], non_streaming_mode=True,
            max_new_tokens=min(2800, max(125, len(row["text"]) * 8 + 55)),
        )
    samples = np.asarray(audio[0], dtype=np.float32).reshape(-1)
    if sr != RATE:
        d = gcd(RATE, sr)
        samples = resample_poly(samples, RATE // d, sr // d)
    if len(samples) < RATE // 10 or not np.isfinite(samples).all():
        raise ValueError("语音生成失败，请为本句换一个 seed 再试")
    return samples


def clip_voice(samples, row):
    """Keep unvoiced consonants and breathing, remove surplus leading/trailing silence."""
    import numpy as np
    import pyloudnorm as pyln
    samples = np.asarray(samples, dtype=np.float32)
    if len(samples) < RATE // 10 or not np.isfinite(samples).all():
        raise ValueError("这句录音过短或已损坏，请移除对应缓存后重试")
    window = RATE // 100
    blocks = np.pad(samples, (0, -len(samples) % window)).reshape(-1, window)
    rms = np.sqrt(np.mean(blocks**2, axis=1))
    active = np.flatnonzero(rms > max(1e-5, float(rms.max()) * 0.007))
    if len(active) == 0:
        raise ValueError("这句没有可用声音，请修改语气指令或 seed 后重试")
    start = max(0, (int(active[0]) - 6) * window)
    end = min(len(samples), (int(active[-1]) + 10) * window)
    x = samples[start:end].copy()
    ramp = np.linspace(0, 1, min(len(x) // 2, RATE // 80))
    x[:len(ramp)] *= ramp
    x[-len(ramp):] *= ramp[::-1]
    target = {"GENTLE": -22.0, "SAD": -20.5, "ANGRY": -16.5, "EXCITED": -16.0}.get(row["emotion"], -18.5)
    measured = pyln.Meter(RATE, block_size=0.2).integrated_loudness(np.pad(x, (0, max(0, RATE // 4 - len(x)))))
    if not math.isfinite(measured):
        raise ValueError("无法测量本句响度，请修改语气指令或 seed 后重试")
    gain = 10 ** ((target + row.get("gainDb", 0) - measured) / 20)
    return x * min(gain, 0.85 / max(float(np.max(np.abs(x))), 1e-6))


def pace_warning(row, seconds):
    """A listening hint, never an instruction to cut or replace a take."""
    if seconds <= 0 or row.get("language", "Chinese") != "Chinese":
        return ""
    text = row["text"]
    chars = len(re.findall(r"[一-鿿]", text))
    # Short reactions, mixed-language expressions and deliberate pauses
    # don't have a useful baseline in Chinese characters per second.
    if chars < 7 or re.search(r"[a-zA-Z0-9]", text):
        return ""
    pace = chars / seconds
    if pace > 8.5:
        return "偏快"
    slow = 1.15 if row["emotion"] in ("GENTLE", "SAD") or "…" in text else 1.8
    return "偏慢" if pace < slow else ""


def write_pack(path, script, cues, duration_ms, ogg_path):
    header = {key: script[key] for key in ("chapter", "start", "end", "chapterSha256")}
    if "parserVersion" in script:
        header["parserVersion"] = script["parserVersion"]
    with ogg_path.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    header.update(format="fullreader.voice/1", cues=cues, durationMs=duration_ms,
                  audioBytes=ogg_path.stat().st_size, audioSha256=digest)
    raw = json.dumps(header, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    if len(raw) > 4 * 1024 * 1024 or 12 + len(raw) + header["audioBytes"] > MAX_BYTES:
        raise ValueError("配音包超过手机支持的大小")
    pending = ogg_path.with_suffix(".frvoice.part")
    with pending.open("wb") as out, ogg_path.open("rb") as stream:
        out.write(b"FRVOICE1" + struct.pack(">I", len(raw)) + raw)
        while chunk := stream.read(65536):
            out.write(chunk)
    pending.replace(path)


def render(script, args):
    import numpy as np
    import soundfile as sf
    engine = None
    target = args.output or args.script.with_suffix(".frvoice")
    if target.suffix.lower() != ".frvoice":
        raise ValueError("配音包文件名必须以 .frvoice 结尾")
    if target.resolve() == args.script.resolve():
        raise ValueError("输出文件不能覆盖原始脚本")
    if args.preview is not None and not 1 <= args.preview <= len(script["cues"]):
        raise ValueError("试听句号超出本章范围")
    target.parent.mkdir(parents=True, exist_ok=True)
    cache = args.cache or target.parent / (target.stem + ".takes")
    cache.mkdir(parents=True, exist_ok=True)
    room = None
    if script.get("ambience") == "rain" and args.preview is None:
        from rain import Rain
        room = Rain(RATE)
    with tempfile.TemporaryDirectory(dir=target.parent) as folder:
        ogg = Path(folder) / "audio.ogg"
        cues, pos = [], 0
        with sf.SoundFile(ogg, mode="w", samplerate=RATE, channels=1, format="OGG",
                          subtype="VORBIS", compression_level=0.63) as writer:
            for i, row in enumerate(script["cues"], start=1):
                if args.preview is not None and args.preview != i:
                    continue
                raw_file = cache / (take_key(row, args.model) + ".wav")
                print(f"[{i}/{len(script['cues'])}] {row['voice']} {row['emotion']}", flush=True)
                if not raw_file.exists():
                    if args.mix_only:
                        raise ValueError(f"第 {i} 句还没有缓存，去掉 --mix-only 重新运行")
                    if engine is None:
                        engine = load_engine(args.model, args.offline)
                    samples = synthesize(engine, row)
                    part = raw_file.with_suffix(".tmp.wav")
                    sf.write(part, samples, RATE, subtype="FLOAT")
                    part.replace(raw_file)
                x, sr = sf.read(raw_file, dtype="float32")
                if sr != RATE or x.ndim != 1:
                    raise ValueError(f"第 {i} 句缓存需为 24 kHz 单声道")
                clip = clip_voice(x, row)
                if warning := pace_warning(row, len(clip) / RATE):
                    print(f"[pace {i}] {warning} {len(clip) / RATE:.1f} 秒", flush=True)
                if args.preview is not None:
                    preview = Path(folder) / "preview.wav"
                    sf.write(preview, clip, RATE, subtype="PCM_16")
                    preview.replace(target.with_suffix(".preview.wav"))
                    print(f"第 {i} 句试听已就绪。")
                    return
                cue = {k: row[k] for k in ("start", "end", "sha256", "speaker", "emotion", "inferred")}
                cue["dialogue"] = row.get("dialogue", bool(row["speaker"]))
                if row["speaker"] and not row.get("sharedVoice"):
                    cue["voice"] = row["voice"]
                cue["atMs"] = round(pos * 1000 / RATE)
                cues.append(cue)
                pause = np.zeros(round(row["pauseMs"] * RATE / 1000), dtype="float32")
                if room:
                    # Use sample offsets, so jumps and subtitle times are identical
                    # with and without the optional background.
                    audio = np.concatenate((clip, pause))
                    room.add(audio, pos, i, len(script["cues"]))
                    writer.write(audio)
                else:
                    writer.write(clip)
                    writer.write(pause)
                pos += len(clip) + len(pause)
                if pos > MAX_SECONDS * RATE:
                    raise ValueError("时长超出单章 3 小时限制")
        write_pack(target, script, cues, round(pos * 1000 / RATE), ogg)
        if args.listen:
            import shutil
            shutil.copyfile(ogg, target.with_suffix(".ogg"))
    print(f"完成 {target.name}，共 {len(cues)} 句，{pos / RATE:.1f} 秒。")


def main():
    parser = argparse.ArgumentParser(description="FullReader 本地配音台")
    parser.add_argument("script", type=Path, help="安卓导出的 JSON 演绎脚本")
    parser.add_argument("--output", "-o", type=Path, help="生成的 .frvoice 路径")
    parser.add_argument("--model", type=Path, help="已有的 Qwen3-TTS-12Hz-1.7B-CustomVoice 模型目录")
    parser.add_argument("--offline", action="store_true", help="只用本机模型，不检查或下载远端文件")
    parser.add_argument("--cache", type=Path, help="本地逐句录音工作目录，可以断点续做")
    parser.add_argument("--mix-only", action="store_true", help="只混合已有录音，禁止加载模型")
    parser.add_argument("--listen", action="store_true", help="另存一份 .ogg 供试听")
    parser.add_argument("--preview", type=int, metavar="N", help="只生成第 N 句试听 WAV，从 1 开始")
    parser.add_argument("--check", action="store_true", help="只检查脚本，无需安装模型")
    args = parser.parse_args()
    data = json.loads(args.script.read_text(encoding="utf-8-sig"))
    check_script(data)
    if args.check:
        print(f"脚本校验通过，共 {len(data['cues'])} 句。")
        return
    render(data, args)


if __name__ == "__main__":
    try:
        main()
    except (ValueError, KeyError, OSError) as exc:
        print(f"配音失败：{exc}", file=sys.stderr)
        sys.exit(1)
