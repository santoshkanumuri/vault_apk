<p align="center">
  <img src="docs/assets/nuvori-logo-transparent.png" alt="Nuvori logo" width="120">
</p>

<h1 align="center">Nuvori</h1>

<p align="center"><b>Yours, by design.</b><br>
A private vault for passwords, cards, authenticator codes, passkeys, notes and photos.<br>
No Nuvori account, no server, no ads.</p>

<p align="center">
  <a href="https://nuvori.santoshkanumuri.com/"><img src="https://img.shields.io/badge/Website-nuvori.santoshkanumuri.com-2E7034" alt="Website"></a>
  <a href="https://play.google.com/store/apps/details?id=com.application.private_vault"><img src="https://img.shields.io/badge/Google_Play-Android-34A853?logo=googleplay&logoColor=white" alt="Get it on Google Play"></a>
  <a href="https://apps.microsoft.com/detail/9MWN4TC0RWQK"><img src="https://img.shields.io/badge/Microsoft_Store-Windows-0078D4" alt="Get it from the Microsoft Store"></a>
  <a href="https://chromewebstore.google.com/detail/lpohaakdindhljdhpofnfmggbfllgdil"><img src="https://img.shields.io/badge/Chrome_Web_Store-Extension-4285F4?logo=googlechrome&logoColor=white" alt="Chrome Web Store"></a>
  <a href="https://addons.mozilla.org/en-US/firefox/addon/nuvori-password-fill/"><img src="https://img.shields.io/badge/Firefox_Add--ons-Extension-FF7139?logo=firefoxbrowser&logoColor=white" alt="Firefox Add-ons"></a>
</p>

This repository is the **Android app**. The Windows app and the browser extension live in [vault_apk_windows](https://github.com/santoshkanumuri/vault_apk_windows).

## Screenshots

<p align="center">
  <img src="docs/assets/screenshots/02-nuvori-home-dark.png" alt="Home dashboard, dark mode" width="23%">
  <img src="docs/assets/screenshots/03-nuvori-passwords-light.png" alt="Password folders, light mode" width="23%">
  <img src="docs/assets/screenshots/04-nuvori-cards-dark.png" alt="Card wallet, dark mode" width="23%">
  <img src="docs/assets/screenshots/05-nuvori-authenticator-dark.png" alt="Authenticator codes, dark mode" width="23%">
</p>
<p align="center">
  <img src="docs/assets/screenshots/01-nuvori-onboarding-dark.png" alt="First-run guide, dark mode" width="23%">
  <img src="docs/assets/screenshots/06-nuvori-notes-light.png" alt="Notes, light mode" width="23%">
  <img src="docs/assets/screenshots/07-nuvori-more-light.png" alt="More and settings, light mode" width="23%">
</p>

**Also on Windows and in your browser:**

<p align="center">
  <img src="https://raw.githubusercontent.com/santoshkanumuri/vault_apk_windows/main/store-assets/microsoft-store/screenshot-8-home-dark.png" alt="Nuvori for Windows home screen" width="56%">
  <img src="https://raw.githubusercontent.com/santoshkanumuri/vault_apk_windows/main/store-assets/chrome-web-store/screenshot-1-fill.png" alt="Nuvori browser extension" width="40%">
</p>

All screenshots show demo data only.

## Get Nuvori

| Platform | Get it |
|---|---|
| Android 10 or newer | [Google Play](https://play.google.com/store/apps/details?id=com.application.private_vault) (latest) · [older APK, 2.3.6](downloads/) ([checksums](downloads/SHA256SUMS.txt)) |
| Wear OS | In testing. [Older watch APK, 2.1.3](downloads/nuvori-v2.1.3-watch.apk?raw=true) · [setup guide](docs/WATCH-COMPANION.md) |
| Windows 10 and 11 | [Microsoft Store](https://apps.microsoft.com/detail/9MWN4TC0RWQK) (latest) · [older installer on GitHub](https://github.com/santoshkanumuri/vault_apk_windows/releases/latest) |
| Chrome, Edge, Brave and other Chromium browsers | [Chrome Web Store](https://chromewebstore.google.com/detail/lpohaakdindhljdhpofnfmggbfllgdil) (needs Nuvori for Windows) |
| Firefox | [Firefox Add-ons](https://addons.mozilla.org/en-US/firefox/addon/nuvori-password-fill/) (needs Nuvori for Windows) |

Help and guides: [website](https://nuvori.santoshkanumuri.com/) · [FAQ](https://nuvori.santoshkanumuri.com/faq/) · [privacy policy](https://nuvori.santoshkanumuri.com/privacy/)

## Features

**Everything in one vault**
- Passwords, credit and debit cards, authenticator codes (TOTP), passkeys (Android 14+), security questions, notes, photos, PINs, other cards such as library cards, and your contact and address details.
- Groups and folders keep a bank's cards, logins, codes and notes together.
- Password and passphrase generator. Last 10 passwords per login, and Recently deleted for 30 days.

**Autofill that saves what you use**
- Fills logins, cards, addresses and authenticator codes in apps and in Chrome, Firefox, Edge, Brave, Samsung Internet and other verified browsers.
- Offers to save new sign-ups, update a changed password, and stays quiet when a login is already saved.
- After a sign-in, the next code screen offers that login's authenticator code.
- Sign-in reminders show which "Continue with Google", GitHub, Microsoft or Apple account you used on a site in your PC's browser, as the provider's logo. They come from Nuvori for Windows and its extension, through sync.
- Quick copy tile, and keyboard suggestions on supported keyboards.
- Home screen widget with the buttons you pick: New note, Search, Quick copy, Add and Lock. It shows nothing from your vault.

**Sync and backup, on your terms**
- Sync up to six phones and two Windows PCs over your Wi-Fi, end-to-end encrypted. The Google Play build checks in the background about every 15 minutes; it has no Auto sync, which only the older APK here has.
- Optional sync and scheduled backups through your own Google Drive. Google stores only encrypted files.
- Encrypted `.pvault` backups to move to a new phone.
- Import from Chrome, Firefox, Safari, 1Password, LastPass, Dashlane and Bitwarden, and authenticator codes from Google Authenticator and OneAuth.

**Private by default**
- SQLCipher database, with Argon2id protecting the vault key. Nuvori never stores your master password.
- Fingerprint unlock, auto-lock when the screen turns off, and blocked screenshots.
- Light mode, pure black dark mode, 16 accent colors.

## Security notes

Nobody can reset a forgotten master password for you: keep it safe, make a Recovery Kit, and keep a recent encrypted backup. Nuvori is a personal project and has not had an independent audit. It cannot protect data on a compromised phone. Details: [how the vault is protected](https://nuvori.santoshkanumuri.com/faq/).

## Build from source

Install **JDK 17**, **Android SDK 36** and **Build Tools 36.0.0** (or open the project in Android Studio). Set `sdk.dir` in `local.properties`, then:

```sh
./gradlew testDebugUnitTest assembleDebug      # Windows: .\gradlew.bat testDebugUnitTest assembleDebug
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk` and installs beside the release app. With an emulator or phone connected, run `connectedDebugAndroidTest`.

More: [release builds](docs/PUBLISHING.md) · [third-party notices](THIRD_PARTY_NOTICES.md)
