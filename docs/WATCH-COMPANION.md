# Wear OS companion

The phone and watch apps share the package name `com.application.private_vault` and the release signing certificate. The watch app is in testing. The current version is in `wear/build.gradle.kts`; an older one, 2.1.3, is available as a signed [APK](../downloads/nuvori-v2.1.3-watch.apk?raw=true) with [checksums](../downloads/SHA256SUMS.txt). The AAB and R8 mapping are kept with the private release files.

Build the watch separately:

```powershell
.\gradlew.bat :watchcommon:test :wear:testDebugUnitTest :wear:lintRelease :wear:assembleRelease :wear:bundleRelease
```

## Installing matching builds

Install both apps from Google Play when testing a Play Store release. Play App Signing can use a different certificate from the local APK signing key. A manually installed phone APK can see the connected watch but cannot exchange Data Layer messages with a watch app signed with a different certificate. Repeated retries and removing the watch screen lock will not fix a signing mismatch.

For local testing, install phone and watch APKs built with the same signing key. Keep the debug package suffix consistent too. The upload certificate on an AAB is not necessarily the certificate Google Play uses for the installed app.

This mixed-install failure was reproduced by the user and resolved by installing the phone app from Google Play too. The existing Data Layer transport worked once both installations matched.

This watch build sets the setup message color explicitly for the dark screen, checks for queued snapshots when the app opens, and acknowledges snapshots after saving them. The phone distinguishes a missing watch screen lock from an unanswered request and reports whether initial delivery was confirmed or queued.

Upload the phone AAB from the private release files to the mobile track. In the same Play Console app, add Wear OS under **Test and release > Advanced settings > Form factors**, provide a watch screenshot, and upload the watch AAB to a Wear OS test track. Keep version codes unique across both modules. The watch app is marked non-standalone because it needs the phone for setup, then generates codes offline. Test on a paired watch before publishing.

On the phone, unlock Nuvori and open **Settings > Watch codes > Connect watch and sync codes**. The watch needs a screen lock and Nuvori installed. Nuvori sends an encrypted full snapshot of authenticator accounts through the Wear OS Data Layer. Later edits and deletions replace that snapshot when the devices connect; no periodic polling is needed. A disconnected watch keeps its last list. The Data Layer may use Google's encrypted relay when Bluetooth is unavailable.

## On the watch

While it starts, the watch shows Nuvori's icon in a 48 dp circle on black, which Google Play requires (rule WO-V15). `wear/src/main/res/values/styles.xml` has it. If the launcher icon changes, the picture in `splash_screen.xml` has to change with it.

The watch has one list. Favorites and the most used codes stand first, then the others A to Z. A list of more than eight codes also has the codes opened last at the top, a letter above each group and **Find**, which jumps to a letter. A quick turn of the crown shows the letter passing by.

A tap opens a code as wide as the screen allows, with the time left around the edge and the next code in the last ten seconds. A tap anywhere on it copies it; just before a change it copies the next one and says so. The screen stays on while a code is read and typed, then the watch's own timeout applies.

The **Tile** shows the first two names of that list with their logos. It never shows a code, a setup key or an account. Drawn while the watch is locked it shows no names either, but the watch may keep showing a picture from before the lock. The **watch face shortcut** is a lock that opens the list. It never changes and never runs in the background.

Without a pairing, **Open on phone** opens **Settings > Watch codes** on the phone. It uses `nuvori://watch` (`nuvori://open` only brings Nuvori to the front). Any app or website can open these links, so `WatchLinkActivity` takes nothing from them, forgets the request after 5 minutes, and a locked vault still asks for its password.

## Staying in sync

The phone sends the codes after each change that the watch would show, and once after each unlock. Closing Nuvori right after a change doesn't stop a send that has started. Nothing polls.

Beside the encrypted snapshot there are two small plain items. Neither holds a name, a code or a key, and older versions ignore both paths:

