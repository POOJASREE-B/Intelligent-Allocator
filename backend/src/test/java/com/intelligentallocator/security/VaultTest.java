package com.intelligentallocator.security;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.intelligentallocator.config.AppProperties;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import org.junit.jupiter.api.Test;

/** Encryption at rest: what is bound to what, what a tampered value does, and how keys rotate. No Spring and no database needed. */
class VaultTest {
    private static String newKey() {
        byte[] k = new byte[32];
        new SecureRandom().nextBytes(k);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(k);
    }

    private static Vault vault(String keys) throws Exception {
        Path dir = Files.createTempDirectory("vault-test");
        return new Vault(new AppProperties("development", "http://localhost:3000", dir.toString(), keys, false, true, "", null, null, null, null, null));
    }

    @Test
    void textRoundTripsAndIsNotStoredAsPlaintext() throws Exception {
        Vault v = vault(newKey());
        String stored = v.encryptText("My private bio", Vault.CTX_PROFILE_BIO);
        assertTrue(stored.startsWith(Vault.TEXT_PREFIX));
        assertFalse(stored.contains("private"));
        assertEquals("My private bio", v.decryptText(stored, Vault.CTX_PROFILE_BIO));
        assertNotEquals(stored, v.encryptText("My private bio", Vault.CTX_PROFILE_BIO), "a fresh nonce every time");
        assertNull(v.encryptText(null, Vault.CTX_PROFILE_BIO));
    }

    @Test
    void aValueCopiedIntoAnotherColumnDoesNotDecrypt() throws Exception {
        Vault v = vault(newKey());
        String stored = v.encryptText("secret", Vault.CTX_TOTP_SECRET);
        assertThrows(Vault.VaultException.class, () -> v.decryptText(stored, Vault.CTX_PROFILE_BIO));
        assertThrows(Vault.VaultException.class, () -> v.decryptText(stored, Vault.CTX_DOCUMENT_TEXT));
    }

    @Test
    void textTypedByAUserThatLooksLikeCiphertextIsStillEncrypted() throws Exception {
        Vault v = vault(newKey());
        String hostile = Vault.TEXT_PREFIX + "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";
        String stored = v.encryptText(hostile, Vault.CTX_PROFILE_BIO);
        assertNotEquals(hostile, stored);
        assertEquals(hostile, v.decryptText(stored, Vault.CTX_PROFILE_BIO), "reading it back must not fail");
    }

    @Test
    void aTamperedValueIsRejectedNotDecryptedIntoGarbage() throws Exception {
        Vault v = vault(newKey());
        byte[] body = Base64.getUrlDecoder().decode(v.encryptText("hello world", Vault.CTX_PROFILE_BIO).substring(Vault.TEXT_PREFIX.length()));
        body[body.length - 3] ^= 0x01;
        String damaged = Vault.TEXT_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(body);
        assertThrows(Vault.VaultException.class, () -> v.decryptText(damaged, Vault.CTX_PROFILE_BIO));
        assertThrows(Vault.VaultException.class, () -> v.decryptText(Vault.TEXT_PREFIX + "!!!not base64!!!", Vault.CTX_PROFILE_BIO));
        assertThrows(Vault.VaultException.class, () -> v.decryptText(Vault.TEXT_PREFIX + "AAAA", Vault.CTX_PROFILE_BIO));
    }

    @Test
    void textWrittenBeforeEncryptionWasOnIsReadAsIs() throws Exception {
        assertEquals("old plaintext bio", vault(newKey()).decryptText("old plaintext bio", Vault.CTX_PROFILE_BIO));
    }

    @Test
    void rotationAddsANewKeyFirstAndOldDataStillOpens() throws Exception {
        String oldKey = newKey(), newKey = newKey();
        Vault before = vault(oldKey);
        String stored = before.encryptText("kept across rotation", Vault.CTX_DOCUMENT_TEXT);
        Vault rotated = vault(newKey + "," + oldKey);
        assertEquals("kept across rotation", rotated.decryptText(stored, Vault.CTX_DOCUMENT_TEXT));
        String fresh = rotated.resealText(stored, Vault.CTX_DOCUMENT_TEXT);
        assertNotNull(fresh, "data under an old key must be re-sealed");
        assertNull(rotated.resealText(fresh, Vault.CTX_DOCUMENT_TEXT), "and only once");
        assertEquals("kept across rotation", vault(newKey).decryptText(fresh, Vault.CTX_DOCUMENT_TEXT), "the old key can now be retired");
        assertThrows(Vault.VaultException.class, () -> vault(newKey).decryptText(stored, Vault.CTX_DOCUMENT_TEXT));
    }

