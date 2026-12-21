# BoltBoard

A Gboard-style Android keyboard with no Google services, accounts or tracking. Built by [Bolt Advantage](https://github.com/boltadvantage) as a fork of [HeliBoard](https://github.com/HeliBorg/HeliBoard).

## Features

- **Gboard-like look:** rounded keys, a clean toolbar and a tall emoji panel that scrolls continuously with section headers.
- **Better typing accuracy:** tuned autocorrect, and emoji suggestions as you type (for example "pizza" suggests 🍕).
- **Emoji search,** with your recent searches saved.
- **GIF search** powered by [KLIPY](https://klipy.com), with your recent searches saved. GIFs are inserted directly into apps that support them and pasted everywhere else.
- **Offline voice typing:** speech is recognised entirely on your phone, with punctuation and capital letters. Audio is never saved or sent anywhere.
- **Clipboard history and tap-to-paste:** the item you just copied shows above the keys so you can paste it with one tap. Clips that apps mark as sensitive, such as passwords from a password manager, are not kept in history.
- Everything HeliBoard offers: many languages and layouts, themes, one-handed mode, and a personal dictionary.

## Install

Download the latest APK from [Releases](https://github.com/boltadvantage/boltboard/releases/latest).

To get updates automatically, add this page's address to [Obtainium](https://github.com/ImranR98/Obtainium): `https://github.com/boltadvantage/boltboard`

After installing:
1. Turn on BoltBoard in **Settings → System → Keyboard → On-screen keyboard**.
2. Switch to BoltBoard as your keyboard.

## Setup

### GIFs (needs your own free KLIPY key)

BoltBoard does not include a GIF key. Each user enters their own:
1. Sign up at [partner.klipy.com](https://partner.klipy.com).
2. Open **API Keys** and create a key.
3. In BoltBoard, go to **Settings → Preferences → GIFs → Klipy API key** and paste it.

The key is stored only on your phone. Free test keys allow 100 requests per hour.

### Voice typing

Tap the mic on the keyboard's toolbar. The first time, BoltBoard asks for permission to use the microphone and downloads the speech model once (about 105 MB). After that, voice typing works offline.

**GrapheneOS users:** GIFs and the one-time voice model download need BoltBoard's **Network** permission. Turn it on in the app's permission settings.

## Privacy

BoltBoard uses the internet for two things only:
- GIF search, which goes to KLIPY.
- The one-time speech model download, which comes from the sherpa-onnx GitHub releases.

Typing, suggestions and voice recognition all stay on your phone.

## Building

The NDK's `ndk-build` can't handle spaces in the project path, so `build.sh` copies the source to a cache folder, builds there, and copies the APKs to `out/`:

```
./build.sh                    # debug build
./build.sh assembleRelease    # release build
```

To sign release builds, set these environment variables: `BOLTBOARD_KEYSTORE` (path to your keystore), `BOLTBOARD_KEYSTORE_PASSWORD`, and optionally `BOLTBOARD_KEY_ALIAS`.

## Credits and licenses

BoltBoard is licensed under the **GNU GPL v3.0**, like HeliBoard. See [LICENSE](LICENSE).

- [HeliBoard](https://github.com/HeliBorg/HeliBoard) (GPL-3.0), based on AOSP LatinIME and OpenBoard (Apache-2.0). HeliBoard's original README is in [README-HeliBoard.md](README-HeliBoard.md).
- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache-2.0) and [ONNX Runtime](https://github.com/microsoft/onnxruntime) (MIT) run voice recognition.
- Speech model: [NVIDIA Parakeet TDT-CTC 110M](https://huggingface.co/nvidia/parakeet-tdt_ctc-110m) (CC-BY-4.0), downloaded at runtime.
- Voice activity detection: [Silero VAD](https://github.com/snakers4/silero-vad) (MIT).
- Emoji dictionary: CLDR / Signal emoji data from [aosp-dictionaries](https://codeberg.org/Helium314/aosp-dictionaries).
- GIFs: [KLIPY](https://klipy.com).
- [Apache Commons Compress](https://commons.apache.org/proper/commons-compress/) (Apache-2.0).
