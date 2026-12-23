# 粵語漢拼 — Cantonese Hanyu-Pinyin Rime schema

Type Cantonese by the toneless **Hanyu pinyin** you'd type for each character, get **Traditional** output.
This is the cross-platform port of the Trilingual Keyboard's Cantonese lexicon: it runs anywhere Rime runs
— macOS (Squirrel), Windows (Weasel), Linux (ibus/fcitx5), iOS (Hamster), Android (Trime).

Examples: 唔該 = `wugai` · 係咪 = `ximi` · 食飯 = `shifan` · 行山 = `hangshan` **or** `xingshan` · 傾偈 = `qingji` **or** `qinggai`.

## Files
- `trilingual_cantonese.schema.yaml` — the input method (toneless pinyin, table translator).
- `trilingual_cantonese.dict.yaml` — ~22k Cantonese entries (multi-key), imports the dict below.
- `trilingual_cc_cedict_modern_traditional.dict.yaml` — 122k Traditional words for standard coverage.

## Install on macOS (Squirrel)
1. Install Squirrel: `brew install --cask squirrel` (or from https://rime.im).
2. Copy all three files into `~/Library/Rime/`.
3. Add the schema to `~/Library/Rime/default.custom.yaml` (create it if missing):
   ```yaml
   patch:
     schema_list:
       - schema: trilingual_cantonese
   ```
4. Menu bar Squirrel ▸ **Deploy** (⌃⌥`). Switch input to Squirrel, press `` ` `` (or F4) to pick 粵語漢拼.
5. Type `wugai` → 唔該. If it deploys with errors, the log is in `~/Library/Rime/*.log`.

## Windows (Weasel) / Linux
Same three files go into the Rime user directory (`%APPDATA%\Rime` on Windows;
`~/.config/ibus/rime` or `~/.local/share/fcitx5/rime` on Linux), same `default.custom.yaml` patch, then Deploy.

## iOS (Hamster)
1. Install **Hamster** from the App Store (it's librime on iOS).
2. Import these three files as a schema (Hamster ▸ input schema ▸ import zip/folder), enable 粵語漢拼, Deploy.

## Status / next refinements
- v0.1 is **word-level** (`table_translator`): commit word by word, with prefix completion and greedy
  sentence composition. It works and carries the full Cantonese + Traditional lexicon.
- Next: a `script_translator` version (space-segmented syllables) for smoother full-sentence pinyin like
  luna_pinyin, plus optional inclusion of the rare-character Terra dictionary and real frequencies.

## License
The dictionaries are shared under CC BY-SA 4.0. `trilingual_cc_cedict_modern_traditional.dict.yaml` is made from
[CC-CEDICT](https://www.mdbg.net/chinese/dictionary?page=cc-cedict) (CC BY-SA 4.0) with word frequencies from
[Rime Essay](https://github.com/rime/rime-essay) (LGPL 3).