    @Test
    void migrationEncryptsPlaintextAndRebindsTheUnboundEra() throws Exception {
        Vault v = vault(newKey());
        String sealed = v.resealText("plain bio", Vault.CTX_PROFILE_BIO);
        assertNotNull(sealed);
        assertEquals("plain bio", v.decryptText(sealed, Vault.CTX_PROFILE_BIO));
        // ciphertext as written before columns were bound (associated data was just "text")
        Method seal = Vault.class.getDeclaredMethod("seal", byte[].class, byte[].class);
        seal.setAccessible(true);
        byte[] legacy = (byte[]) seal.invoke(v, "legacy bio".getBytes(StandardCharsets.UTF_8), "text".getBytes(StandardCharsets.UTF_8));
        String old = Vault.TEXT_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(legacy);
        assertThrows(Vault.VaultException.class, () -> v.decryptText(old, Vault.CTX_PROFILE_BIO), "normal reads are strict");
        String rebound = v.resealText(old, Vault.CTX_PROFILE_BIO);
        assertNotNull(rebound);
        assertEquals("legacy bio", v.decryptText(rebound, Vault.CTX_PROFILE_BIO));
        assertThrows(Vault.VaultException.class, () -> v.resealText(Vault.TEXT_PREFIX + "AAAA", Vault.CTX_PROFILE_BIO), "an unreadable row is reported, not rewritten");
    }

    @Test
    void filesAreBoundToTheirOwnerAndName() throws Exception {
        Vault v = vault(newKey());
        byte[] data = "%PDF- a resume".getBytes(StandardCharsets.UTF_8);
        byte[] stored = v.encryptFile(data, 7, "abc.pdf");
        assertTrue(new String(stored, StandardCharsets.ISO_8859_1).startsWith("IAE1"));
        assertFalse(new String(stored, StandardCharsets.ISO_8859_1).contains("resume"));
        assertArrayEquals(data, v.decryptFile(stored, 7, "abc.pdf"));
        assertThrows(Vault.VaultException.class, () -> v.decryptFile(stored, 8, "abc.pdf"), "another user's folder");
        assertThrows(Vault.VaultException.class, () -> v.decryptFile(stored, 7, "other.pdf"), "another file name");
        byte[] damaged = stored.clone();
        damaged[damaged.length - 1] ^= 0x01;
        assertThrows(Vault.VaultException.class, () -> v.decryptFile(damaged, 7, "abc.pdf"));
        assertArrayEquals(data, v.decryptFile(data, 7, "abc.pdf"), "a file stored before encryption was on is returned as is");
    }

    @Test
    void fileKeyRotationIsDetected() throws Exception {
        String oldKey = newKey(), newKey = newKey();
        byte[] stored = vault(oldKey).encryptFile("data".getBytes(StandardCharsets.UTF_8), 1, "f.txt");
        Vault rotated = vault(newKey + "," + oldKey);
        assertTrue(rotated.fileNeedsNewKey(stored));
        assertTrue(rotated.fileNeedsNewKey("plaintext".getBytes(StandardCharsets.UTF_8)));
        byte[] fresh = rotated.encryptFile(rotated.decryptFile(stored, 1, "f.txt"), 1, "f.txt");
        assertFalse(rotated.fileNeedsNewKey(fresh));
        assertEquals("data", new String(vault(newKey).decryptFile(fresh, 1, "f.txt"), StandardCharsets.UTF_8));
    }

    @Test
    void aMalformedConfiguredKeyIsRefused() {
        assertThrows(IllegalStateException.class, () -> vault("not-a-key"));
        assertThrows(IllegalStateException.class, () -> vault(Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[16])));
    }
}
