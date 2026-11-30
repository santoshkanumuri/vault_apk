# Nuvori 2.3.6

Android version 2.3.6, code 77. The Wear OS companion is unchanged (2.1.3, code 360013). Pairs with Windows 2.3.3 and browser extension 0.8.1.

## Saving logins

- **A browser password page with no account field now offers to save.** This is a page whose account step Nuvori did not see, for example when the site remembered your account. The review screen asks for the account, or offers to update a login of that site. Android shows the save prompt only when the password differs from the one Nuvori filled. A lone numeric PIN still never asks.
- **An e-mail address typed in another case is the same account.** "Alice@Example.com" with the saved password shows "already saved", not a second login. With a new password, it offers to update the saved login. Other usernames keep their case, because some sites tell "Bob" from "bob". Nuvori for Windows uses the same rule.

## Sign-in reminders

- **A logo instead of words.** A remembered "Continue with Google" (or GitHub, Microsoft, Apple and others) shows as the provider's logo with a small green sign-in arrow on its corner, then the account. The words "Last time:" and "Sign-in reminder · fills nothing" are gone.
  - This applies to the Autofill menu, the keyboard chip, the account picker, a login's "Also signs in with" list and the **Sign-ins** page.
  - TalkBack still reads the full sentence, for example "Last time you used Continue with GitHub as octocat on example.com".
- **Microsoft** shows its four squares instead of the letter M.
- **"Most used"** in the keyboard strip is a small flame instead of the words.

## Checks

- **Unit tests:** 744 pass, including the new account-case rule and the reminder text.
- **Instrumented tests on an Android 16 emulator:** `AutofillSaveStateTest` (2 of 2, with the new password-page case), `SignInMarkRenderTest` (3 of 3, with the badged mark), `SettingsUiTest` and `DetailLayoutTest` (18 of 18).
- **Release lint** passed.
