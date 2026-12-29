<p align="center"><img src="img/icon.png" alt="" width="112"></p>

<h1 align="center">Trilingual Keyboard</h1>

<p align="center">One Android keyboard for English, 國語 and 粵語, with dictation that follows you when you mix them.</p>

<p align="center"><img src="img/folded.png" alt="The keyboard between words, with the light, the tools and the languages, and while typing Cantonese, with the words across the whole bar" width="820"></p>

**For people who speak Cantonese but type in pinyin.** Maybe you learned pinyin at school and Cantonese at home. You know
how to say it, you know the characters, but you never learned Jyutping or Cangjie, and a normal pinyin keyboard keeps
offering you Mandarin. Here you type the pinyin you know, and Cantonese comes out.

That is how I type, and I switch between English, Mandarin and Cantonese in the middle of a sentence. No keyboard I tried
was made for that, so I made one. It is free, as it is. Take it, change it, share it.

> 識講廣東話，但係慣咗用拼音打字？呢個鍵盤就係為你而做。唔使學粵拼、倉頡或者速成，用漢語拼音就可以打出口語粵語，
> 例如 `wugai` → 唔該、`ximi` → 係咪。國語同廣東話嘅字庫分開，唔會撈亂。英文、國語、廣東話㩒一下就轉，亦支援注音。
> 語音輸入聽得明中英夾雜，永遠出繁體字。免費，歡迎拿去用、拿去改。

## What it does

**Three languages, one tap each.** EN, 國 and 粵 sit at the edge of the keyboard. One tap picks a language, with no
cycling and no holding. Each has its own color, so you see which one is on without reading.

**Cantonese by Hanyu Pinyin.** Spell each character the way you would in Mandarin and get written Cantonese: `wugai` for
唔該, `nixibiandu` for 你喺邊度. No tones needed. Characters whose Mandarin reading few people know also answer to how they
look or sound: 諗 is `nam`, `lam`, `nian` or `shen`, 踎低 is `maodi`, 曱甴 is `yueyou` or `gazha`. 國 types Mandarin the
same way, in Traditional characters. 注 (Zhuyin, 大千 layout) can be turned on in the settings.

**Mandarin and Cantonese never get mixed up.** Each has its own dictionary and its own memory. Type `ximi` in 國 and you
get 洗米, type it in 粵 and you get 係咪. The words you pick in one never change what the other offers you.

**One bar that never moves.** Tools, words and languages share one row above the keys. While you pick a Chinese word, the
words take the whole bar. Your app never jumps up and down.

**Dictation as a light.** Tap the light and talk. It takes the color of your language while it listens, and turns every
color while it works. Chinese always comes out in Traditional characters, and Cantonese stays Cantonese.

<p align="center"><img src="img/light.png" alt="The light when it is ready, listening and working" width="640"></p>

**Made for folding phones too.** Opened, the keyboard splits in two and the languages run down the right edge, where your
thumb is. The gap and the space between the keys can be set.

<p align="center"><img src="img/open.png" alt="The keyboard on an open folding phone, split in two with the languages down the right edge" width="640"></p>

<p align="center"><sub>The top picture is from a phone. The light and the open keyboard are drawings.</sub></p>

It also has everything of the keyboards it is built on: swipe typing, autocorrect, emoji, GIFs, clipboard history,
themes, and rewording of a text with AI.

## Install

1. Download the `.apk` file from the [releases page](https://github.com/coreywonggithub/trilingual-keyboard/releases) on
   your phone and open it. Android asks once whether you allow installing from there.
2. Follow the setup in the app: turn the keyboard on and choose it.
3. For dictation, add your own key for a speech service (OpenAI, Groq, Google Gemini and others), or download a model
   that runs on the phone without internet. Typing needs neither.

Needs Android 8 or later. I use my own copy of this keyboard on an OPPO foldable, and used it on a large Samsung before.
This shared version is the same keyboard with my personal settings taken out. So far it has only been through the
automatic tests, not on a phone.

## Your privacy

There is no server behind this keyboard, no ads and no tracking. What you type and what the keyboard learns stay on your
phone. Dictation goes straight from your phone to the service you choose, with your own key. The details are in the
[privacy page](PRIVACY_POLICY.md).

## Build it yourself

You need a Mac or Linux computer with JDK 17 and the Android SDK. The Chinese engine script is written for a Mac.

```bash
tools/fetch-sherpa-onnx.sh      # speech on the phone
tools/build-rime-android.sh     # the Chinese engine (NDK 29.0.14206865 and CMake 4.1.2)
./gradlew :app:assembleDebug
```

How the languages are kept apart is described in [docs/TRILINGUAL-IME-ARCHITECTURE.md](docs/TRILINGUAL-IME-ARCHITECTURE.md).
The Cantonese dictionary also works on a computer or an iPhone: see [rime-schema](rime-schema/README.md).

## Thanks

This keyboard stands on the work of others:

- [Dictate Keyboard](https://github.com/DevEmperor/DictateKeyboard) by DevEmperor, which this is a changed version of. All
  of the dictation started there. If you like it, [support its maker](https://paypal.me/DevEmperor).
- [FlorisBoard](https://github.com/florisboard/florisboard) by Patrick Goldinger and contributors, the keyboard under both.
- [Rime](https://github.com/rime/librime), [CC-CEDICT](https://www.mdbg.net/chinese/dictionary?page=cc-cedict) and
  [McBopomofo](https://github.com/openvanilla/McBopomofo) for the Chinese engine and words, and
  [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) for speech on the phone.

Neither Dictate Keyboard nor FlorisBoard is responsible for this version. Please do not send them its problems.

## License

The code is under the [Apache License 2.0](LICENSE), see also [NOTICE](NOTICE). The dictionaries have their own licenses,
listed in [data_attributions.txt](app/src/main/assets/license/data_attributions.txt).
