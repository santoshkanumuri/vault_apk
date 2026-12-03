package com.privatevault.app.security

import org.junit.Assert.*
import org.junit.Test

/** Imports keep 2FA codes, folders, favorites, extra websites, custom fields and cards, and count what stays behind. */
class PasswordImportKeepsEverythingTest {
    private val key = "JBSWY3DPEHPK3PXP"

    @Test fun bitwardenJsonKeepsCodesFoldersFavoritesWebsitesFieldsAndCards() {
        val json = """{
          "encrypted": false,
          "folders": [{"id": "f1", "name": "Work"}, {"id": "f2", "name": "Home, garden"}],
          "items": [
            {"type": 1, "name": "Mail", "folderId": "f1", "favorite": true, "notes": "personal",
             "fields": [
               {"name": "PIN", "value": "1234", "type": 1},
               {"name": "Recovery", "value": "ask desk", "type": 0},
               {"name": "Linked", "value": null, "type": 3, "linkedId": 100}
             ],
             "login": {
               "username": "me@example.com", "password": "pw1", "totp": "otpauth://totp/Mail:me@example.com?secret=$key&issuer=Mail",
               "uris": [
                 {"uri": "https://mail.example.com/login", "match": null},
                 {"uri": "https://accounts.example.com/signin", "match": 0},
                 {"uri": "https://mail.example.com/other", "match": null},
                 {"uri": "http://legacy.example.com", "match": null},
                 {"uri": "androidapp://com.example.mail", "match": null},
                 {"uri": "^https://.*\\.example\\.com", "match": 4},
                 {"uri": "https://never.example.com", "match": 5}
               ],
               "fido2Credentials": [{"credentialId": "x"}]
             }},
            {"type": 1, "name": "Bare key", "folderId": "f2", "login": {"username": "", "password": "pw2", "totp": "jbsw y3dp ehpk 3pxp", "uris": null}},
            {"type": 1, "name": "Steam", "login": {"username": "gamer", "password": "pw3", "totp": "steam://ABCDEFGHJK"}},
            {"type": 1, "name": "Code only", "login": {"username": "solo", "password": "", "totp": "$key"}},
            {"type": 3, "name": "Travel card", "favorite": true, "folderId": "f1", "card": {
              "cardholderName": "A Person", "brand": "Amex", "number": "3782 822463 10005", "expMonth": "8", "expYear": "2029", "code": "1234"}},
            {"type": 3, "name": "", "card": {"cardholderName": "", "brand": null, "number": "4111-1111-1111-1111", "expMonth": "13", "expYear": "29", "code": "123"}},
            {"type": 3, "name": "Empty card", "card": {"number": null}},
            {"type": 2, "name": "Secure note", "secureNote": {"type": 0}},
            {"type": 4, "name": "Me", "identity": {}},
            {"type": 4, "name": "Also me", "identity": {}},
            {"type": 5, "name": "Server", "sshKey": {}}
          ]
        }"""
        val file = readBrowserPasswords(json.reader())
        assertEquals(3, file.logins.size)
        val mail = file.logins[0]
        assertEquals("https://mail.example.com/login", mail.website)
        // Another page of the login's own website adds nothing: autofill fills there already.
        assertEquals(listOf("https://accounts.example.com"), mail.linkedOrigins)
        assertEquals("Imported: Work", mail.tags)
        assertTrue(mail.favorite)
        assertEquals("Mail", mail.code?.issuer)
        assertEquals("me@example.com", mail.code?.account)
        assertEquals(key, mail.code?.secret)
        assertEquals("personal\n\nWebsite: http://legacy.example.com\nWebsite: androidapp://com.example.mail\n" +
            "Website: ^https://.*\\.example\\.com\nWebsite: https://never.example.com\nPIN: 1234\nRecovery: ask desk", mail.notes)

        val bare = file.logins[1]
        assertEquals("", bare.website)
        assertEquals("Imported: Home garden", bare.tags)
        assertEquals(key, bare.code?.secret)
        assertEquals("Bare key", bare.code?.issuer)
        assertEquals("Bare key", bare.code?.account)

        val steam = file.logins[2]
        assertNull(steam.code)
        assertTrue(steam.notes.contains("TOTP: steam://ABCDEFGHJK"))

        assertEquals(1, file.separateCodes.size)
        assertEquals("solo", file.separateCodes.single().account)
        assertEquals(3, file.codeCount)
        assertEquals(listOf(CodeSkipReason.STEAM), file.codesKeptInNotes)
        assertEquals(1, file.hiddenFieldsInNotes)
        assertEquals(2, file.folders)

        assertEquals(2, file.cards.size)
        val amex = file.cards[0]
        assertEquals("Travel card", amex.title)
        assertEquals("A Person", amex.holder)
        assertEquals("378282246310005", amex.number)
        assertEquals("08/29", amex.expiry)
        assertEquals("1234", amex.securityCode)
        assertEquals("American Express", amex.network)
        assertEquals("0005", amex.lastDigits)
        assertEquals("Imported: Work", amex.tags)
        assertTrue(amex.favorite)
        val visa = file.cards[1]
        assertEquals("Visa", visa.network)
        assertEquals("Visa 1111", visa.title)
        assertEquals("", visa.expiry)
        assertEquals("Expiry: 13/29", visa.notes)
        assertEquals(2, file.favorites)
        assertEquals(1, file.linkedWebsites)

        assertEquals(ImportLeftOut(secureNotes = 1, identities = 2, cards = 1, sshKeys = 1, passkeys = 1,
            loginsWithoutPassword = 1), file.leftOut)
        assertFalse(file.logins.toString().contains("pw1"))
        assertFalse(file.cards.toString().contains("4111"))
    }

