#!/usr/bin/env python3
"""Generate the modern Traditional Pinyin seed used by the bridge provider.

CC-CEDICT supplies reviewed Traditional spellings and explicit Pinyin. Rime Essay supplies a
frequency signal for ranking common words above obscure homophones. Both inputs remain external
build-preparation data; the generated Rime-format dictionary is checked into app assets.
"""

from __future__ import annotations

import argparse
import gzip
import math
import re
from pathlib import Path


CEDICT_ROW = re.compile(r"^(\S+)\s+(\S+)\s+\[([^]]+)]\s+/")


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser()
    parser.add_argument("cedict", type=Path)
    parser.add_argument("essay", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--cedict-version", required=True)
    parser.add_argument("--essay-commit", required=True)
    return parser.parse_args()


def open_text(path: Path):
    if path.suffix == ".gz":
        return gzip.open(path, "rt", encoding="utf-8-sig")
    return path.open(encoding="utf-8-sig")


def normalize_pinyin(raw: str) -> str:
    normalized = raw.lower().replace("u:", "v").replace("ü", "v")
    return "".join(char for char in normalized if "a" <= char <= "z")


def normalized_weight(frequency: int | None) -> int:
    if frequency is None:
        return 450
    return max(450, min(1000, round(400 + 100 * math.log10(frequency + 1))))


def main() -> None:
    args = parse_args()
    essay_frequency: dict[str, int] = {}
    with args.essay.open(encoding="utf-8") as essay:
        for raw in essay:
            fields = raw.rstrip("\n").split("\t")
            if len(fields) == 2 and fields[1].isdigit():
                essay_frequency[fields[0]] = int(fields[1])

    entries: dict[tuple[str, str], int] = {}
    with open_text(args.cedict) as cedict:
        for raw in cedict:
            if raw.startswith("#"):
                continue
            match = CEDICT_ROW.match(raw.rstrip("\r\n"))
            if match is None:
                continue
            traditional = match.group(1)
            code = normalize_pinyin(match.group(3))
            if not code:
                continue
            key = (traditional, code)
            weight = normalized_weight(essay_frequency.get(traditional))
            entries[key] = max(weight, entries.get(key, 0))

    rows = sorted(
        ((text, code, weight) for (text, code), weight in entries.items()),
        key=lambda row: (row[1], -row[2], row[0]),
    )
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open("w", encoding="utf-8", newline="\n") as output:
        output.write(
            "# Rime dictionary\n"
            "# encoding: utf-8\n"
            "#\n"
            "# Generated for Trilingual Keyboard from CC-CEDICT Traditional entries and Pinyin,\n"
            "# ranked with Rime Essay word frequencies. See app asset attributions for licenses.\n"
            f"# CC-CEDICT version: {args.cedict_version}\n"
            f"# Rime Essay commit: {args.essay_commit}\n"
            "---\n"
            "name: trilingual_cc_cedict_modern_traditional\n"
            "version: \"2026.07.21\"\n"
            "sort: by_weight\n"
            "...\n"
        )
        for text, code, weight in rows:
            output.write(f"{text}\t{code}\t{weight}\n")


if __name__ == "__main__":
    main()
