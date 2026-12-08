# F-Droid

The repository is prepared for an F-Droid submission:

- Source under GPL-3.0-or-later; see the root [`LICENSE`](../LICENSE).
- Build recipe in [`fdroid/com.minervaapk.yml`](../fdroid/com.minervaapk.yml), ready to copy into `fdroiddata` as `metadata/com.minervaapk.yml`. It builds the `full` flavor of 1.2.1 (versionCode 4) from commit `28e5fa1` and declares the **NonFreeNet** anti-feature for LibGen, Sci-Hub, Crossref and Semantic Scholar.
- Store listing text and changelogs under [`fastlane/metadata/android/en-US`](../fastlane/metadata/android/en-US); F-Droid reads them from the source, so the recipe carries no summary or description.
- Release builds are unsigned when `keystore.properties` is absent, so F-Droid can build and sign them itself. `fdroid build` also strips the signing configuration and removes the Gradle wrapper before building.

## Status

Not submitted yet. The recipe passes `fdroid lint`, builds with `fdroid build -l com.minervaapk`, and `fdroid scanner` finds no problems in the source or the APK. F-Droid has accepted LibGen, Sci-Hub and Anna's Archive clients before under NonFreeNet, but acceptance is a reviewer's decision.

## Signatures

The GitHub release APK is signed with the developer key. F-Droid signs its own builds, so its APK has a different signature unless the recipe is switched to reproducible builds (below). Uninstall the GitHub build before installing an F-Droid build; otherwise Android rejects the update.

## Reproducible builds

F-Droid's build of 1.2.1 matches a `full` release APK built with `./gradlew assembleFullRelease` from a clean Git clone of the same commit, apart from the signature. Build release APKs from a Git checkout: Android Gradle Plugin records the commit in `META-INF/version-control-info.textproto`, and a build outside Git does not match.

To have F-Droid ship the developer-signed APK, publish the release on GitHub with the tag `v<versionName>` and the asset `minerva.apk`, then add to the recipe:

```yaml
Binaries: https://github.com/VeigaPunk/minerva-app/releases/download/v%v/minerva.apk
AllowedAPKSigningKeys: 9e673e97dfd5434fddae77e2295617df50f7d9ca23dd7f591259c18cfbb225a9
```

## Submitting

1. Fork `fdroiddata` on GitLab and create a branch named `com.minervaapk`.
2. Copy [`fdroid/com.minervaapk.yml`](../fdroid/com.minervaapk.yml) to `metadata/com.minervaapk.yml`.
3. Open a merge request titled `New app: Minerva (com.minervaapk)` and fill in the template.
4. Tag later releases `v<versionName>` (for example `v1.2.2`): the recipe updates from tags and builds the `full` flavor.
