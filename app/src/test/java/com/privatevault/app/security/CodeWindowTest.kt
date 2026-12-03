package com.privatevault.app.security

import org.junit.Assert.*
import org.junit.Test

class CodeWindowTest {
    @Test fun countsDownFromThePeriodToOne() {
        assertEquals(30_000L, CodeWindow.remainingMs(0, 30))
        assertEquals(30_000L, CodeWindow.remainingMs(60_000, 30))
        assertEquals(1_000L, CodeWindow.remainingMs(29_000, 30))
        assertEquals(1L, CodeWindow.remainingMs(29_999, 30))
        assertEquals(30L, CodeWindow.secondsLeft(30_000))
        assertEquals(6L, CodeWindow.secondsLeft(5_001))
        assertEquals(5L, CodeWindow.secondsLeft(5_000))
        assertEquals(1L, CodeWindow.secondsLeft(1))
        // A bad period counts as one second rather than dividing by zero.
        assertEquals(1_000L, CodeWindow.remainingMs(5_000, 0))
    }

    @Test fun theNextCodeShowsInTheLastFiveSeconds() {
        assertFalse(CodeWindow.showsNext(30))
        assertFalse(CodeWindow.showsNext(6))
        assertTrue(CodeWindow.showsNext(5))
        assertTrue(CodeWindow.showsNext(1))
        assertFalse(CodeWindow.showsNext(0))
        // On the clock: 24.5 s into a 30 s period doesn't show it yet (5.5 s left reads as 6), 25 s in does.
        assertFalse(CodeWindow.showsNext(CodeWindow.secondsLeft(CodeWindow.remainingMs(24_500, 30))))
        assertTrue(CodeWindow.showsNext(CodeWindow.secondsLeft(CodeWindow.remainingMs(25_000, 30))))
    }

    @Test fun theNextCodeIsTheCodeOfTheNextStep() {
        val secret = "JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP"
        val now = 1_700_000_027_500L
        val step = CodeWindow.step(now, 30)
        assertEquals(now / 1000 / 30, step)
        assertEquals(Totp.code(secret, "SHA1", 6, 30, now / 1000), Totp.code(secret, "SHA1", 6, 30, CodeWindow.stepStartSeconds(step, 30)))
        assertEquals(Totp.code(secret, "SHA1", 6, 30, now / 1000 + 30),
            Totp.code(secret, "SHA1", 6, 30, CodeWindow.stepStartSeconds(step + 1, 30)))
        assertEquals(2L, CodeWindow.step(60_000, 30))
        assertEquals(1L, CodeWindow.step(59_999, 30))
        assertEquals(60L, CodeWindow.stepStartSeconds(2, 30))
    }
}
