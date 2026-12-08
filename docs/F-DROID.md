# F-Droid

The repository is prepared for an F-Droid submission:

- Source under GPL-3.0-or-later; see the root [`LICENSE`](../LICENSE).
- Build recipe in [`fdroid/com.minervaapk.yml`](../fdroid/com.minervaapk.yml) for copying into `fdroiddata`.
- Store listing text and changelog under [`fastlane/metadata/android/en-US`](../fastlane/metadata/android/en-US).
- Release builds are unsigned when `keystore.properties` is absent, so F-Droid can build and sign them itself.

## Status

Not submitted yet. Because the app's primary sources are community-run shadow libraries, F-Droid is expected to mark it **NonFreeNet**; acceptance is not guaranteed.

## Signatures

The GitHub release APK is self-signed. F-Droid only distributes builds it compiles and signs itself, so its APK has a different signature. Uninstall the GitHub build before installing an F-Droid build; otherwise Android rejects the update.

## Submitting

1. Fork `fdroiddata` and copy [`fdroid/com.minervaapk.yml`](../fdroid/com.minervaapk.yml) to `metadata/com.minervaapk.yml`.
2. Confirm the `Builds` entry points at the release tag and the matching `versionCode`/`versionName`. Releases after v1.2 have `full` and `play` product flavors: their `Builds` entries need `gradle: [full]` instead of `gradle: [yes]`.
3. Open a merge request. Reviewers may request a reproducible-build setup or changes to the anti-feature list.
