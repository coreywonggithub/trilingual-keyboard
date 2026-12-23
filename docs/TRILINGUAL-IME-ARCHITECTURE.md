# Trilingual keyboard architecture

This fork adds four explicit typing profiles on top of Dictate/FlorisBoard:

| Badge | Profile locale | Input | Output | Adaptive memory |
| --- | --- | --- | --- | --- |
| `EN` | `en-*` | English QWERTY | English | English only |
| `國` | `zh-TW` | Hanyu Pinyin | Traditional Mandarin | Shared 國/注 |
| `粵` | `yue-HK` | Hanyu Pinyin readings of written Cantonese characters | Colloquial Traditional Cantonese | Cantonese only |
| `注` | `zh-Bopo-TW` | Taiwanese Daqian Zhuyin | Traditional Mandarin | Shared 國/注 |

For example, the Cantonese profile should eventually convert `ni xi bian du` to `你喺邊度` and
`nan nan` to `囡囡`. It is not a Jyutping engine and must not silently rewrite colloquial Cantonese
as formal Mandarin.

## Non-negotiable isolation rules

1. A physical QWERTY layout may be shared, but candidate engines and user-learning databases may not.
2. Mandarin is identified by `zh-TW`; Cantonese is identified by `yue-HK`. Never infer the two are
   equivalent merely because both produce Traditional Chinese characters.
3. Profile buttons switch directly. They do not cycle through Android subtypes, so the selected mode
   remains visible and predictable.
4. An explicitly chosen dictation language remains separate from the typing profile. When dictation
   is set to automatic, the visible profile supplies the recognition hint (`en`, `zh-TW`, `yue-HK`,
   or `zh-TW` for Zhuyin) without sharing any typing dictionary or learning state.
5. Personal abbreviations such as `ASD` and `JUPAS` are preserved as exact user vocabulary.
6. Finished `國`, `粵`, and `注` dictation is normalized locally to Traditional Chinese after all AI
   cleanup, so a provider cannot reintroduce Simplified characters. English code-switching is left
   untouched, and Cantonese is never translated into Mandarin.

## Conversion engine

All three Chinese profiles use the deterministic Kotlin prefix/typo engine as an always-available
offline baseline. It loads Terra Pinyin, CC-CEDICT/Rime Essay, McBopomofo, and the separate profile
overlays. A clean-room JNI bridge to upstream BSD-licensed librime augments that baseline with
sentence composition and a persistent user dictionary. 國 and 注 use separate physical decoders but
share Mandarin learning; 粵 has an isolated colloquial-Cantonese dictionary and user history.

Candidate ranking combines corpus frequency, accepted-candidate counts, bounded previous-text
transitions, and the native Rime order. Spatial touch resolution combines the current spelling
distribution with an aggregate personal neighbour-confusion model. Neither model stores raw taps or
complete messages.
