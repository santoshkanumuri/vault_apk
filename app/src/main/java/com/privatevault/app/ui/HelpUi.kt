package com.privatevault.app

import androidx.compose.ui.res.stringResource
import com.privatevault.app.controls.TextButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

/** [questionId] and [answerId], when set, are string resources that replace [question] and [answer]. */
private data class HelpAnswer(val question: String, val answer: String,
    val destination: String? = null, val action: String? = null, val section: String? = null,
    val questionId: Int = 0, val answerId: Int = 0)

/** Questions about Auto sync, which the Google Play build doesn't have (LanSyncService.autoSyncAvailable). */
private val autoSyncQuestions = setOf("How do I pause automatic sync?", "Why is the sync notification visible?")

private val helpAnswers get() = allHelpAnswers.filter {
    com.privatevault.app.sync.LanSyncService.autoSyncAvailable || it.question !in autoSyncQuestions }

private val allHelpAnswers = listOf(
    HelpAnswer("I lost or reset my phone",
        "Only changes that reached another of your devices, or a backup, can come back. A paired device usually has newer changes than a backup. Treat a reset phone as a new phone.\n\n" +
            "If the lost phone wasn't the managing device:\n" +
            "1. On the managing device, open Devices & sync, tap Remove [phone] on its card, then confirm.\n" +
            "2. Pair the new phone from the managing device, as in How do I pair a new phone or tablet?\n\n" +
            "If it was the managing device and you still have a phone or tablet:\n" +
            "1. On that phone or tablet, open Devices & sync, tap Mark [phone] as lost, then confirm.\n" +
            "2. Tap Make this the managing device, then Start new group. It keeps its items, their locks and your lock code. Pair your other devices again before you change the master password.\n" +
            "3. To bring in another phone or tablet, first tap Mark [phone] as lost on it. Then open Add a device and tap Create QR on the new managing device, and within 2 minutes tap Scan QR on the other one.\n" +
            "4. To bring in a Windows PC, first choose Mark as lost next to Lost [phone]? in its Devices & sync. Then pair it as in How do I sync with a Windows PC?\n" +
            "5. To add a new phone, choose Join an existing vault when you set it up and use the same master password. Then open Add a device on the new managing device, tap Create QR and scan it.\n" +
            "Each device keeps its items, with no duplicates. Items that differ are kept as conflicts for you to review.\n\n" +
            "If a phone with a Recovery Kit asks you to set the new password on the lost phone first, tap I no longer have [phone] there. It then manages a new group, and you set a new master password.\n\n" +
            "If you find the lost phone again, open Devices & sync on it and tap Start a separate group on this device instead. Then open Add a device there and scan the QR of the device that manages now. Its items are matched with the ones already there, with no duplicates.\n\n" +
            "If only a Windows PC is left:\n" +
            "1. On the new phone, choose New vault and use the same master password as before.\n" +
            "2. On the PC, open Devices & sync and choose Mark as lost next to Lost [phone]?\n" +
            "3. On the new phone, open Devices & sync > Add a device and tap Create QR.\n" +
            "4. Within 2 minutes, on the PC choose Scan phone's QR, scan the code and enter the phone's master password. Confirm the matching code on both.\n" +
            "The PC keeps its items, and they sync to the new phone.\n\n" +
            "If you have no other device:\n" +
            "1. On the new phone, choose Restore a backup when you set it up, and create a master password. Your old one is simplest.\n" +
            "2. Tap Find backups in Google Drive and sign in with the old phone's Google account. For a .pvault file, tap Restore encrypted backup instead.\n" +
            "3. Choose a backup, enter the master password the old phone had when it was made, and tap Check backup. If you forgot that password but made a Recovery Kit before the backup, turn on Use Recovery Kit instead and type the key. Review it, then tap Replace vault.\n" +
            "4. When Nuvori locks, unlock with the new phone's master password, not the backup's. Then turn on Google Drive backup.\n" +
            "Changes made after that backup are lost. With no other device and no backup, Nuvori can't recover the vault.",
        "Android devices", "Open Devices & sync", "Lost or new phone"),
    HelpAnswer("Move to a new phone",
        "Keep the old phone until the new one has everything. Replace this phone in Devices & sync on the managing device lists these steps and shows which are done.\n" +
            "1. On the new phone, choose Join an existing vault when you set it up, and use the old phone's master password.\n" +
            "2. Put both phones on the same Wi-Fi. On the managing device, open Devices & sync > Add a device and tap Create QR. Within 2 minutes, tap Scan QR on the new phone and confirm the matching code on both. If you chose a different password, tap Change this empty vault's password at the password step.\n" +
            "3. If the old phone is the managing device, tap Offer to [new phone] under Managing role on it. Let both sync, tap Accept managing role on the new phone, then tap Complete transfer on the old phone.\n" +
            "4. On the new phone, turn on Google Drive backup in Backup & restore. Set up autofill, Google Drive sync and your watch again if you use them.\n" +
            "5. On the old phone, open Devices & sync and tap Leave the group. Choose Leave and empty this device, then Leave and empty. If it asks you to sync first, tap Sync now and try again.\n" +
            "Emptied items stay in the old phone's Recently deleted for 30 days, so uninstall Nuvori or reset that phone before you give it away. " +
            "If the old phone is your only device, you can instead turn on Google Drive backup there, tap Back up now, then choose Restore a backup on the new phone.",
        "Android devices", "Open Devices & sync"),
    HelpAnswer("Google Drive sync and backup",
        "Nuvori can use your Google Drive in two separate ways. Both store only encrypted files, in a hidden Nuvori folder.\n\n" +
            "Google Drive sync, in Devices & sync, carries changes between your paired devices when they aren't on the same Wi-Fi. Use the same Google account on each device. It isn't a backup: it can't bring the vault back if every device is gone.\n\n" +
            "Google Drive backup, in Backup & restore, saves the whole vault on a schedule while Nuvori is unlocked, with or without paired devices. If a backup comes due while Nuvori is locked, it runs at the next unlock. A new phone restores from it.\n" +
            "1. Open Backup & restore and choose how often under Back up every.\n" +
            "2. Tap Turn on Google Drive backup and sign in to Google.\n" +
            "3. Enter your master password and tap Turn on.\n" +
            "Check Last backup on that card now and then. Tap Check a backup there after a password change and every few months: it opens your newest backup with the password you enter, without changing your vault. A backup opens with the master password the device had when the backup was made, so keep that password safe. Nuvori keeps each device's newest backup and the one before it. To restore, choose Restore a backup when you set up a new phone.",
        SettingsPages.BACKUP, "Open Backup & restore"),
    HelpAnswer("How do I pair a new phone or tablet?",
        "Set up an empty vault on the new device with the same master password. Connect both devices to the same Wi-Fi. On the managing device, open Devices & sync > Add a device and tap Create QR. On the new device, tap Scan QR, then confirm the matching code on both. The new device receives a vault copy after confirmation.",
        "Android devices", "Open Devices & sync", "Pairing and syncing"),
    HelpAnswer("How do I sync with a Windows PC?",
        "A Windows PC syncs edits both ways with your phones and tablets, over Wi-Fi or through Google Drive. Up to 2 PCs can join. Only a phone or tablet can manage the group, so you add and remove devices there.\n" +
            "1. On the PC, create and unlock a vault, then open Devices & sync.\n" +
            "2. On the managing device, open Devices & sync > Add a device, tap Create QR and enter your master password.\n" +
            "3. Within 2 minutes, on the PC choose Scan phone's QR. Scan the code or paste the setup link, then enter the phone's master password.\n" +
            "4. Confirm the matching code on both devices.\n" +
            "If the phone can't reach the PC, choose Show QR to phone on the PC instead. Then on the managing device, open Add a device, tap Scan a Windows QR and scan it. The PC keeps the items it already had, and items your phone already has aren't added twice. Afterward the PC unlocks with the phone's master password. To sync while apart, connect Google Drive on each device with the same Google account.",
        "Android devices", "Open Devices & sync"),
    HelpAnswer("Which device creates the pairing QR?",
        "The managing device creates the QR. The new, empty device scans it. A paired device that isn't the managing device can still sync edits, but cannot invite another device.",
        "Android devices", "Open Devices & sync"),
    HelpAnswer("Do paired devices need the same master password?",
        "Yes. If the new empty vault uses a different password, scan the QR and choose Change this empty vault's password. Enter its current password and the password used on the managing device. A populated vault cannot join this way.",
        "Android devices", "Open Devices & sync"),
    HelpAnswer("Does pairing mean both devices are up to date?",
        "Pairing gives the new device an initial encrypted copy. Later edits may still be waiting. Check each device's status and tap Sync now while both are on the same Wi-Fi.",
        "Android devices", "Check device status"),
    HelpAnswer("Can paired devices sync on a different Wi-Fi later?",
        "Yes. Pairing stays with the devices. If both join another Wi-Fi that allows devices to reach each other, they can discover and sync again without pairing.",
        "Android devices", "Check device status"),
    HelpAnswer("Does the managing device need to be online for normal sync?",
        "No. Every device can keep editing locally while the managing device is offline. Devices can exchange changes on the same Wi-Fi or through Google Drive. The managing role controls invitations, removing devices and the lock code.",
        "Android devices", "Open Devices & sync", "Managing devices"),
    HelpAnswer("How do I transfer management to another device?",
        "Keep both devices syncing and finish any waiting changes. On the current managing device, open Devices & sync and tap Offer to and the other device's name, under Managing role. On the other device, tap Accept managing role. Sync both again, then tap Complete transfer on the old managing device. It can still edit and sync afterward. Only an Android phone or tablet can manage the group.",
        "Android devices", "Open Devices & sync"),
    HelpAnswer("Can this device leave sync without losing its vault?",
        "Yes. In Devices & sync, tap Leave the group and keep this device's items. This device keeps its items and photos and starts a separate sync group. Finish waiting changes first. The managing device removes it from the old group when it gets the request, over Wi-Fi or Google Drive. The managing device itself must transfer the managing role first, or tap Start a separate group on this device instead; the other devices then can't add or remove members until one of them marks it as lost and starts a new group.",
        "Android devices", "Open Devices & sync"),
    HelpAnswer("Can I remove a lost or old paired device?",
        "Yes, from the managing device, in a group of any size. The device doesn't need to be online or approve.\n" +
            "1. On the managing device, open Devices & sync.\n" +
            "2. Tap Remove [device] on its card, then confirm.\n" +
            "Your other devices learn about it the next time they sync, over Wi-Fi or Google Drive, and stop taking its new changes. Nuvori also changes the sync keys, so the removed device can't read what you add later. If the dialog says a device needs an update first, update and sync that device before you remove, or the removed device could still read new changes. Removal can't erase what's already on the removed device. If it used Google Drive sync, also remove Nuvori's access in your Google account. That can sign out your other devices too, which stops their Drive sync and backup: tap Sign in again on each device you keep. " +
            "Finish or cancel a managing-role transfer first. To replace a lost managing device, see I lost or reset my phone.",
        "Android devices", "Open Devices & sync"),
    HelpAnswer("Why does it say Looking for your devices?",
        "Nuvori has no authenticated connection yet. Check that both devices are on the same local Wi-Fi, then open and unlock Nuvori on the other device. Some guest networks block device-to-device traffic.",
        "Android devices", "Open Devices & sync", "Sync status and controls"),
    HelpAnswer("What does Changes waiting mean?",
        "Known changes still need delivery or application. The device cards say which side is waiting. Tap Show connection details for counts from the last contact. An offline device may have edits this device has not seen yet.",
        "Android devices", "Open Devices & sync"),
    HelpAnswer("What does Syncing mean?",
        "The devices authenticated each other and are exchanging encrypted changes. Keep them on Wi-Fi until the exchange finishes.",
        "Android devices", "Open Devices & sync"),
    HelpAnswer("What does Last check complete mean?",
        "The last exchange finished. Check the waiting count and each device card before assuming every change has been applied. A device that was offline may still have unknown edits.",
        "Android devices", "Open Devices & sync"),
    HelpAnswer("Why is a nearby device not shown as paired?",
        "Nearby means Nuvori found a service on Wi-Fi. Its identity is trusted only after authentication with your sync group. An unrelated device cannot join just by being nearby.",
        "Android devices", "Open Devices & sync"),
    HelpAnswer("How do I fix a failed sync check?",
        "Connect both devices to the same Wi-Fi, open Devices & sync on both, and tap Sync now. If discovery still fails, tap Show connection details, then Connection help on the device card. Enter that device's current Wi-Fi IP address.",
        "Android devices", "Open Devices & sync"),
    HelpAnswer("Can I sync while a vault is locked?",
        "Phones and tablets can exchange protected encrypted changes while locked. A Windows PC does so only if you turn on Keep syncing while Nuvori is locked there. The receiving device applies vault changes after you unlock it. The screen distinguishes received changes from applied changes.",
        "Android devices", "Check waiting changes"),
    HelpAnswer("How do I pause automatic sync?",
        "Open Devices & sync and turn off Automatic sync. Sync now still lets you check manually. Turn Automatic sync back on when you want automatic checks again, and use Check every to choose how often. To use Quick Settings, tap Add Auto sync tile there. Tap the tile to pause or resume; hold it to open Devices & sync.",
        "Android devices", "Open Devices & sync"),
    HelpAnswer("Why is the sync notification visible?",
        "Automatic sync keeps a listener running on Wi-Fi so paired devices can connect. Android needs one notification while it runs. Its text does not change, so it never pops up again. On Android 13 and later, tap Hide Auto sync notification in Devices & sync: sync keeps running and Nuvori shows under Active apps in Quick Settings. When you pause sync, no notification stays. The Auto sync tile shows On or Paused. Sync now and opening Nuvori check once without a notification.",
        "Android devices", "Open Devices & sync"),
    HelpAnswer("How do I enable password autofill?",
        "Open Settings > Autofill. If it says Nuvori is not your Autofill service, tap Choose Nuvori autofill and select Nuvori in Android. If you use Chrome or Brave, set the browser to use an external Autofill service too. Nuvori still checks the saved website or app before offering a login.",
        "Autofill and codes", "Open Autofill settings", "Autofill and codes"),
    HelpAnswer("Why is my login missing from Autofill?",
        "Unlock Nuvori and check the login's saved website or authorized app. Browser forms must expose Android autofill fields. A different subdomain or an unverified app will not receive that login.",
        "Autofill and codes", "Open Autofill settings"),
    HelpAnswer("How do I fill and link a login?",
        "Choose Nuvori Autofill from the app's sign-in field. After unlocking, pick a login and confirm the destination. If the login has a linked authenticator, Nuvori offers its code on the next screen that asks for one. To also copy the code when you pick the login, turn on Copy linked code after filling in Settings > Autofill. To link an app or authenticator manually, edit that login and open its Autofill apps or linked code options.",
        "Autofill and codes", "Open Autofill settings"),
    HelpAnswer("How do I add the Quick copy tile?",
        "Open Settings > Quick copy and tap Add Quick copy tile. On older Android versions, open Quick Settings, tap Edit, and drag Quick copy into the tiles. The tile works with any Autofill provider. It has buttons for Passwords, Codes, Cards and Questions. Tap a field to copy it. The other fields of that item stay in your notifications for 2 minutes, so you can paste them one by one without opening the tile again. The notification closes after the last field is copied.",
        SettingsPages.QUICK_COPY, "Open Quick copy"),
    HelpAnswer("", "", SettingsPages.WIDGET, "Open Home screen widget",
        questionId = R.string.widget_help_question, answerId = R.string.widget_help_answer),
    HelpAnswer("How do I search my vault?",
        "Tap the round search button at the bottom right. It finds passwords, cards, codes, notes, folders, passkeys, sign-ins, settings and help. Tap a type above the results to narrow them. On a tablet, Search is the first item in the side rail, and with a keyboard, Ctrl+K or / opens it. Each list's row of filters under its title sorts it and picks a folder. The Quick copy tile has its own search after you unlock it.",
        "Vault", "Open vault", "Vault and items"),
    HelpAnswer("Can I add photos while creating an item?",
        "Yes. In the new item form, tap Add photo or Camera. You can preview and remove photos before saving. Tap the checkmark to attach them to the item. Leaving the form discards its photos. If a photo fails to attach, open the saved item and add it there.",
        "Vault", "Open vault"),
    HelpAnswer("Where are Edit and photo actions on an item?",
        "Open the item. On a phone, tap or pull up the bottom bar to show Edit, Add photo, Camera, and other actions. Pull it down to close. On a tablet, use the item's three-dot menu.",
        "Vault", "Open vault"),
    HelpAnswer("How do I use a passkey?",
        "On Android 14 or newer, enable Nuvori as a password and passkey provider, then choose it when a supported website asks to create or use a passkey. Passkeys are included in encrypted backups.",
        "Passkeys", "Open Passkeys", "Passkeys"),
    HelpAnswer("Why was Nuvori not offered for a passkey?",
        "The app or website may use an unsupported passkey flow, or Nuvori may not be enabled as a provider. Check Passkeys settings. Android 13 and earlier cannot create or use passkeys here.",
        "Passkeys", "Open Passkeys"),
    HelpAnswer("How do fingerprint or face unlock and timing work?",
        "Lock & unlock settings control when the vault locks and when the master password is required again. Fingerprint or face still checks it's you each time, except that Autofill can fill again for 30 seconds in the app or site you just unlocked it for. You can turn that off in Settings > Autofill. Switching apps never extends the inactivity timer. A file or photo picker that Nuvori opens counts as time in the app, for up to 10 minutes. Turning off the screen always locks.",
        SettingsPages.SECURITY, "Open Lock & unlock", "Security and backup"),
    HelpAnswer("How do I unlock Nuvori?",
        "Enter this device's master password on the lock screen. If you turned on fingerprint or face unlock, you can use it until the master password is required again. After a reboot or session expiry, enter the master password again.",
        SettingsPages.SECURITY, "Open Lock & unlock"),
    HelpAnswer("Why is the master password important?",
        "It protects this device's vault key. A forgotten password can't be recovered unless you made a Recovery Kit on this device. Make one in Settings > Security > Recovery Kit. Keep an encrypted backup and its password somewhere safe. Paired devices must use the same master password when they join.",
        SettingsPages.SECURITY, "Open Lock & unlock"),
    HelpAnswer("How do I change my master password?",
        "Open Settings > Lock & unlock and choose Change master password. While devices share a vault, they all use one master password: change it on the managing device, and your other devices ask for the new one the next time they open and sync. On any other device, Change master password stays off and names the managing device. To give only this device its own password, first open Devices & sync, tap Leave the group and keep this device's items. It keeps its own copy. If the managing device is lost, first make this one the managing device, as in I lost or reset my phone. A new empty device can change its password during pairing. " +
            "If you forgot it, tap Forgot it? on the lock screen while fingerprint or face unlock still works. Unlock with your fingerprint or face, then set a new password without the old one. While devices share a vault, only the managing device can do this, and your other devices then ask for the new password. Without fingerprint or face unlock, it can't be recovered unless you made a Recovery Kit on this device: tap Forgot it?, then Use your Recovery Kit, and type the key. Make a kit in Settings > Security > Recovery Kit before you need it.",
        SettingsPages.SECURITY, "Open Lock & unlock"),
    HelpAnswer("", "", SettingsPages.RECOVERY_KIT, "Open Recovery Kit",
        questionId = R.string.recovery_kit_help_question, answerId = R.string.recovery_kit_help_answer),
    HelpAnswer("", "", SettingsPages.RECOVERY_KIT, "Open Recovery Kit",
        questionId = R.string.recovery_kit_help_use_question, answerId = R.string.recovery_kit_help_use_answer),
    HelpAnswer("", "", SettingsPages.LOCK_CODE, "Open Lock code",
        questionId = R.string.lock_help_question, answerId = R.string.lock_help_answer),
    HelpAnswer("", "", questionId = R.string.screen_privacy_help_question, answerId = R.string.screen_privacy_help_answer),
    HelpAnswer("How do I restore or import data?",
        "Open Backup & restore for encrypted Nuvori backups, or Import for a browser password export. Review imported items before saving. A backup needs the password used when it was created, or your Recovery Kit if you made one before the backup.",
        SettingsPages.BACKUP, "Open Backup & restore"),
    HelpAnswer("How do I change the theme?",
        "Open Appearance and use the Light mode switch. With it off, Nuvori uses a black background.",
        "Appearance", "Open Appearance", "Appearance and cards"),
    HelpAnswer("", "", SettingsPages.HOME_LAYOUT, "Open Home & bottom bar",
        questionId = R.string.hl_help_question, answerId = R.string.hl_help_answer),
    HelpAnswer("What does NFC card import read?",
        "If your phone has NFC, turn on NFC card import in Settings > Autofill, then tap the NFC icon in a card's label field. It does not make payments or read a card's CVV. You can always enter card details manually.",
        SettingsPages.AUTOFILL, "Open Autofill settings")
)

