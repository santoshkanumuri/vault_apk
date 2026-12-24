# Google Play listing

These are the texts and answers for the store page. Nothing sends them to Google Play: an upload keeps the listing, so paste them by hand. Change them here first, then in Play Console.

They describe the Google Play build, which has no Auto sync. Leave Auto sync, its notification and its Quick Settings tile out of them.

## Main store listing

In Play Console, open Nuvori, then the main store listing (under **Grow users > Store presence**; menu names can change).

**App name**: `Nuvori`

**Short description** (80 characters at most):

```text
Offline, encrypted vault for passwords, cards, 2FA codes and passkeys.
```

**Full description** (4000 characters at most):

```text
Nuvori keeps your passwords, cards, authenticator codes, passkeys, notes and photos in one encrypted vault on your phone. It works offline. There is no Nuvori account and no Nuvori server: your vault stays on your devices, protected by a master password that only you know.

EVERYTHING IN ONE VAULT
• Logins, credit and debit cards, other cards such as library and membership cards, PINs, authenticator (2FA) codes, passkeys (Android 14 and newer), security questions, notes, photos, and your address and contact details.
• Folders and groups keep a bank's cards, logins, codes and notes together.
• Search everything: one search over the whole vault, including settings and help.
• Password and passphrase generator, the last 10 passwords of each login, and Recently deleted for 30 days.
• Password health finds weak, reused and old passwords.

AUTOFILL THAT SAVES WHAT YOU USE
• Fills logins, cards, addresses and authenticator codes in apps and in Chrome, Firefox, Edge, Brave, Samsung Internet and other verified browsers.
• Offers to save a new sign-up and to update a changed password.
• After you sign in, the code screen offers the authenticator code linked to that login first.
• An orange flame marks the logins you use most, in keyboard suggestions and in the app.
• Sign-in reminders show which Google, GitHub, Microsoft or Apple account you used on a site in your PC's browser. They need Nuvori for Windows and its browser extension, and sync.
• Quick copy tile in Quick Settings, and suggestions on supported keyboards.

SYNC AND BACKUP, ON YOUR TERMS
• Sync up to six phones and two Windows PCs directly over your Wi-Fi, end-to-end encrypted. Your PC needs Nuvori for Windows from the Microsoft Store.
• Optional sync and scheduled backups through your own Google Drive. Google stores only encrypted files.
• Encrypted .pvault backups to move to a new phone.
• Import from Chrome, Firefox, Safari, 1Password, LastPass, Dashlane and Bitwarden, and codes from Google Authenticator and OneAuth.

WI-FI SYNC
Pair a device by scanning its QR code. Nuvori then checks your devices over your Wi-Fi when you open the app, save a change or tap Sync now. It also checks in the background, on Wi-Fi networks where your devices have synced before. A Windows PC joins in while Nuvori is unlocked on it, or also while it is locked if you turn that on.

PRIVATE BY DEFAULT
• The vault is an encrypted database (SQLCipher). Argon2id protects its key, and Nuvori never stores your master password.
• Unlock with fingerprint or face. Nuvori locks when the screen turns off and blocks screenshots.
• No ads and no Nuvori account.
• Light mode, pure black dark mode and 16 accent colors.

GOOD TO KNOW
• Nobody can reset a forgotten master password for you, the developer included. Keep it safe, make a Recovery Kit, and keep a recent encrypted backup.
• Nuvori is a personal project and has not had an independent security audit.

Help, FAQ and privacy policy: https://nuvori.santoshkanumuri.com/
```

**Website**: `https://nuvori.santoshkanumuri.com/`

## App content

**Privacy policy**: `https://nuvori.santoshkanumuri.com/privacy/`

**Data safety**: no data collected, no data shared. Google's [Data safety rules](https://support.google.com/googleplay/android-developer/answer/10787469) leave out data that stays on the device, data that only the sender and the recipient can read because it is end-to-end encrypted, and files the user sends somewhere themselves. Nuvori sends nothing to the developer. Look at these answers again before a release that contacts a new server.

**Target audience and content**: 13 and older. The [privacy policy](https://nuvori.santoshkanumuri.com/privacy/) says that Nuvori is not directed at children under 13. On December 24, 2026 the live page showed the badge "Committed to follow the Play Families Policy". It is an opt-in for apps that have children as a target audience. In **Target audience and content**, choose only the groups from 13 up, and leave the opt-in for the Families badge off.

**Foreground service permissions**: none in this build. See [Release builds and downloads](PUBLISHING.md).
