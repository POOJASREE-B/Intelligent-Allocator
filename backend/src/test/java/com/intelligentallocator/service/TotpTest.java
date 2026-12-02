package com.intelligentallocator.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Checks the one-time-code arithmetic against the published RFC 6238 test vectors (SHA-1, secret "12345678901234567890"). */
class TotpTest {
    private static final String SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";      // base32 of 12345678901234567890

    @Test
    void matchesRfc6238Vectors() {
        assertEquals("287082", MfaService.codeAt(SECRET, 59 / 30));                 // 94287082 -> last six digits
        assertEquals("081804", MfaService.codeAt(SECRET, 1111111109L / 30));        // 07081804
        assertEquals("005924", MfaService.codeAt(SECRET, 1234567890L / 30));        // 89005924
        assertEquals("279037", MfaService.codeAt(SECRET, 2000000000L / 30));        // 69279037
    }

    @Test
    void acceptsAdjacentStepsButNotOlderOnes() {
        long now = 1234567890L * 1000;
        long step = MfaService.currentStep(now);
        assertEquals(Long.valueOf(step), MfaService.matchStep(SECRET, MfaService.codeAt(SECRET, step), null, now));
        assertEquals(Long.valueOf(step - 1), MfaService.matchStep(SECRET, MfaService.codeAt(SECRET, step - 1), null, now));
        assertEquals(Long.valueOf(step + 1), MfaService.matchStep(SECRET, MfaService.codeAt(SECRET, step + 1), null, now));
        assertNull(MfaService.matchStep(SECRET, MfaService.codeAt(SECRET, step - 3), null, now));
    }

    @Test
    void aCodeCannotBeUsedTwice() {
        long now = 1234567890L * 1000;
        long step = MfaService.currentStep(now);
        String code = MfaService.codeAt(SECRET, step);
        assertNull(MfaService.matchStep(SECRET, code, step, now));                  // already used at this step
        assertNull(MfaService.matchStep(SECRET, "12345", null, now));               // wrong length
        assertNull(MfaService.matchStep(SECRET, "abcdef", null, now));              // not digits
        assertEquals(Long.valueOf(step), MfaService.matchStep(SECRET, code.substring(0, 3) + " " + code.substring(3), null, now));   // spaces are ignored
    }

    @Test
    void otpauthUriCarriesTheSecretAndEncodesTheLabel() {
        String uri = MfaService.otpauthUri("a.b+c@example.com", SECRET);
        assertTrue(uri.startsWith("otpauth://totp/Intelligent%20Allocator:a.b%2Bc%40example.com?secret=" + SECRET));
        assertTrue(uri.contains("digits=6") && uri.contains("period=30"));
    }
}