    @Test fun bitwardenJsonWithOnlyCardsIsReadAndNullFieldsAreFine() {
        val json = """{"encrypted": false, "folders": null, "items": [
            {"type": 3, "name": "Card", "fields": null, "collectionIds": null, "card": {"number": "4111111111111111", "expMonth": 1, "expYear": 2030}}]}"""
        val file = readBrowserPasswords(json.reader())
        assertEquals(0, file.logins.size)
        assertEquals("01/30", file.cards.single().expiry)
    }

    @Test fun bitwardenCsvKeepsTheCodeFolderFavoriteWebsitesAndFields() {
        val csv = "folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp\n" +
            "Work,1,login,Mail,personal,\"PIN: 1234\nDesk: 5\",0,\"https://mail.example.com,https://accounts.example.com,http://old.example.com\",me,pw,$key\n" +
            "Work,,note,Recovery,private note,,0,,,,\n" +
            ",,login,Hotp,,,0,https://bank.example.com,me,pw2,otpauth://hotp/Bank:me?secret=$key&counter=3\n"
        val file = readBrowserPasswords(csv.reader())
        val mail = file.logins.first()
        assertEquals("https://mail.example.com", mail.website)
        assertEquals(listOf("https://accounts.example.com"), mail.linkedOrigins)
        assertEquals("Imported: Work", mail.tags)
        assertTrue(mail.favorite)
        assertEquals("Mail", mail.code?.issuer)
        assertEquals("me", mail.code?.account)
        assertEquals("personal\n\nWebsite: http://old.example.com\nPIN: 1234\nDesk: 5", mail.notes)
        val hotp = file.logins[1]
        assertNull(hotp.code)
        assertEquals("login_totp: otpauth://hotp/Bank:me?secret=$key&counter=3", hotp.notes)
        assertEquals(listOf(CodeSkipReason.HOTP), file.codesKeptInNotes)
        assertEquals(1, file.leftOut.secureNotes)
        assertEquals(1, file.folders)
    }

    @Test fun protonCsvUsesEmailWhenThereIsNoUsernameAndKeepsVaultsAsTags() {
        val csv = "type,name,url,email,username,password,note,totp,createTime,modifyTime,vault\n" +
            "login,Shop,\"https://shop.example.com, https://pay.example.com\",me@example.com,,pw,,otpauth://totp/Shop:me?secret=$key,1,2,Personal\n" +
            "login,Forum,https://forum.example.com,me@example.com,meforum,pw2,,,1,2,Personal\n" +
            "note,Plans,,,,,text,,1,2,Personal\n" +
            "creditCard,Visa,,,,,,,1,2,Personal\n" +
            "identity,Me,,,,,,,1,2,Personal\n" +
            "alias,Alias,,,,,,,1,2,Personal\n"
        val file = readBrowserPasswords(csv.reader())
        val shop = file.logins[0]
        assertEquals("me@example.com", shop.username)
        assertEquals("https://shop.example.com", shop.website)
        assertEquals(listOf("https://pay.example.com"), shop.linkedOrigins)
        assertEquals("Imported: Personal", shop.tags)
        assertEquals("", shop.notes)
        assertEquals("me", shop.code?.account)
        val forum = file.logins[1]
        assertEquals("meforum", forum.username)
        assertEquals("email: me@example.com", forum.notes)
        assertEquals(ImportLeftOut(secureNotes = 1, cards = 1, identities = 1, other = 1), file.leftOut)
    }

    @Test fun safariOnePasswordAndLastPassColumnsKeepCodesFavoritesTagsAndUnknownColumns() {
        val safari = readBrowserPasswords(("Title,URL,Username,Password,Notes,OTPAuth\n" +
            "Example,https://safari.example,me,pw,,otpauth://totp/Example:me?secret=$key&issuer=Example\n").reader()).logins.single()
        assertEquals(key, safari.code?.secret)

        val onePassword = readBrowserPasswords(("Title,Url,Username,Password,OTPAuth,Favorite,Archived,Tags,Notes\n" +
            "Example,https://one.example,me,pw,,true,false,\"travel, bank\",memo\n").reader()).logins.single()
        assertTrue(onePassword.favorite)
        assertEquals("travel, bank", onePassword.tags)
        assertEquals("memo", onePassword.notes)

        val lastPass = readBrowserPasswords(("url,username,password,totp,extra,name,grouping,fav\n" +
            "https://lp.example,me,pw,$key,memo,LP,Shopping\\Online,1\n").reader()).logins.single()
        assertEquals("Imported: Shopping\\Online", lastPass.tags)
        assertTrue(lastPass.favorite)
        assertEquals("LP", lastPass.code?.issuer)

        val custom = readBrowserPasswords(("name,url,username,password,note,Security question,guid,timeCreated\n" +
            "Bank,https://bank.example,me,pw,memo,First pet,abc-123,1700000000\n").reader()).logins.single()
        assertEquals("memo\n\nSecurity question: First pet", custom.notes)
    }

    @Test fun passwordlessRowsStillFailWhenNothingElseIsInTheFile() {
        val error = assertThrows(PasswordImportFormatException::class.java) {
            readBrowserPasswords("name,url,username,password,note,totp\nBank,https://example.com,user,,,".reader())
        }
        assertEquals("No non-empty passwords were found in the export.", error.message)
        val codeOnly = readBrowserPasswords("name,url,username,password,note,totp\nBank,https://example.com,user,,,$key".reader())
        assertEquals(0, codeOnly.logins.size)
        assertEquals("user", codeOnly.separateCodes.single().account)
        assertEquals(1, codeOnly.leftOut.loginsWithoutPassword)
    }
}
