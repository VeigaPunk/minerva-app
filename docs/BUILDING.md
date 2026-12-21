# Building Minerva

Minerva is a native Android app. JDK 17+ and Android SDK 36 are required.

Minerva has two product flavors:

- `full` — the GitHub and F-Droid build with every catalog. Its code lives in `app/src/main` and `app/src/full`.
- `play` — the Google Play build. It searches only Project Gutenberg for books and arXiv plus Semantic Scholar open-access PDFs for papers; `app/src/full` is not compiled into it.

```sh
./gradlew testFullDebugUnitTest assembleFullRelease
```

The release APK is written to `app/build/outputs/apk/full/release/minerva.apk`. CI builds and tests both flavors' debug variants and builds the shrunk `full` release with `./gradlew assembleDebug testFullDebugUnitTest testPlayDebugUnitTest assembleFullRelease`.

### Google Play bundle

```sh
./gradlew testPlayDebugUnitTest bundlePlayRelease -Pminerva.playSigning=/absolute/path/to/upload.properties
```

The bundle is written to `app/build/outputs/bundle/playRelease/app-play-release.aab`. `minerva.playSigning` (or the `MINERVA_PLAY_SIGNING` environment variable) names a properties file holding the Play upload key, kept outside the repository:

```properties
storeFile=/absolute/path/to/upload.jks
storePassword=...
keyAlias=upload
keyPassword=...
```

Without it, `bundlePlayRelease` produces an unsigned bundle.

## Signing

`full` release signing is read from an untracked `keystore.properties` at the repository root:

```properties
keystore=/absolute/path/to/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Without that file, `assembleFullRelease` produces an unsigned APK. Never commit the keystore or the properties file; both are ignored by Git.

## Layout

- `app/` — Android application module (`src/main` shared, `src/full` sideload-only catalogs, `src/play` Play-only replacements)
- `fdroid/` — F-Droid build recipe, ready to copy into `fdroiddata`
- `fastlane/metadata/android/en-US/` — store listing text and changelog
- `LICENSES/` — license texts for third-party components and artwork
- `docs/` — developer documentation
