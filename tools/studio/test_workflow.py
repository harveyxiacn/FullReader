"""Tests for local book import, chapter selection, casting and built-in previews."""

import copy
import tempfile
import unittest
from pathlib import Path

from books import BookSession, chapter_matches, consistent_voices, find_java, libraries, ocr_paragraphs
from editor import matching_rows, needs_review, read_script, update_line
from example_audio import packaged_example, prepare, preview_clip, save_example, unpack_example
from pairing import pair_plans, undo_pairing

HERE = Path(__file__).parent
SAMPLE = HERE / "examples/rain_scene.json"
PACK = HERE.parents[1] / "app/src/main/assets/rain_scene.frvoice"


class PairTests(unittest.TestCase):
    def setUp(self):
        self.data = read_script(SAMPLE)
        source = self.data["cues"]
        self.data["cues"] = rows = [source[i] for i in (4, 6, 7, 10, 11, 13, 14)]
        for r, n in zip(rows, [1, 2, 3, 3, 4, 5, 6]):
            r.update(scene=0, turn=n)
        for i in (2, 3, 4, 6):
            rows[i].update(speaker="", inferred=False)

    def test_suggestions_require_confirmation_and_keep_one_turn_together(self):
        before = copy.deepcopy(self.data["cues"])
        plan, = pair_plans(self.data)
        self.assertEqual(3, plan.count)
        self.assertEqual(["", "", "林晚", "陆川", "", "林晚"], [t.suggested for t in plan.turns])
        self.assertEqual((2, 3), plan.turns[2].indices)
        self.assertEqual(before, self.data["cues"])
        plan.flip(2)
        self.assertEqual(["", "", "陆川", "林晚", "", "林晚"], [t.suggested for t in plan.turns])
        plan.turns[3].include = False
        changes = plan.apply(self.data)
        self.assertEqual([2, 3, 6], [i for i, *_ in changes])
        for i in (0, 1, 4, 5):
            self.assertEqual(before[i], self.data["cues"][i])
        for i in (2, 3):
            edited = self.data["cues"][i]
            self.assertTrue(edited["reviewed"])
            self.assertFalse(needs_review(edited))
            self.assertEqual("陆川", edited["speaker"])
            self.assertEqual(before[1]["voice"], edited["voice"])
            self.assertEqual(before[1]["seed"], edited["seed"])
            for field in ("sha256", "instruction", "text", "start", "end"):
                self.assertEqual(before[i][field], edited[field])
        undo_pairing(self.data, changes)
        self.assertEqual(before, self.data["cues"])

    def test_no_third_character_or_scene_crossing_or_legacy_guess(self):
        rows = self.data["cues"]
        rows[4].update(speaker="沈舟", voice="Aiden")
        self.assertEqual([], pair_plans(self.data))
        rows[4].update(speaker="")
        rows[1].update(scene=1)
        self.assertEqual([], pair_plans(self.data))
        rows[1].update(scene=0)
        del rows[0]["turn"]
        self.assertEqual([], pair_plans(self.data))

    def test_clearing_a_confirmed_name_puts_dialogue_back_in_review(self):
        for index in (0, 2):
            update_line(self.data, index, {"speaker": "林晚"}, confirmed=True)
            update_line(self.data, index, {"speaker": ""}, narration=False)
            self.assertIn(index, list(matching_rows(self.data, "待确认", "")))
            update_line(self.data, index, {}, narration=False, confirmed=True)
            self.assertFalse(needs_review(self.data["cues"][index]))
            update_line(self.data, index, {}, narration=True)
            self.assertFalse(needs_review(self.data["cues"][index]))
            update_line(self.data, index, {}, narration=False)
            self.assertTrue(needs_review(self.data["cues"][index]))

    def test_confirmed_anonymous_speech_and_newer_edits_are_protected(self):
        rows = self.data["cues"]
        rows[2].update(reviewed=True)
        plan, = pair_plans(self.data)
        self.assertFalse(plan.turns[2].editable)
        self.assertFalse(plan.turns[3].editable)
        changes = plan.apply(self.data)
        self.assertEqual([6], [i for i, *_ in changes])
        update_line(self.data, 6, {"text": "刚又响了一下。"})
        with self.assertRaises(ValueError):
            undo_pairing(self.data, changes)
        self.assertEqual("刚又响了一下。", self.data["cues"][6]["text"])

    def test_per_line_guest_voice_and_shared_voices_are_not_locked_in(self):
        rows = self.data["cues"]
        self.assertEqual({"林晚": "Serena", "陆川": "Dylan"}, consistent_voices(self.data))
        rows[5]["voice"] = "Aiden"
        rows[0]["sharedVoice"] = True
        self.assertEqual({}, consistent_voices(self.data))

    def test_narration_and_unidentified_dialogue_are_independent(self):
        update_line(self.data, 2, {"speaker": "", "voice": "Vivian"}, narration=True)
        self.assertFalse(self.data["cues"][2]["dialogue"])
        self.assertNotIn(2, list(matching_rows(self.data, "对白", "")))
        self.assertTrue(self.data["cues"][3]["dialogue"])


class BookTests(unittest.TestCase):
    def test_quick_chapter_search_and_chinese_ocr_spacing(self):
        chapters = [{"title": "第一章 雨季"}, {"title": "第二章 归来"}]
        self.assertEqual([1], list(chapter_matches(chapters, "归")))
        self.assertEqual([0], list(chapter_matches(chapters, "1")))
        self.assertEqual([0, 1], list(chapter_matches(chapters, " ")))
        self.assertEqual(["林晚说：“等一等。”", "Hello world"], list(ocr_paragraphs(
            ["林 晚 说 ： “ 等 一 等 。 ”", "  ", "Hello world"])))

    @unittest.skipUnless(find_java() and (libraries() / "studio-reader.jar").exists(), "requires :studio-reader:installReader")
    def test_pc_source_and_android_export_agree_on_every_sample_offset(self):
        reference = read_script(SAMPLE)
        with BookSession(SAMPLE.with_suffix(".txt")) as book:
            data = book.script(0)
            self.assertEqual(reference["chapterSha256"], data["chapterSha256"])
            for reference_row, row in zip(reference["cues"], data["cues"], strict=True):
                for key in ("start", "end", "source", "sha256", "speaker", "dialogue"):
                    self.assertEqual(reference_row[key], row[key])
            with self.assertRaises(ValueError):
                book.script(1)
        self.assertTrue(book.closed)
        self.assertIsNone(book.process)

    @unittest.skipUnless(PACK.exists(), "run inside the Android checkout")
    def test_packaged_preview_matches_only_unchanged_performances(self):
        data = read_script(SAMPLE)
        with tempfile.TemporaryDirectory() as td:
            folder = Path(td)
            (folder / "examples").mkdir()
            (folder / "examples/rain_scene.json").write_bytes(SAMPLE.read_bytes())
            pack = folder / "examples/rain_scene.frvoice"
            pack.write_bytes(PACK.read_bytes())
            prepare(pack, folder / "samples")
            self.assertEqual(pack, packaged_example(data, folder))
            target = folder / "sample.frvoice"
            save_example(pack, target)
            self.assertEqual(target.read_bytes(), pack.read_bytes())
            self.assertEqual(unpack_example(pack)[1], target.with_suffix(".ogg").read_bytes())
            self.assertTrue(preview_clip(data, 4, folder).is_file())
            data["cues"][4]["seed"] = 197
            self.assertIsNone(packaged_example(data, folder))
            self.assertIsNone(preview_clip(data, 4, folder))
            self.assertTrue(preview_clip(data, 5, folder).is_file())


if __name__ == "__main__":
    unittest.main()
