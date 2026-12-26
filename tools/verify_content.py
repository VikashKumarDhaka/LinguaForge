#!/usr/bin/env python3
from pathlib import Path
import re
import unicodedata

ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets"


def load(name, column_count, expected_rows):
    rows = [(line_number, line.split("|")) for line_number, line in
            enumerate((ASSETS / name).read_text(encoding="utf-8").splitlines(), 1)]
    assert len(rows) == expected_rows, (name, len(rows), expected_rows)
    for line_number, fields in rows:
        location = (name, line_number)
        assert len(fields) == column_count, location
        assert all(value and value == value.strip() for value in fields), location
        assert not any(re.search(r"[\x00-\x1f\ufffd]", value) for value in fields), location
    return [fields for _, fields in rows]


def normalized(text, keep_punctuation=False):
    text = unicodedata.normalize("NFKC", text).casefold()
    return " ".join(text.split() if keep_punctuation else re.findall(r"\w+", text))


all_prompts = set()
for track in ("spoken", "grammar"):
    lessons = load(f"{track}.txt", 10, 90)
    assert len({normalized(row[0]) for row in lessons}) == 90, track
    assert all(lessons[day - 1][0].endswith(("task", "transfer", "capstone")) for day in (15, 30, 90)), track
    for day, row in enumerate(lessons, 1):
        assert len({normalized(choice, keep_punctuation=True) for choice in row[5:8]}) == 3, (track, day)
        key = normalized(row[4])
        assert key not in all_prompts, (track, day)
        all_prompts.add(key)

checkpoint_rows = load("checkpoints.txt", 7, 48)
expected_sequence = [(track, str(stage)) for track in ("spoken", "grammar")
                     for stage in (0, 15, 30, 90) for _ in range(6)]
assert [tuple(row[:2]) for row in checkpoint_rows] == expected_sequence
for row in checkpoint_rows:
    key = normalized(row[2])
    assert key not in all_prompts, (row[0], row[1], row[2])
    all_prompts.add(key)
    assert len({normalized(choice, keep_punctuation=True) for choice in row[3:6]}) == 3, (row[0], row[1])

print("Content verified: 180 distinct lessons, 6 course routes and 48 checkpoint items.")
