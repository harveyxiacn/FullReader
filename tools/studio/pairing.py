"""Suggest two-person exchanges. No cue changes until a user accepts them."""

from dataclasses import dataclass
from itertools import groupby

from editor import update_line

MAX_UNANCHORED_TURNS = 8


@dataclass
class Turn:
    indices: tuple
    fixed: str = ""
    suggested: str = ""
    include: bool = True

    @property
    def editable(self):
        return bool(self.suggested)


@dataclass
class PairPlan:
    turns: list
    actors: dict

    @property
    def count(self):
        return sum(t.editable and t.include for t in self.turns)

    def flip(self, index):
        """Reverse only the remaining suggestions up to the next anchor."""
        for turn in self.turns[index:]:
            if not turn.editable:
                break
            turn.suggested = next(name for name in self.actors if name != turn.suggested)

    def apply(self, data):
        rows = data["cues"]
        changes = []
        # Work on a shallow copy, so a failed edit cannot leave half an
        # exchange applied. update_line replaces individual dictionaries.
        draft = {**data, "cues": rows.copy()}
        for turn in self.turns:
            if not turn.editable or not turn.include:
                continue
            actor = self.actors[turn.suggested]
            for i in turn.indices:
                if not _may_change(rows[i]):
                    continue
                edit = {"speaker": turn.suggested, "voice": actor["voice"]}
                if "seed" in actor:
                    edit["seed"] = actor["seed"]
                update_line(draft, i, edit, confirmed=True)
                changes.append((i, rows[i], draft["cues"][i].copy()))
        if changes:
            data["cues"] = draft["cues"]
        return changes


def undo_pairing(data, changes):
    rows = data["cues"]
    if any(rows[i] != after for i, _, after in changes):
        raise ValueError("这些台词已有新修改，无法整段撤销。可在台词列表中逐句调整。")
    for i, before, _ in changes:
        rows[i] = before


def _may_change(row):
    return (row.get("dialogue") and not row.get("reviewed")
            and (not row["speaker"] or row["inferred"]))


def pair_plans(data):
    rows = data["cues"]
    dialogue = [i for i, r in enumerate(rows) if r.get("dialogue")]
    # Older scripts have no turn/scene markers. Never guess these from text
    # offsets: one quote may contain several separately directed sentences.
    if any("turn" not in rows[i] or "scene" not in rows[i] for i in dialogue):
        return []
    plans = []
    for _, scene in groupby(dialogue, lambda i: rows[i]["scene"]):
        indices = list(scene)
        names = {rows[i]["speaker"] for i in indices if rows[i]["speaker"]}
        if len(names) != 2:
            continue
        actors = {}
        for i in indices:
            r = rows[i]
            if r["speaker"] and not r.get("sharedVoice") and not _may_change(r):
                actors.setdefault(r["speaker"], r)
        if len(actors) != 2 or len({r["voice"] for r in actors.values()}) < 2:
            continue
        previous, steps = None, 0
        turns = []
        for _, group in groupby(indices, lambda i: rows[i]["turn"]):
            ids = tuple(group)
            fixed = {rows[i]["speaker"] for i in ids if not _may_change(rows[i])}
            if fixed:
                # Reviewed anonymous speech or a split with conflicting
                # manual assignments ends the current suggestion run.
                previous = next(iter(fixed)) if len(fixed) == 1 else None
                turns.append(Turn(ids, fixed=previous or "已确认"))
                steps = 0
            elif previous and steps < MAX_UNANCHORED_TURNS:
                previous = next(name for name in actors if name != previous)
                turns.append(Turn(ids, suggested=previous))
                steps += 1
            else:
                turns.append(Turn(ids))
        plan = PairPlan(turns, actors)
        if plan.count:
            plans.append(plan)
    return sorted(plans, key=lambda p: -p.count)
