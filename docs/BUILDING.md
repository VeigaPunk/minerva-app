# Building Minerva

Minerva is a native Android app. JDK 17+ and Android SDK 36 are required.

```sh
./gradlew testDebugUnitTest assembleRelease
```

The release APK is written to `app/build/outputs/apk/release/minerva.apk`. CI builds and tests the debug variant with `./gradlew assembleDebug testDebugUnitTest`.

## Signing

Release signing is read from an untracked `keystore.properties` at the repository root:

```properties
keystore=/absolute/path/to/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Without that file, `assembleRelease` produces an unsigned APK. Never commit the keystore or the properties file; both are ignored by Git.

## Layout

- `app/` — Android application module
- `fdroid/` — F-Droid build recipe, ready to copy into `fdroiddata`
- `fastlane/metadata/android/en-US/` — store listing text and changelog
- `LICENSES/` — license texts for third-party components and artwork
- `docs/` — developer documentation