| Path | From | Content |
| --- | --- | --- |
| `/nuvori/watch-status/v1` | phone | `made`: when the last copy was made. `of`: the start of its SHA-256. `waiting`: changes wait on the locked phone. |
| `/nuvori/watch-ack/v1` | watch | `has`: the copy it holds, empty for none. `at`: when that arrived. `lock`: whether it has a screen lock. |

So the watch can say that it's up to date, that Nuvori has to be unlocked on the phone, or how old its codes are. **Settings > Watch codes** on the phone says whether the watch confirmed the last copy, and what to do when it lost its codes because its screen lock was removed. With an older app on either side, both fall back to the times they showed before.

Changes from other devices reach a locked phone encrypted, and the queue shows only which item changed. The phone keeps short hashes of the ids of items that are not codes (`noBackupFilesDir/watch-other-items`), so a changed login or note doesn't tell the watch that codes are waiting. A new item can be either, so that counts.

Each **Connect watch and sync codes** or **Sync codes now** sends the watch a new random 32-byte key in the existing pairing message, so released watch builds keep working. The phone keeps that key in a no-backup app file, encrypted with AES-GCM under a key derived from the vault key and bound to the vault id. It is readable only while the vault is unlocked and never enters backups or device transfer. Watches paired before this change keep receiving updates with the old key derived from the vault key until the next **Sync codes now** replaces it.

**Remove codes from watch** sends an empty snapshot with the current key, then deletes that key on the phone. Later edits send nothing to the watch until it is connected again with a new key. A disconnected watch retains its current codes until it reconnects. If a watch is lost, also revoke the affected TOTP setup keys with each account provider; remote removal cannot reach a disconnected watch, and anyone who unlocks it can read the codes it already holds.

Joining or leaving a sync group, being removed from one, and restoring a backup give the vault a new id and turn watch codes off. The next refresh or unlock then erases the watch the same way: it sends an empty snapshot with the old key, under the vault id the watch was paired with, so released watch apps accept it too, and a watch that is out of reach erases its codes when it reconnects. If that fails, the next refresh tries again. **Settings > Watch codes** says so until the watch confirms that its codes are gone; an older watch app doesn't confirm. The phone keeps that id, which says nothing about the vault, beside what it last told the watch. **Connect watch and sync codes** then brings the new group's codes. A Connect that a lock cut short is finished at the next unlock. Codes left by a group change on an older phone version are erased too when the phone still knows the earlier vault id; it doesn't after emptying the phone or restoring a backup, so remove those on the watch. Only the last snapshot waits for a watch, so if you connect a different watch before the first one was in reach again, the first one keeps its old codes: erase them there, or uninstall Nuvori on it.

The watch's Keystore wrapping key does not require an unlocked watch. The watch often receives snapshots while locked or off the wrist, and an empty snapshot must still erase codes on a locked watch.

## Appearance

The watch follows the vault's accent, and the tones of its background on the rows. The phone sends only the two ids (not secret, not encrypted) while watch sync is on. The screen itself stays black, and an older watch build ignores what it doesn't know.

## Build verification (watch 2.1.2, October 5, 2026)

Watch code 360012 keeps the Fragment fix from code 360010. The watch explicitly uses `androidx.fragment:fragment:1.8.2` to upgrade the transitive 1.1.0 dependency from Play Services Wearable. The current AAB dependency metadata confirms 1.8.2.

The October 5, 2026 build passed release lint with zero errors and 20 warnings. All eight shared watch tests passed, including code grouping, countdowns, urgency, recent accounts, sync age, and clock rollback. The watch module has no JVM unit tests. APK and AAB signatures match the phone download, all 84 AAB payload entries verified as signed, and APK ZIP alignment passed. No native libraries are included. The mapping archive matches the mapping embedded in the AAB. Old packages and module build outputs were removed after the verified 2.1.1 downloads were saved.

No device was connected, so watch instrumentation tests and paired-device setup remain pending. Run `:wear:connectedDebugAndroidTest` on a test watch, then check initial code delivery, offline code generation, and removal after reconnecting before publishing.
