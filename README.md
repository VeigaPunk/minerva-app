# Minerva App

**A small, quiet way to find something good to read.**

No account. No sign-up. No AI assistant in the middle.

**[Download minerva.apk](https://github.com/VeigaPunk/minerva-app/raw/downloads/minerva.apk)** · Android 10+ · Internet permission only.

## Install

1. Download **[minerva.apk](https://github.com/VeigaPunk/minerva-app/raw/downloads/minerva.apk)** ([checksum](https://github.com/VeigaPunk/minerva-app/tree/downloads)).
2. Open the APK on your phone and allow installation from your browser or file manager if asked.
3. Open **Minerva** and search.

## How it works

1. Type a book title, author, paper topic, arXiv ID, or DOI.
2. Choose a result and tap **Download**.
3. When the button changes to **Open**, tap it to read in your own EPUB or PDF app, or find the file in your phone's **Downloads** folder.

**Books** come from LibGen first, with Project Gutenberg's public-domain collection as a fallback. **Papers** with a DOI are fetched from Sci-Hub first. Keyword paper searches resolve candidate DOIs through Crossref and then try Sci-Hub, falling back to arXiv and Semantic Scholar. Mirrors rotate, can be blocked by a network or region, and availability varies, so not every title or paper can be fetched.

## Made for reading, not tinkering

- OLED-black interface with JetBrains Mono NL typography
- Simple Books / Papers switch and one search bar
- Native Android UI for Android 10+ (API 29)
- No tracking, ads, backups, or saved search history
- Internet permission only

## Release status

The release APK is self-signed, not a Google Play publisher release. Android may warn about an unrecognized developer; that is expected. The release certificate differs from debug builds, so Android may ask you to uninstall a debug build before installing the release APK.

## Legal

Minerva hosts no books or papers. It queries third-party services and hands download URLs to Android's Download Manager. LibGen and Sci-Hub are legally contested and blocked in some jurisdictions; availability varies. Use the app only for material you may lawfully access.

## Credits

Minerva links to LibGen and Sci-Hub as sources, with public-domain and open-access fallbacks. **Wisdom Owl** launcher artwork was generated with ChatGPT and is released under CC0 1.0. **JetBrains Mono NL Nerd Font** by the JetBrains and Nerd Fonts contributors is included under the SIL Open Font License.

## For developers

Build and signing instructions, F-Droid packaging notes, and licensing details live in [docs/](docs/):

- [Building Minerva](docs/BUILDING.md)
- [F-Droid](docs/F-DROID.md)
- [Licensing](docs/LICENSING.md)

The Minerva source code is free software under GPL-3.0-or-later.