/** The help answers for Search everything: each one's place in the list, its question and its answer, as shown. */
internal fun helpSearchAnswers(resources: android.content.res.Resources): List<Triple<Int, String, String>> =
    helpAnswers.mapIndexed { index, item ->
        Triple(index, if (item.questionId != 0) resources.getString(item.questionId) else item.question,
            if (item.answerId != 0) resources.getString(item.answerId) else item.answer)
    }

@Composable
internal fun HelpPage(openPage: (String) -> Unit) {
    // An answer chosen in Search everything starts open, and is brought into view below.
    var expanded by rememberSaveable { mutableIntStateOf((SearchReveal.target as? SearchTarget.Help)?.index ?: -1) }
    Text(stringResource(R.string.choose_a_question_for_steps_and_a_shortc),
        style = MaterialTheme.typography.bodyMedium)
    helpAnswers.forEachIndexed { index, item ->
        item.section?.let { Text(it, style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 12.dp).semantics { heading() }) }
        Card(Modifier.fillMaxWidth().then(searchReveal(SearchTarget.Help(index)))) {
            Column {
                Row(Modifier.fillMaxWidth().semantics {
                    stateDescription = if (expanded == index) "Expanded" else "Collapsed"
                }.clickable(role = Role.Button) {
                    expanded = if (expanded == index) -1 else index
                }.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (item.questionId != 0) stringResource(item.questionId) else item.question, style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f))
                    Icon(if (expanded == index) NuvoriIcons.ChevronUp else NuvoriIcons.ChevronDown,
                        contentDescription = null)
                }
                if (expanded == index) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                    Text(if (item.answerId != 0) stringResource(item.answerId) else item.answer, style = MaterialTheme.typography.bodyMedium)
                    if (item.destination != null && item.action != null)
                        TextButton(onClick = { openPage(item.destination) }) { Text(item.action) }
                }
            }
        }
    }
}
