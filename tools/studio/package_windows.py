"""Build the small, explicit Windows distribution archives.

This script intentionally has no recursive project discovery. It only includes
the executable, documentation, license, and checked-in demo files listed below.
It never packages user books, model files, virtual environments, or take caches.
"""

from __future__ import annotations

import argparse
import hashlib
import zipfile
from pathlib import Path


def files_for(root: Path, output: Path) -> list[tuple[Path, str]]:
    examples = root / "tools" / "studio" / "examples"
    assets = root / "app" / "src" / "main" / "assets"
    return [
        (output / "FullReader-Studio.exe", "FullReader-Studio.exe"),
        (root / "README.md", "README.md"),
        (root / "tools" / "studio" / "README.md", "使用说明.md"),
        (root / "LICENSE", "LICENSE"),
        (examples / "rain_scene.txt", "示例/雨停之前.txt"),
        (examples / "rain_scene.json", "示例/雨停之前.json"),
        (assets / "rain_scene.frvoice", "示例/雨停之前.frvoice"),
        (examples / "雾里的歌声.txt", "示例/雾里的歌声.txt"),
        (examples / "雾里的歌声-已校对.json", "示例/雾里的歌声-已校对.json"),
        (examples / "雾里的歌声.frvoice", "示例/雾里的歌声.frvoice"),
    ]


def write_zip(target: Path, entries: list[tuple[Path, str]]) -> tuple[int, int]:
    target.parent.mkdir(parents=True, exist_ok=True)
    missing = [str(source) for source, _ in entries if not source.is_file()]
    if missing:
        raise FileNotFoundError("打包所需文件不存在\n" + "\n".join(missing))
    if target.exists():
        target.unlink()
    total = 0
    with zipfile.ZipFile(target, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for source, name in entries:
            archive.write(source, name)
            total += source.stat().st_size
    return len(entries), total


def write_phone_demo(root: Path, output: Path) -> tuple[int, int]:
    examples = root / "tools" / "studio" / "examples"
    entries = [
        (examples / "雾里的歌声.txt", "雾里的歌声.txt"),
        (examples / "雾里的歌声.frvoice", "雾里的歌声.frvoice"),
    ]
    return write_zip(output / "雾里的歌声.zip", entries)


def main() -> int:
    parser = argparse.ArgumentParser(description="打包 FullReader Windows 配音台和手机示例")
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument("--output-dir", type=Path)
    args = parser.parse_args()
    root = args.root.resolve()
    output = (args.output_dir or root / "app" / "build" / "outputs" / "preview").resolve()
    full = output / "FullReader-Studio.zip"
    count, raw_bytes = write_zip(full, files_for(root, output))
    phone_count, phone_bytes = write_phone_demo(root, output)
    for archive in (full, output / "雾里的歌声.zip"):
        with zipfile.ZipFile(archive) as check:
            bad = check.testzip()
            if bad:
                raise RuntimeError(f"ZIP 校验失败：{archive.name} 内的 {bad}")
    digest = hashlib.sha256(full.read_bytes()).hexdigest()[:16]
    print(f"{full} · {count} 个文件 · 原始 {raw_bytes:,} 字节 · SHA-256 {digest}")
    print(f"{output / '雾里的歌声.zip'} · {phone_count} 个文件 · 原始 {phone_bytes:,} 字节")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
