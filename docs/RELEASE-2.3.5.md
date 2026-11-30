# Nuvori 2.3.5

Android version 2.3.5, code 76. The Wear OS companion is unchanged (2.1.3, code 360013). Pairs with Windows 2.3.2 and browser extension 0.8.0.

**Update the phone and every PC together.** The new sync features below turn on only when every device in a sync group announces them. Until then a group keeps the 2.3.4 behaviour.

## Fixes

- **Card autofill fills the shape each form asks for:**
  - An "MM / YY" expiry box gets "08 / 29". Before, it got "08/2029", which payment pages turned into 08 / 20.
  - An "MMYYYY" box gets "082029", and a "Year (YY)" box gets "29".
  - One box for month and year ("Expiration date (month/year)") gets the whole expiry, not only the month.
  - A card number and a "Confirm card number" box both get the whole number. Before, each got 4 digits.
  - "Debit card PIN", "Credit card nickname" and amount fields are no longer taken for the card number.
  - "Valid till", "Valid upto" and "Name as on card" are recognized.
- **Pairing a PC after a device was removed** works again with Windows 2.3.2.
- **A device that never reported** shows "Not checked yet" and no longer counts as waiting.

## Sync without pressing Sync

- **Changes that arrived while the phone was locked apply right after unlock**, in the app and in autofill, before logins are shown.
- **Every saved change asks Google Drive to upload.** A background job runs Google Drive passes soon after a change, 5 minutes after a failed pass, and every 15 minutes while Google Drive is on.
- **After a restart or an app update**, automatic sync starts again. The quick settings tile says "Not running" when Android stopped it.
- **A locked phone passes on everything it stored**, not only its own changes.
- **When Google asks you to sign in again**, the sync headline says so. After 3 failed passes in a row, a notification follows, at most once a day.

## Sync consistency

- **Status:** the headline says "N changes from <device> haven't arrived here yet" until they have. It says "Everything's up to date" only when that is true.
- **Google Drive refills itself** when it lacks a device's older changes. One unreadable Google Drive file no longer blocks a device's changes for everyone.
- **A device that lost ground gets its changes again.**
- **Changes from a newer app version** are kept and applied after an update. They no longer hold up that device's other changes, and the status names the device to update.
- **Edits to different fields merge.** Edits to different fields of the same login on two devices merge on their own. A conflict stays only when the same field changed to two different values, the type changed, or an edit met a delete.
- **Refusals:** a device that refuses what this phone sent says so: "A paired device can't accept changes from this device. Update Nuvori on both devices." The phone stops retrying at once.
- **Photo transfers** confirm their progress as they go.
- **New Wi-Fi port range:** Wi-Fi sync moves to ports 20000-32767. Older devices are still reached on the old port until every device has updated.

## Master password across devices

- **The managing phone can change the master password while devices share the vault.** It allows this only when every other device runs 2.3.5 or Windows 2.3.2; otherwise it names the devices to update.
- **Every other phone and PC** keeps opening with its old password and pauses sync. After each unlock it asks for the new password. Once you type it, it becomes that device's password and sync resumes.
- **Wrong tries at that prompt wait** as at unlock, from 30 seconds up to 15 minutes.
- **The password never leaves a device.** Only a check travels, inside the group's end-to-end encrypted, signed changes. Someone who already holds the group's sync key could try to guess the new password offline, at Argon2id cost, as with a Google Drive backup.

## Other changes

- More on-screen text of the vault and codes screens is in `strings.xml`, ready for translation.
- New permission: `RECEIVE_BOOT_COMPLETED`, so sync can start again after a restart. It's a normal permission and needs no Play Console declaration.

## Checks

- **Unit tests:** 743 pass, including new card autofill cases for the shapes above.
- **Release lint** passed.
- **Instrumented tests on an Android 16 emulator:**
  - every `sync` class: 66 of 66, including the new `DeferredChangeTest`
  - `DeviceSyncUiTest`: 5 of 5
  - `CardPickerUiTest`: 6 of 6
- **Known test problems:** nine instrumented tests fail the same way on 2.3.4's code on this emulator:
  - autofill flow tests
  - three `TabletNavigationTest` checks
  - the passkey origin, key upgrade and migration tests
  - the marketing screenshot and keyboard layout tests

  They are not caused by this release.
- **`.pvault` compatibility:** a `.pvault` file written by Nuvori for Windows 2.3.2 was restored by this app's restore code, with every field, link and photo.

## Downloads

- `downloads/nuvori-v2.3.5-phone.apk`. Checksums: `downloads/SHA256SUMS-2.3.5.txt`.
- The watch APK stays `downloads/nuvori-v2.1.3-watch.apk`.
- The AAB for Google Play and the R8 mapping file are kept outside the repository (security review L-13), next to the signing key.
