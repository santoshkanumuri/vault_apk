package com.privatevault.app.security

import com.google.protobuf.CodedOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class AuthenticatorTransferTest {
    private fun message(write: (CodedOutputStream) -> Unit): ByteArray {
        val output = ByteArrayOutputStream()
        val coded = CodedOutputStream.newInstance(output)
        write(coded)
        coded.flush()
        return output.toByteArray()
    }

    private fun account(type: Int = 2, name: String = "Example:alice@example.com", algorithm: Int = 1) = message {
        it.writeByteArray(1, "12345678901234567890".toByteArray())
        it.writeString(2, name)
        it.writeString(3, "Example")
        it.writeEnum(4, algorithm)
        it.writeEnum(5, 2)
        it.writeEnum(6, type)
    }

    private fun qr(type: Int = 2, batchSize: Int = 1, index: Int = 0, more: List<ByteArray> = emptyList()): String {
        val account = account(type)
        val payload = message {
            it.writeByteArray(1, account)
            more.forEach { extra -> it.writeByteArray(1, extra) }
            it.writeInt32(2, 1)
            it.writeInt32(3, batchSize)
            it.writeInt32(4, index)
            it.writeInt32(5, 42)
        }
        return "otpauth-migration://offline?data=" + URLEncoder.encode(Base64.getEncoder().encodeToString(payload), "UTF-8")
    }

    @Test fun parsesGoogleTransferPagesAndCodeParameters() {
        val first = parseAuthenticatorTransferQr(qr(batchSize = 2))
        val second = parseAuthenticatorTransferQr(qr(batchSize = 2, index = 1))
        assertEquals(42, first.batchId)
        assertEquals(2, first.batchSize)
        assertEquals(1, second.batchIndex)
        assertEquals("Example", first.accounts.single().issuer)
        assertEquals("alice@example.com", first.accounts.single().account)
        assertEquals(8, first.accounts.single().digits)
        assertEquals("SHA1", first.accounts.single().algorithm)
        assertEquals("TotpSetup(redacted)", first.accounts.single().toString())
    }

    @Test fun rejectsMalformedTransfers() {
        assertThrows(IllegalArgumentException::class.java) { parseAuthenticatorTransferQr(qr(batchSize = 2, index = 2)) }
        assertThrows(IllegalArgumentException::class.java) { parseAuthenticatorTransferQr("otpauth-migration://offline?data=bad") }
    }

    @Test fun acceptsStandardSetupQr() {
        val page = parseAuthenticatorTransferQr("otpauth://totp/Example:alice?secret=JBSWY3DPEHPK3PXP&issuer=Example")
        assertEquals(1, page.batchSize)
        assertEquals("alice", page.accounts.single().account)
    }

    @Test fun skipsHotpAndUnsupportedAccountsOnATransferPageAndKeepsTheRest() {
        val page = parseAuthenticatorTransferQr(qr(more = listOf(account(type = 1, name = "Bank:bob"),
            account(name = "Odd:carol", algorithm = 4), account(type = 0, name = "Old:dave"))))
        assertEquals(listOf("alice@example.com"), page.accounts.map { it.account })
        assertEquals(listOf(CodeSkipReason.HOTP, CodeSkipReason.UNREADABLE, CodeSkipReason.OTHER_TYPE), page.skipped.map { it.reason })
        assertEquals("Example: Bank:bob", page.skipped.first().label)

        // A page of HOTP accounts only is read, with nothing to import, so the app can say why.
        val hotpOnly = parseAuthenticatorTransferQr(qr(type = 1))
        assertEquals(0, hotpOnly.accounts.size)
        assertEquals(CodeSkipReason.HOTP, hotpOnly.skipped.single().reason)
    }

    @Test fun readsTextFilesLineByLineWithAReasonForEachSkippedLine() {
        val uri = "otpauth://totp/Example:alice?secret=JBSWY3DPEHPK3PXP&issuer=Example"
        assertEquals(2, parseAuthenticatorTransferText("$uri\n$uri\n").accounts.size)
        val text = listOf(
            "\uFEFF$uri",
            "otpauth://hotp/Bank:bob?secret=JBSWY3DPEHPK3PXP&counter=1",
            "otpauth://steam/Steam:carol?secret=JBSWY3DPEHPK3PXP",
            "otpauth://totp/Short:dave?secret=ABC",
            "unknown",
            "",
            "otpauth://totp/Other:erin?secret=JBSWY3DPEHPK3PXP&digits=8",
        ).joinToString("\r\n")
        val page = parseAuthenticatorTransferText(text)
        assertEquals(listOf("alice", "erin"), page.accounts.map { it.account })
        assertEquals(listOf(CodeSkipReason.HOTP, CodeSkipReason.STEAM, CodeSkipReason.UNREADABLE, CodeSkipReason.UNREADABLE),
            page.skipped.map { it.reason })
        assertEquals(listOf(2, 3, 4, 5), page.skipped.map { it.line })
        // A skipped line shows its label, never its key; a line that isn't a link shows nothing but its number.
        assertEquals("Short:dave", page.skipped[2].label)
        assertEquals("", page.skipped[3].label)
        assertTrue(page.skipped.none { "ABC" in it.label || "JBSWY" in it.label })
    }

    @Test fun takesUpToAThousandCodesFromOneFileAndSaysWhichLinesWentOver() {
        val lines = (1..1_005).map { "otpauth://totp/Site$it:user?secret=JBSWY3DPEHPK3PXP&issuer=Site$it" }
        val page = parseAuthenticatorTransferText(lines.joinToString("\n"))
        assertEquals(MAX_IMPORTED_CODES, page.accounts.size)
        assertEquals(5, page.skipped.size)
        assertTrue(page.skipped.all { it.reason == CodeSkipReason.OVER_LIMIT })
        assertEquals(1_001, page.skipped.first().line)
        assertThrows(IllegalArgumentException::class.java) { parseAuthenticatorTransferText("x".repeat(1_048_577)) }
        assertThrows(IllegalArgumentException::class.java) { parseAuthenticatorTransferText("\n \n") }
    }

    @Test fun decryptsOneAuthJsonAndRejectsWrongPassword() {
        val password = "temporary test password".toCharArray()
        val salt = ByteArray(12) { (it + 1).toByte() }
        val iv = ByteArray(12) { (it + 20).toByte() }
        val plain = """{"groups":[{"group_name":"Sample","tpa_secrets":[{"secret":"JBSWY3DPEHPK3PXP","issuer":"Example","label":"alice","period":30,"digits":6,"algorithm":"SHA1","type":"totp","icon":""}]}]}"""
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(password, salt, 100_000, 256)).encoded
        val encrypted = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            doFinal(plain.toByteArray())
        }
        val envelope = """{"data":"${Base64.getEncoder().encodeToString(iv + encrypted)}","enc_salt":"${Base64.getEncoder().encodeToString(salt)}","nonce":1750000000000,"format":"oneauth_04","app_version":"4.4.2","platform":"android"}"""
        assertEquals(true, isEncryptedOneAuthExport(envelope))
        val account = parseEncryptedOneAuthExport(envelope, password).accounts.single()
        assertEquals("Example", account.issuer)
        assertEquals("alice", account.account)
        assertEquals("JBSWY3DPEHPK3PXP", account.secret)
        assertThrows(IllegalArgumentException::class.java) {
            parseEncryptedOneAuthExport(envelope, "wrong password".toCharArray())
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseEncryptedOneAuthExport(envelope.replace("oneauth_04", "oneauth_05"), password)
        }
        key.fill(0)
        password.fill('\u0000')
    }
}
