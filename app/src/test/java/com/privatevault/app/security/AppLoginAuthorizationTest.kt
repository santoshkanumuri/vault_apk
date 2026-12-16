package com.privatevault.app.security

import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** A login saved by Google Password Manager for an app ("android://<hash>@<package>/") fills in that app without a link. */
class AppLoginAuthorizationTest {
    /** A self-signed test certificate (DER), made with openssl for this test. */
    private val certificate = Base64.getDecoder().decode(
        "MIIBijCCAS+gAwIBAgIUJjWl9Z3E2Yv94T4FKvVRiKe56rswCgYIKoZIzj0EAwIwGjEYMBYGA1UEAwwPTnV2b3JpIHRlc3QgYXBwMB4XDTI2MTIxMDE0MzY0OVoX" +
            "DTM2MTIwNzE0MzY0OVowGjEYMBYGA1UEAwwPTnV2b3JpIHRlc3QgYXBwMFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEH0afAGppp2LWErUrycIVrqdrvcLO4Mt0" +
            "zptCSoMwLtC2VkNqxkJkoys7inSMDxfR7BnQKJG8QVnBwTMnC+Hpg6NTMFEwHQYDVR0OBBYEFAeqV1UiXTqLb6QFE1yxDIC8cpjdMB8GA1UdIwQYMBaAFAeqV1Ui" +
            "XTqLb6QFE1yxDIC8cpjdMA8GA1UdEwEB/wQFMAMBAf8wCgYIKoZIzj0EAwIDSQAwRgIhAIeKpkbS2UexcRM0bOeHU3sbX1cqSxmse/+3M7SO/gr9AiEApY65rAtb" +
            "IMYjerTUsJMfiFSWoYDelSLFU0vISyb4ygg=")
    /**
     * Chromium's pipeline on the same certificate, run outside this code:
     * `openssl x509 -outform DER | openssl dgst -sha512 -binary | base64 | tr '+/' '-_'`.
     */
    private val chromiumHash = "Sfcu7VKpPy_uA48oL3z7OkRiRWThABVjakkfRcqt1n9l6AyIb8iuH9EmiVnWqm788C21SMa8p1wkt1ExoCDyGQ=="
    private val splitwise = "com.Splitwise.SplitwiseMobile"
    private val identity = "aa11"

    private fun login(website: String) = VaultEntry(type = EntryType.PASSWORD, title = "Splitwise", primaryValue = "alice@example.com",
        secondaryValue = "secret", tertiaryValue = website)

    @After fun forget() = AppCertificateHashes.clearForTest()

    @Test fun theHashIsChromiumsSha512OfTheDerCertificate() {
        assertEquals(chromiumHash.trimEnd('='), googleCertificateHash(certificate))
    }

    @Test fun readsTheHashOfAnAppWebsite() {
        assertEquals(chromiumHash.trimEnd('='), androidCertificateHash("android://$chromiumHash@$splitwise/"))
        assertNull(androidCertificateHash("android://$splitwise/"))
        assertNull(androidCertificateHash("https://splitwise.com"))
        assertNull(androidCertificateHash("android://a@b@$splitwise/"))
    }

    @Test fun aLoginSavedForTheAppFillsThereWhenPackageAndCertificateMatch() {
        AppCertificateHashes.remember(splitwise, identity, setOf(googleCertificateHash(certificate)))
        val entry = login("android://$chromiumHash@$splitwise/")
        assertTrue(loginAuthorized(entry, splitwise, identity))
        assertTrue(loginAuthorizedForDestination(entry, splitwise, identity, null))
        assertEquals(listOf(entry), authorizedPasswordSuggestions(listOf(entry), splitwise, identity, null))
        // Without the trailing slash, as some exports write it.
        assertTrue(loginAuthorized(login("android://$chromiumHash@$splitwise"), splitwise, identity))
    }

    @Test fun anotherPackageOrCaseOrCertificateNeverFills() {
        AppCertificateHashes.remember(splitwise, identity, setOf(googleCertificateHash(certificate)))
        val entry = login("android://$chromiumHash@$splitwise/")
        // Package names are case-sensitive: a look-alike package is another app.
        AppCertificateHashes.remember(splitwise.lowercase(), identity, setOf(googleCertificateHash(certificate)))
        assertFalse(loginAuthorized(entry, splitwise.lowercase(), identity))
        // Same package, another signing key: a copy someone else built.
        AppCertificateHashes.remember(splitwise, "bb22", setOf(googleCertificateHash(byteArrayOf(1, 2, 3))))
        assertFalse(loginAuthorized(entry, splitwise, "bb22"))
        // An identity this process never read has no hashes.
        assertFalse(loginAuthorized(entry, splitwise, "cc33"))
        assertFalse(loginAuthorized(entry, splitwise, ""))
        // An app with more than one signer has none.
        AppCertificateHashes.remember(splitwise, "dd44", emptySet())
        assertFalse(loginAuthorized(entry, splitwise, "dd44"))
        // Only logins.
        assertFalse(loginAuthorized(entry.copy(type = EntryType.AUTHENTICATOR), splitwise, identity))
    }

    @Test fun aWebsiteWithoutAHashStaysAPossibleMatchOnly() {
        AppCertificateHashes.remember(splitwise, identity, setOf(googleCertificateHash(certificate)))
        val entry = login("android://$splitwise/")
        assertFalse(loginAuthorized(entry, splitwise, identity))
        assertEquals(listOf(entry), possibleLoginMatches(listOf(entry), splitwise, "Splitwise", null))
    }

    @Test fun aLinkStillWorksAsBefore() {
        val entry = login("android://$chromiumHash@$splitwise/").copy(autofillSignatures = "$splitwise=$identity")
        assertTrue(loginAuthorized(entry, splitwise, identity))
    }

    @Test fun savingInTheAppUpdatesTheLoginGoogleSaved() {
        AppCertificateHashes.remember(splitwise, identity, setOf(googleCertificateHash(certificate)))
        val entry = login("android://$chromiumHash@$splitwise/")
        assertEquals(listOf(entry), loginSaveCandidates(listOf(entry), null, splitwise, identity, "alice@example.com", anyAccount = false))
    }
}
