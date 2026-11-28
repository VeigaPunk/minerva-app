# Minerva APK

A standalone Android prototype for finding books and academic papers without an LLM, backend, account, API key, or companion Node.js service. Search, choose a result, and let Android download it to the device's standard **Downloads** folder.

## App

- **Name / package:** Minerva APK / `com.minervaapk`
- **Devices:** Android 7.0 (API 24) or newer
- **Interface:** one search field, Books / Papers tabs, compact results, direct download actions
- **Books:** public-domain EPUBs from Project Gutenberg, indexed by [Gutendex](https://gutendex.com/)
- **Papers:** PDFs from the [arXiv API](https://info.arxiv.org/help/api/index.html)
- **Downloads:** Android `DownloadManager`, `Environment.DIRECTORY_DOWNLOADS`
- **UI icons:** supplied Wisdom Owl resource pack, preserved unchanged

Unlike the paper *extraction* flow in [AaronPlug](https://github.com/VeigaPunk/aaronplug), this app downloads original documents rather than converting them to LaTeX or Markdown. It deliberately omits AaronPlug's unauthorized mirror and paywall-bypass sources. Catalog availability, copyright status, and paper access vary by work; only directly available public-domain or open-access documents are offered. Source availability is not guaranteed.

No model interprets queries or downloads. HTTPS requests go directly to the public catalog/file URLs.

## Build

Install JDK 17+ and Android SDK Platform 36. Set `sdk.dir` in `local.properties` or `ANDROID_HOME`, then run:

```sh
./gradlew test assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk`. A debug APK is signed by Android's local debug key, not a production publishing key. Release signing setup is intentionally not committed.

## Privacy

Minerva APK sends search terms to Gutendex or arXiv and requests the selected file from its source. It stores no search history and requires only the Android Internet permission. Downloads are managed by the operating system. It has no analytics, account, tracking, or custom server.

## Attribution

Launcher icon resources are integrated verbatim from the approved Wisdom Owl icon pack. No new icon artwork or generative imagery is used. The `aaron` naming in the reference CLI is not reused as this app's identity.
