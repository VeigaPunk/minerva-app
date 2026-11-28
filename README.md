# [Minerva APK 1.1 — Download the OLED release](https://github.com/VeigaPunk/minervaapk/releases/tag/v1.1-oled)

**A small, quiet way to find something good to read.**

No account. No sign-up. No AI assistant in the middle.

## Install

1. **[Open the release page](https://github.com/VeigaPunk/minervaapk/releases/tag/v1.1-oled)** and download **Minerva-APK-1.1.apk**. Sign in to GitHub if needed.
2. Open the APK on your Android phone and allow installation from your browser or file manager if asked.
3. Open **Minerva APK** and search.

Requires Android 10 or later. The Internet is the only permission requested.

## How it works

1. Type a book title, author, paper topic, arXiv ID, or DOI.
2. Choose a result and tap **Download**.
3. Find your document in your phone's **Downloads** folder.

**Books** come from Project Gutenberg's public-domain collection. **Papers** come from arXiv and other open-access sources found by DOI. Availability varies: not every title or paper is freely available, and a source may occasionally be offline.

## Made for reading, not tinkering

- OLED-black interface with JetBrains Mono NL typography
- Simple Books / Papers switch and one search bar
- Small, self-signed prototype release for Android 10+
- No tracking, ads, backups, or saved search history

## A note for developers

The app is written natively for Android. Build with JDK 17 and Android SDK 36:

```sh
./gradlew test assembleDebug
```

The debug APK is in `app/build/outputs/apk/debug/`. Build caches, signing keys, and host settings are not included in the repository. Debug and self-signed release builds use different certificates; Android may ask you to uninstall one before installing the other.

Minerva is a prototype, not a Google Play publisher release. If Android warns about an unrecognized developer, that is expected for a self-signed APK.

## Credits

Behavior inspired by [AaronPlug](https://github.com/VeigaPunk/aaronplug), using public-domain books and openly available papers instead of unauthorized mirrors.

Supplied **Wisdom Owl** artwork used unchanged. **JetBrains Mono NL Nerd Font** by the JetBrains and Nerd Fonts contributors, included under the SIL Open Font License.
