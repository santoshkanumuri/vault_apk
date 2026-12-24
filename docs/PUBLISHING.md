# Release builds and downloads

The phone release is version 2.3.3, version code 74, package `com.application.private_vault`. Use the existing release key to keep updates installable over earlier releases.

## Signing setup

Install JDK 17, Android SDK API 36, and Build Tools 36.0.0. Set the SDK path in `local.properties` as shown in the [README](../README.md#build-from-source).

The phone build reads signing properties from `NUVORI_SIGNING_PROPERTIES`, or defaults to `~/.private-vault-signing/signing.properties`. The file names `storeFile` and `keyAlias`. Keep signing files and passwords outside the repository. Without the signing file, Gradle produces unsigned release outputs.

The password lives in Windows Credential Manager, not in the file or on a command line (security review L-14). `scripts\create-release-signing.ps1` makes a new key and stores its password there. For an existing key whose password is still in `signing.properties`, run `scripts\create-release-signing.ps1 -MoveToCredentialManager` once: it stores the password and removes it from the file. Then run release builds through `scripts\release-build.ps1`, which hands the password to Gradle in its environment for that run only. A password still in the file keeps working.

## Build and verify

Run from the project root on Windows:

```powershell
.\scripts\release-build.ps1 :app:testDebugUnitTest :watchcommon:test :app:lintRelease :app:assembleRelease :app:bundlePlay
```

On macOS or Linux, use `sh gradlew` with the same tasks.

The phone app has two release builds:

- **Google Play:** upload the AAB from `:app:bundlePlay` (`app/build/outputs/bundle/play/`). This build has no Auto sync. Google Play allows a foreground service only while a task runs, not one that waits for devices. So this build has no foreground service permission (`app/src/play/AndroidManifest.xml`). Wi-Fi sync runs when Nuvori opens, when a change is saved and when the user taps Sync now. It also checks in the background, about every 15 minutes unless the user chooses 30 or 60, on Wi-Fi where the devices have synced before (`SyncWindowScheduler`); a setting turns these checks off. Google Drive sync runs in the background as before.
- **Website APK:** `:app:assembleRelease` (`app/build/outputs/apk/release/`) keeps Auto sync.

Both builds have the same app ID, version and signing key, so either one updates the other. Do not upload `:app:bundleRelease` to Google Play: it has the foreground service. In the Play Console, check every track (internal, closed, open and production). An older bundle with the permissions still in a track triggers the foreground service review again.

Build the watch companion separately. It uses version 2.1.2, code 360012:

For each new Google Play upload, update `versionCode` in `wear/build.gradle.kts` to an unused, higher number and rebuild. Codes up to 360011 were used by earlier releases, so this watch release uses 360012. `versionName` is the displayed label; the watch is 2.1.2 with the phone at 2.3.3. Renaming an APK or AAB does not change its embedded version. See [Android app versioning](https://developer.android.com/studio/publish/versioning).

```powershell
.\scripts\release-build.ps1 :watchcommon:test :wear:testDebugUnitTest :wear:lintRelease :wear:assembleRelease :wear:bundleRelease
```

Watch outputs are `wear/build/outputs/apk/release/wear-release.apk`, `wear/build/outputs/bundle/release/wear-release.aab`, and `wear/build/outputs/mapping/release/mapping.txt`. Verify their versions and signatures, and confirm the signer matches the phone release. Watch setup and device testing are described in the [companion guide](WATCH-COMPANION.md).

The watch keeps Fragment 1.8.2 to override the old dependency brought in by Play Services Wearable. Check the resolved release dependency before building future updates:

```powershell
.\gradlew.bat :wear:dependencyInsight --dependency androidx.fragment:fragment --configuration releaseRuntimeClasspath
```

The dependency report should select `androidx.fragment:fragment:1.8.2`. The AAB's `BUNDLE-METADATA/com.android.tools.build.libraries/dependencies.pb` was also checked for this release and identifies 1.8.2.

Signed outputs:

- APK: `app/build/outputs/apk/release/app-release.apk`
- AAB: `app/build/outputs/bundle/release/app-release.aab`
- R8 mapping: `app/build/outputs/mapping/release/mapping.txt`

Verify the APK with Build Tools `apksigner verify --verbose --print-certs` and `zipalign -c -P 16 -v 4`. Compare its signer certificate with the previous release APK. Verify the AAB signature with JDK `jarsigner -verify`, and check both archives with `python scripts/check-native-alignment.py <archive>` for native 16 KB alignment.

Run `:app:connectedDebugAndroidTest` with a test device connected. Check autofill in Chrome, Brave, and native apps, plus Android and Windows pairing on physical devices before publishing.

## Keep release files

Copy the verified APK to `downloads/nuvori-v<version>-phone.apk`. Keep the AAB and the matching `mapping.txt` (as `nuvori-v<version>-phone-mapping.zip`) outside the repository, for example next to the signing key, because the repository is public and both undo R8's obfuscation (security review L-13). The mapping decodes crash reports after build outputs are cleaned; Play Console also gets it with the AAB.

Keep the watch APK as `downloads/nuvori-v2.1.2-watch.apk`, with its AAB and mapping in the same private place. Each mapping archive must match its own APK and AAB.

Only the current phone release is kept in `downloads/`; earlier packages stay in Git history. Keep the per-release checksum file `downloads/SHA256SUMS-<version>.txt` with them.

Refresh `downloads/SHA256SUMS.txt` to list only release files actually present:

```powershell
Get-ChildItem downloads -File | Where-Object { $_.Extension -eq '.apk' } | Sort-Object Name | ForEach-Object {
    $hash = (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash  $($_.Name)"
} | Set-Content downloads/SHA256SUMS.txt -Encoding ascii
```

Update the README download links and release notes with the checks that actually ran. Only `downloads/` APKs are allowed by `.gitignore`; AABs, mapping files, build intermediates and signing files stay ignored.

Install the APK directly on Android 10 or newer. Upload the AAB through Google Play Console for store distribution. The AAB also embeds its R8 mapping. Building these files does not publish a Play release.

## Upload to Google Play from the command line

The build uses [Gradle Play Publisher](https://github.com/Triple-T/gradle-play-publisher) 4.x. It is turned on only for the `play` build, so the website APK and debug builds can never upload.

### One-time setup

1. In the [Google Cloud console](https://console.cloud.google.com/), create a project (or pick one) and enable the **Google Play Android Developer API**.
2. In **IAM & Admin > Service accounts**, create a service account with no roles. Open it, choose **Keys > Add key > Create new key > JSON**, and download the key.
3. Save the key as `~/.private-vault-signing/play-service-account.json`, next to the signing key. Never put it in the repository. `NUVORI_PLAY_CREDENTIALS` can name another path.
4. In [Play Console](https://play.google.com/console), open **Users and permissions > Invite new users**. Enter the service account's email. Under **App permissions**, add Nuvori with **Release to production, exclude devices, and use Play App Signing** and **Release apps to testing tracks**. Send the invitation; a service account needs no acceptance.
5. Check: `node scripts/play-status.mjs` prints each track's releases. Permissions can take up to a day to start working.

### Upload

Build and verify the bundle first (see above), then upload that exact file:

```powershell
.\gradlew.bat :app:publishPlayBundle --artifact-dir app\build\outputs\bundle\play
```

- Production is the default track. `--track internal` sends a test release; `--release-status draft` uploads without rolling out.
- Release notes come from `app/src/play/play/release-notes/en-US/default.txt` (500 characters at most). Without the file, Play reuses the previous notes.
- Play refuses a version code it has seen before, so bump `versionCode` for every upload.
- The upload does not change the store listing.

## Store description: Wi-Fi sync

The Google Play build has no Auto sync, so its description must not mention Auto sync, its notification or its Quick Settings tile. Use this text instead. Nothing sends it to Google Play: paste it by hand in Play Console, in the main store listing's full description.

```text
Wi-Fi sync
Pair a device by scanning its QR code. Nuvori then checks your devices over your Wi-Fi when you open the app, save a change or tap Sync now. It also checks in the background, on Wi-Fi networks where your devices have synced before. A Windows PC joins in while Nuvori is unlocked on it, or also while it is locked if you turn that on.
```
