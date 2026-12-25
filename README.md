# SURE KEY — Android keyboard starter

A native Android Input Method Editor (IME) starter app, package `com.surex.surekey`.

## Build a debug APK
Requires JDK 17 and Android SDK Platform 35.
```bash
gradle assembleDebug
```
APK output: `app/build/outputs/apk/debug/app-debug.apk`

## Install and activate
1. Install the APK.
2. Open SURE KEY.
3. Tap **Enable SURE KEY** and enable it in Android keyboard settings.
4. Tap **Select SURE KEY** and choose it as the active keyboard.

## Features in this early MVP
- Native Android QWERTY keyboard layout.
- Small offline English and Nigerian Pidgin suggestions.
- Emoji insertion.
- Dark/light keyboard theme toggle.
- Basic local text formatting and quick phrases.
- Clipboard paste from the current Android clipboard.
- Voice recognition through the device's speech-recognition provider.

## Limitations
- This is not yet a full AI language model; AI Fix is basic local formatting.
- Swipe typing is not implemented as a working gesture decoder yet.
- Sticker packs, advanced autocorrect, full clipboard history, and richer themes remain future work.
- Voice recognition availability and whether processing is on-device depend on the Android speech provider.
- The app does not request internet access and does not send typed text to a server.

This is an early test build, not a finished production keyboard. Test carefully before using it as your everyday keyboard.
