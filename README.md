# Minerva App

**A small, quiet way to find something good to read.**

No account. No sign-up. No AI assistant in the middle.

**[Download minerva.apk](https://github.com/VeigaPunk/minerva-app/releases/latest/download/minerva.apk)** · Android 10+ · Internet permission only.

## Install

1. Download **minerva.apk** from the [latest release](https://github.com/VeigaPunk/minerva-app/releases/latest).
2. Open the APK on your phone and allow installation from your browser or file manager if asked.
3. Open **Minerva** and search.

## How it works

1. Type a book title, author, paper topic, arXiv ID, or DOI.
2. Choose a result and tap **Download**.
3. Find your document in your phone's **Downloads** folder.

**Books** come from LibGen first, with Project Gutenberg's public-domain collection as a fallback. **Papers** with a DOI are fetched from Sci-Hub first. Keyword paper searches resolve candidate DOIs through Crossref and then try Sci-Hub, falling back to arXiv and Semantic Scholar. Mirrors rotate, can be blocked by a network or region, and availability varies, so not every title or paper can be fetched.

## Made for reading, not tinkering

- OLED-black interface with JetBrains Mono NL typography
- Simple Books / Papers switch and one search bar
- Native Android UI for Android 10+ (API 29)
- No tracking, ads, backups, or saved search history
- Internet permission only

## Release status

The release APK is self-signed, not a Google Play publisher release. Android may warn about an unrecognized developer; that is expected. The release certificate differs from debug builds, so Android may ask you to uninstall a debug build before installing the release APK.

## F-Droid

The repository is prepared for an F-Droid submission:

- Source under GPL-3.0-or-later (see [`LICENSE`](LICENSE)).
- Build recipe in [`fdroid/com.minervaapk.yml`](fdroid/com.minervaapk.yml) for copying into `fdroiddata`.
- Store listing text and changelog under [`fastlane/metadata/android/en-US`](fastlane/metadata/android/en-US).
- Release builds are unsigned when `keystore.properties` is absent, so F-Droid can build and sign them itself.

It has not been submitted yet. Because the app's primary sources are community-run shadow libraries, F-Droid is expected to mark it **NonFreeNet**; acceptance is not guaranteed. F-Droid builds carry F-Droid's signature, so uninstall the GitHub build before installing an F-Droid build.

## Build

JDK 17+ and Android SDK 36 are required.

```sh
./gradlew testDebugUnitTest assembleRelease
```

The release APK is written to `app/build/outputs/apk/release/minerva.apk`. CI builds and tests the debug variant with `./gradlew assembleDebug testDebugUnitTest`.

Release signing is read from an untracked `keystore.properties` at the repository root:

```properties
keystore=/absolute/path/to/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Without that file, `assembleRelease` produces an unsigned APK.

## License

Source code and original project artwork are licensed under the **GNU General Public License v3.0 or later**. See [`LICENSE`](LICENSE) and [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md). Third-party components keep their own licenses: jsoup (MIT) and JetBrains Mono NL Nerd Font (SIL OFL 1.1).

## Legal

Minerva hosts no books or papers. It queries third-party services and hands download URLs to Android's Download Manager. LibGen and Sci-Hub are legally contested and blocked in some jurisdictions; availability varies. Use the app only for material you may lawfully access.

## Credits

Behavior inspired by [AaronPlug](https://github.com/VeigaPunk/aaronplug). Minerva links to LibGen and Sci-Hub as sources, with public-domain and open-access fallbacks. **Wisdom Owl** launcher artwork is part of this project. **JetBrains Mono NL Nerd Font** by the JetBrains and Nerd Fonts contributors is included under the SIL Open Font License.
