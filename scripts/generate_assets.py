#!/usr/bin/env python3
"""Generate offline word and emoji assets for SURE KEY.

Usage:
    pip install wordfreq emoji
    python scripts/generate_assets.py --top-words 25000 --out app/src/main/assets
"""
from __future__ import annotations

import argparse
import json
import re
from pathlib import Path

from wordfreq import top_n_list, word_frequency
import emoji as emoji_lib

WORD_RE = re.compile(r"^[a-z]+(?:'[a-z]+)?$")
PIDGIN_WORDS = {
    "abeg": 950000, "abi": 900000, "oya": 900000, "wahala": 900000,
    "na": 1000000, "wetin": 900000, "dey": 950000, "sef": 850000,
    "sha": 850000, "una": 900000, "dem": 900000, "make": 950000,
    "come": 950000, "chop": 850000, "sabi": 900000, "jare": 800000,
    "oga": 850000, "biko": 800000, "gist": 800000, "sapa": 800000,
    "yawa": 800000, "comot": 750000, "go": 1000000, "don": 950000,
    "ehen": 750000, "sharp": 850000, "steady": 850000,
}
CATEGORY_WORDS = {
    "smileys": ("face", "smile", "grin", "laugh", "kiss", "emotion"),
    "people": ("person", "man", "woman", "boy", "girl", "hand", "family", "baby"),
    "animals": ("animal", "cat", "dog", "bird", "fish", "horse", "monkey", "bear"),
    "food": ("food", "drink", "fruit", "vegetable", "pizza", "burger", "coffee", "cake"),
    "travel": ("vehicle", "car", "airplane", "travel", "place", "map", "house", "building", "ship"),
    "objects": ("computer", "phone", "light", "book", "tool", "money", "gift", "clothing", "music"),
    "symbols": ("symbol", "arrow", "button", "check", "cross", "warning", "number", "flag"),
}

def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--top-words", type=int, default=25000)
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)

    frequencies: dict[str, int] = {}
    for raw in top_n_list("en", args.top_words):
        word = raw.lower().strip()
        if WORD_RE.fullmatch(word):
            frequencies[word] = max(1, round(word_frequency(word, "en") * 1_000_000_000))
    for word, frequency in PIDGIN_WORDS.items():
        frequencies[word] = max(frequencies.get(word, 0), frequency)

    with (args.out / "words_en.txt").open("w", encoding="utf-8", newline="\n") as out:
        out.write("# SURE KEY offline English + Nigerian Pidgin dictionary\n")
        for word, frequency in sorted(frequencies.items(), key=lambda item: (-item[1], item[0])):
            out.write(f"{word} {frequency}\n")

    emoji_map: dict[str, str] = {}
    for char, metadata in emoji_lib.EMOJI_DATA.items():
        if not isinstance(char, str) or not char:
            continue
        description = metadata.get("en", "") if isinstance(metadata, dict) else ""
        if not description:
            description = emoji_lib.demojize(char, language="en").strip(":")
        description = description.replace(":", " ").replace("_", " ").replace("-", " ").strip()
        if not description:
            continue
        terms = [description]
        for category, needles in CATEGORY_WORDS.items():
            if any(needle in description.lower() for needle in needles):
                terms.append(category)
        emoji_map[char] = " ".join(dict.fromkeys(terms))

    (args.out / "emojis_en.json").write_text(
        json.dumps(emoji_map, ensure_ascii=False, separators=(",", ":")) + "\n",
        encoding="utf-8",
    )
    print(f"Generated {len(frequencies):,} words and {len(emoji_map):,} emoji entries in {args.out}")

if __name__ == "__main__":
    main()
