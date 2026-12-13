"""Ship the author's recorded example independently of the synthesis runtime."""

import io
import json
import struct
import tempfile
from pathlib import Path

from editor import read_script
from render import sha, take_key


def unpack_example(pack):
    """Only called for the built-in example, never for user input."""
    raw = pack.read_bytes()
    if raw[:8] != b"FRVOICE1":
        raise ValueError("示例配音包无效")
    end = 12 + struct.unpack(">I", raw[8:12])[0]
    index = json.loads(raw[12:end])
    if sha(raw[end:]) != index["audioSha256"]:
        raise ValueError("示例音频校验失败")
    return index, raw[end:]


def prepare(pack, dest):
    # libsndfile is needed at build time only. The editor uses the Windows
    # audio API to play the bundled PCM clips with no Python installation.
    import soundfile as sf
    reference = read_script(Path(__file__).parent / "examples/rain_scene.json")
    index, audio = unpack_example(pack)
    if reference["chapterSha256"] != index["chapterSha256"]:
        raise ValueError("示例脚本与示例配音包不匹配")
    samples, rate = sf.read(io.BytesIO(audio))
    cues = index["cues"]
    dest.mkdir(exist_ok=True, parents=True)
    for i, (cue, row) in enumerate(zip(cues, reference["cues"], strict=True)):
        if (cue["sha256"], cue["speaker"], cue["emotion"]) != (row["sha256"], row["speaker"], row["emotion"]):
            raise ValueError(f"示例第 {i+1} 句与配音包不匹配")
        stop = cues[i+1]["atMs"] if i+1 < len(cues) else index["durationMs"]
        start = round(cue["atMs"] * rate / 1000)
        end = round((stop - row["pauseMs"]) * rate / 1000)
        if end <= start:
            raise ValueError("示例句子的时长异常")
        sf.write(dest / f"{i+1}.wav", samples[start:end], rate, subtype="PCM_16")


def preview_clip(data, i, folder):
    path = folder / "samples" / f"{i+1}.wav"
    if not path.is_file():
        return None
    original = read_script(folder / "examples/rain_scene.json")
    if (data["chapterSha256"] != original["chapterSha256"] or data.get("ambience") != original.get("ambience")
            or i >= len(original["cues"])):
        return None
    row, ref = data["cues"][i], original["cues"][i]
    if (row["sha256"] == ref["sha256"] and take_key(row) == take_key(ref)
            and row.get("gainDb", 0) == ref.get("gainDb", 0)):
        return path
    return None


def packaged_example(data, folder):
    pack = folder / "examples/rain_scene.frvoice"
    if pack.is_file() and data == read_script(folder / "examples/rain_scene.json"):
        return pack
    return None


def save_example(pack, target):
    if target.suffix.lower() != ".frvoice":
        raise ValueError("配音包文件名必须以 .frvoice 结尾")
    _, audio = unpack_example(pack)
    with tempfile.TemporaryDirectory(dir=target.parent, prefix=".fr-example-") as tmp:
        pending = Path(tmp) / "sample.frvoice"
        pending.write_bytes(pack.read_bytes())
        ogg = pending.with_suffix(".ogg")
        ogg.write_bytes(audio)
        pending.replace(target)
        ogg.replace(target.with_suffix(".ogg"))


if __name__ == "__main__":
    import sys
    prepare(Path(sys.argv[1]), Path(sys.argv[2]))
