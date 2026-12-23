package com.privatevault.app.security

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** The rules shared with Windows, from `setup-key-v1.json` (scripts/sync-vectors/setup_key.py; the same file there). */
class SetupKeyTest {
    private val vectors = JsonParser.parseString(
        requireNotNull(javaClass.classLoader?.getResource("sync-vectors/setup-key-v1.json")).readText()).asJsonObject

    private fun JsonObject.text(name: String): String? = get(name)?.takeUnless { it.isJsonNull }?.asString
    private fun cases(name: String) = vectors.getAsJsonArray(name).map { it.asJsonObject }

    @Test fun aNewKeyIsSavedInOneSpellingOrNamedAsInvalidOrIncomplete() {
        cases("new").forEach { case ->
            val name = case.text("name")
            val input = case.text("input")!!
            val saved = case.text("saved")
            assertEquals(name, saved, SetupKey.toSave(input))
            assertEquals(name, case.text("problem"), SetupKey.problem(input)?.name?.lowercase())
            if (saved == null) assertThrows(name, IllegalArgumentException::class.java) { Totp.normalizeSecret(input) }
            else {
                assertEquals(name, saved, Totp.normalizeSecret(saved))
                assertEquals("$name: same code", Totp.code(input.filter { it.isLetterOrDigit() }, "SHA1", 6, 30, 1234567890),
                    Totp.code(saved, "SHA1", 6, 30, 1234567890))
            }
        }
    }

    @Test fun aSavedKeyGivesTheSameCodeAsOnThePc() {
        cases("read").forEach { case ->
            val name = case.text("name")
            val algorithm = case.text("algorithm")!!
            val digits = case.get("digits").asInt
            val period = case.get("period").asInt
            val made = runCatching { Totp.code(case.text("secret")!!, algorithm, digits, period, case.get("time").asLong) }
            assertEquals(name, case.text("code"), made.getOrNull())
            assertEquals(name, made.isSuccess, runCatching { Totp.validate(case.text("secret")!!, algorithm, digits, period) }.isSuccess)
        }
    }

    @Test fun aSitesLinkWithBitsLeftOverIsTakenAndAnUnfinishedKeyIsNot() {
        assertEquals("JBSWY3DPEHPK3PXPPA", Totp.parse("otpauth://totp/Example:me?secret=JBSWY3DPEHPK3PXPPB&issuer=Example").secret)
        assertThrows(IllegalArgumentException::class.java) { Totp.parse("otpauth://totp/Example:me?secret=JBSWY3DPEHPK3PXPA&issuer=Example") }
    }

    @Test fun theSameKeyInAnotherSpellingComparesEqual() {
        assertEquals(SetupKey.comparable("jbsw y3dp ehpk 3pxp pa"), SetupKey.comparable("JBSWY3DPEHPK3PXPPB"))
        assertEquals("JBSWY3DP", SetupKey.comparable("jbsw-y3dp"))
        assertNull(SetupKey.toSave("jbsw-y3dp"))
    }
}
