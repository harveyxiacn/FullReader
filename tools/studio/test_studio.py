"""Run in the synthesis environment: python -m unittest discover -s tools/studio."""

import copy
import hashlib
import json
import struct
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

from editor import actor_example, actor_voices, matching_rows, read_script, save_script, update_line
from render import RATE, check_script, pace_warning, render, take_key

EXAMPLE = Path(__file__).parent / "examples/rain_scene.json"


class ScriptTests(unittest.TestCase):
    def setUp(self):
        self.data = read_script(EXAMPLE)

    def test_sample_has_a_stable_cast(self):
        self.assertEqual(actor_voices(self.data), {"": "Vivian", "林晚": "Serena", "陆川": "Dylan"})
        self.assertEqual(17, len(self.data["cues"]))
        self.assertEqual([4, 7, 11, 14], list(matching_rows(self.data, "对白", "林晚")))

    def test_protect_original_and_keep_actor_edits_local(self):
        before = copy.deepcopy(self.data["cues"])
        with self.assertRaises(ValueError):
            update_line(self.data, 4, {"source": "不可覆盖"})
        with self.assertRaises(ValueError):
            update_line(self.data, 4, {"pauseMs": -1, "voice": "Eric"}, whole_role=True)
        self.assertEqual(before, self.data["cues"])
        changes = update_line(self.data, 4, {"voice": "Sohee", "text": "你听到了吗？"}, whole_role=True)
        self.assertEqual([4, 7, 11, 14], changes)
        for i, (original, edited) in enumerate(zip(before, self.data["cues"])):
            self.assertEqual(original["source"], edited["source"])
            self.assertEqual(original["sha256"], edited["sha256"])
            if i not in changes:
                self.assertEqual(original, edited)
            elif i != 4:
                self.assertEqual(original["text"], edited["text"])

    def test_confirm_and_save_copy(self):
        cue = self.data["cues"][7]
        cue.update(inferred=True, speaker="")
        self.assertEqual([7], list(matching_rows(self.data, "待确认", "")))
        update_line(self.data, 7, {"speaker": "林晚"}, confirmed=True)
        self.assertFalse(cue is self.data["cues"][7])
        self.assertEqual([], list(matching_rows(self.data, "待确认", "")))
        with tempfile.TemporaryDirectory() as td:
            dest = Path(td) / "校对稿.json"
            save_script(self.data, dest)
            self.assertEqual(self.data, read_script(dest))
            original = dest.read_bytes()
            self.data["cues"][0]["source"] = "different"
            with self.assertRaises(ValueError):
                save_script(self.data, dest)
            self.assertEqual(original, dest.read_bytes())

    def test_anonymous_dialogue_never_recasts_the_narrator_or_other_unknowns(self):
        for i in (0, 4):
            self.data["cues"][i].update(dialogue=True, speaker="", voice="Ryan")
        self.assertEqual(actor_example(self.data, "")["voice"], "Vivian")
        self.assertEqual(actor_voices(self.data)[""], "Vivian")
        changed = update_line(self.data, 4, {"voice": "Eric"}, whole_role=True)
        self.assertEqual([4], changed)
        changed = update_line(self.data, 1, {"voice": "Sohee"}, whole_role=True)
        self.assertNotIn(0, changed)
        self.assertNotIn(4, changed)
        self.assertEqual([0, 4], list(matching_rows(self.data, "待确认", "")))

    def test_named_shared_voice_stays_reviewable_until_recast_or_confirmed(self):
        self.data["cues"][4].update(sharedVoice=True, voice="Vivian")
        self.assertEqual([4], list(matching_rows(self.data, "待确认", "")))
        update_line(self.data, 4, {"voice": "Serena"})
        self.assertEqual([], list(matching_rows(self.data, "待确认", "")))

    def test_invalid_edits_are_rejected_before_loading_a_model(self):
        for key, value in (("gainDb", "-2.5"), ("gainDb", float("nan")), ("seed", True),
                           ("gainDb", 13), ("speaker", "bad\nlabel"), ("speaker", "晴"*41),
                           ("text", " "), ("text", "文"*1025), ("pauseMs", 1.2), ("inferred", "true"),
                           ("voice", []), ("start", 0.1), ("emotion", "other"), ("language", "no"),
                           ("sharedVoice", 1)):
            with self.subTest(key=key, value=str(value)[:16]), self.assertRaisesRegex(ValueError, "第 3 句"):
                data = copy.deepcopy(self.data)
                data["cues"][2][key] = value
                check_script(data)

    def test_unicode_offsets_are_utf16_units(self):
        r = self.data["cues"][-1]
        r["source"] = "🐈"
        r["sha256"] = hashlib.sha256(r["source"].encode()).hexdigest()
        r["end"] = r["start"] + 2
        check_script(self.data)
        r["end"] -= 1
        with self.assertRaises(ValueError):
            check_script(self.data)

    def test_retake_scope(self):
        r = self.data["cues"][2]
        self.assertEqual(take_key(r), take_key(dict(r, pauseMs=22, gainDb=1.5)))
        self.assertNotEqual(take_key(r), take_key(dict(r, seed=99)))
        self.assertNotEqual(take_key(r), take_key(dict(r, text="新台词。")))
        self.assertNotEqual(take_key(r), take_key(r, Path("different-model")))

    def test_optional_parser_version_is_an_exact_positive_integer(self):
        for value in (True, -1, 0, "1", 2**31):
            with self.assertRaisesRegex(ValueError, "章节解析版本"):
                check_script(dict(self.data, parserVersion=value))
        check_script(dict(self.data, parserVersion=1))

    def test_timing_check_ignores_breaths_deliberate_pauses_and_other_languages(self):
        line = dict(text="雾里传来一声悠长的低鸣。", emotion="NEUTRAL", pauseMs=5000)
        self.assertEqual("偏慢", pace_warning(line, 9.82))
        self.assertEqual("偏快", pace_warning(line, 1.1))
        self.assertEqual("", pace_warning(line, 3.1))
        self.assertEqual("", pace_warning(dict(line, emotion="GENTLE"), 7.2))
        self.assertEqual("", pace_warning(dict(line, text="嘘……"), 4))
        self.assertEqual("", pace_warning(dict(line, language="Japanese"), 12))


