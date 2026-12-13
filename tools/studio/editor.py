"""Edits to acting directions never modify the source material or its offsets."""

import json
import os
import tempfile
from pathlib import Path

from render import check_script

NARRATOR = "旁白"
UNNAMED = "未署名"
STYLES = {
    "NEUTRAL": "自然", "GENTLE": "轻声", "HAPPY": "愉悦",
    "EXCITED": "惊喜", "ANGRY": "愤怒", "SAD": "难过",
}
DIRECTIONS = {
    "NEUTRAL": "用自然的普通话和面前的人交谈，语气放松，留出呼吸。",
    "GENTLE": "靠近对方，压低声音，用带一点气声的普通话轻声说，句尾轻轻落下。",
    "HAPPY": "带着笑意，轻松愉快地用普通话回应，声音明亮，节奏轻快。",
    "EXCITED": "像突然发现了意想不到的事，用普通话惊喜地脱口而出，声音扬起。",
    "ANGRY": "用普通话带着克制的怒气说，重读关键词，语气短促有力。",
    "SAD": "用普通话低声说，带一点哽咽，句尾渐弱，保留短暂的沉默。",
}
ENGLISH_DIRECTIONS = {
    "NEUTRAL": "Speak in a relaxed, natural conversational voice.",
    "GENTLE": "Speak softly, almost whispering to a friend close by.",
    "HAPPY": "Reply in a light, cheerful voice with a smile.",
    "EXCITED": "Speak with amazed delight, as if making an unexpected discovery.",
    "ANGRY": "Speak in a tense, angry voice, with short, emphatic phrases.",
    "SAD": "Speak slowly and sadly, with a catch in your voice. Let the ending fall away.",
}
VOICE_LABELS = {
    "Vivian": "Vivian · 女声", "Serena": "Serena · 女声",
    "Dylan": "Dylan · 男声", "Eric": "Eric · 男声", "Uncle_Fu": "Uncle Fu · 男声",
    "Ryan": "Ryan · 男声", "Aiden": "Aiden · 男声",
    "Ono_Anna": "Ono Anna · 女声", "Sohee": "Sohee · 女声",
}
EDITABLE = {"speaker", "voice", "instruction", "text", "emotion", "pauseMs", "gainDb", "seed"}


def needs_review(row):
    return not row.get("reviewed") and (
        row["inferred"] or row.get("sharedVoice") or (row.get("dialogue") and not row["speaker"])
    )


def matching_rows(data, category, query):
    query = query.strip().casefold()
    for i, row in enumerate(data["cues"]):
        if category == "待确认" and not needs_review(row):
            continue
        if category == "对白" and not row.get("dialogue", bool(row["speaker"])):
            continue
        if not query or any(query in row[k].casefold() for k in ("source", "text", "speaker")):
            yield i


def actor_voices(data):
    voices = {}
    for row in data["cues"]:
        if not row["speaker"] and row.get("dialogue"):
            continue
        voices.setdefault(row["speaker"], row["voice"])
    return voices


def actor_example(data, name):
    """Anonymous dialogue must not define the narrator's voice or seed."""
    return next((r for r in data["cues"] if r["speaker"] == name
                 and (name or not r.get("dialogue"))), None)


def update_line(data, index, changes, whole_role=False, confirmed=False, narration=None):
    """Apply one validated edit. Returns all affected indices for incremental UI updates."""
    if changes.keys() - EDITABLE:
        raise ValueError("原文和同步位置不可修改")
    rows = data["cues"]
    old = rows[index]
    edited = {**old, **changes}
    name_changed = edited["speaker"] != old["speaker"]
    if narration is not None and (not edited["speaker"] or name_changed):
        if not edited["speaker"] and (not narration) != old.get("dialogue", False):
            edited["dialogue"] = not narration
            name_changed = True
    if name_changed and edited["speaker"]:
        edited["dialogue"] = True
    if name_changed or confirmed:
        # Returning a line to the unnamed pool is not a confirmation. It must
        # be possible to find it later even if it was previously signed off.
        pending = edited.get("dialogue", False) and not edited["speaker"]
        edited.update(inferred=False, reviewed=confirmed or not pending)
    if name_changed or old["voice"] != edited["voice"]:
        edited.pop("sharedVoice", None)
    if edited == old:
        return []
    # Validate only the edited fields and this row, keeping edits to long books cheap.
    check_script({**data, "cues": [edited]})
    rows[index] = edited
    touched = [index]
    if (whole_role and edited["voice"] != old["voice"]
            and (edited["speaker"] or not edited.get("dialogue"))):
        for i, row in enumerate(rows):
            if not row["speaker"] and row.get("dialogue"):
                continue
            if row["speaker"] == edited["speaker"] and row["voice"] != edited["voice"]:
                row["voice"] = edited["voice"]
                row.pop("sharedVoice", None)
                touched.append(i)
    return touched


def read_script(path):
    if path.stat().st_size > 32 * 1024 * 1024:
        raise ValueError("脚本过大，请选择单章脚本")
    data = json.loads(path.read_text(encoding="utf-8-sig"))
    check_script(data)
    return data


def save_script(data, path):
    check_script(data)
    # A disk-full or interrupted save must not damage the last good draft.
    path = Path(path)
    fd, name = tempfile.mkstemp(dir=path.parent, prefix=".fr-", suffix=".tmp")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as out:
            json.dump(data, out, ensure_ascii=False, indent=2, allow_nan=False)
            out.write("\n")
        os.replace(name, path)
    finally:
        Path(name).unlink(missing_ok=True)