class AudioTests(unittest.TestCase):
    def setUp(self):
        import numpy as np
        import soundfile as sf
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.data = read_script(EXAMPLE)
        self.data["cues"] = self.data["cues"][:3]
        self.args = SimpleNamespace(output=self.root / "demo.frvoice", script=EXAMPLE,
                                    cache=self.root / "takes", mix_only=True, offline=True,
                                    listen=True, model=None, preview=None)
        self.args.cache.mkdir()
        seconds = np.arange(RATE//2) / RATE
        for i, r in enumerate(self.data["cues"]):
            audio = np.sin(seconds * (260+i*170) * np.pi * 2) * .12
            sf.write(self.args.cache / (take_key(r) + ".wav"), audio, RATE, subtype="FLOAT")

    def header(self):
        raw = self.args.output.read_bytes()
        self.assertEqual(b"FRVOICE1", raw[:8])
        start = 12 + struct.unpack(">I", raw[8:12])[0]
        header = json.loads(raw[12:start])
        audio = raw[start:]
        self.assertTrue(audio.startswith(b"OggS"))
        self.assertEqual(len(audio), header["audioBytes"])
        self.assertEqual(hashlib.sha256(audio).hexdigest(), header["audioSha256"])
        self.assertEqual(audio, self.args.output.with_suffix(".ogg").read_bytes())
        return header

    def test_mix_offline_and_preview_never_overwrites_pack(self):
        import soundfile as sf
        with patch("render.load_engine", side_effect=AssertionError("unexpected synthesis")):
            self.data["parserVersion"] = 1
            render(self.data, self.args)
            before = self.args.output.read_bytes()
            header = self.header()
            self.assertEqual(1, header["parserVersion"])
            self.assertEqual([0, 1240, 2065], [r["atMs"] for r in header["cues"]])
            self.assertEqual(3105, header["durationMs"])
            self.args.preview = 2
            render(self.data, self.args)
            self.assertEqual(before, self.args.output.read_bytes())
            preview = sf.info(self.root / "demo.preview.wav")
            self.assertEqual(RATE//2, preview.frames)
            self.assertEqual("PCM_16", preview.subtype)
            self.args.preview = None
            self.data.pop("ambience")
            render(self.data, self.args)
            dry = self.header()
            self.assertEqual(dry["cues"], header["cues"])
            self.assertNotEqual(dry["audioSha256"], header["audioSha256"])

    def test_missing_take_does_not_damage_previous_mix(self):
        self.args.output.write_bytes(b"original")
        self.data["cues"][2]["seed"] = 1234
        with self.assertRaisesRegex(ValueError, "第 3 句"):
            render(self.data, self.args)
        self.assertEqual(b"original", self.args.output.read_bytes())


if __name__ == "__main__":
    unittest.main()
