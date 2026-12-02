package com.intelligentallocator.security;

import com.intelligentallocator.config.AppProperties;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

/**
 * Application-level encryption of stored personal data ("at rest"): uploaded files, the free-text bio and text extracted from documents.
 * A stolen database dump, a copied uploads folder or a backup on its own therefore reveals none of it.
 *
 * Choices, and what they do not cover:
 * <ul>
 *   <li>AES-256-GCM (authenticated): a modified ciphertext is rejected instead of decrypting into garbage. The owner and storage name of a
 *       file are bound in as associated data, so a ciphertext copied into another user's folder does not decrypt there.</li>
 *   <li>The key is separate from the JWT secret, so rotating one never breaks the other. {@code DATA_ENCRYPTION_KEY} is 32 random bytes,
 *       url-safe base64; several keys may be listed (comma separated): the first encrypts, all can decrypt (key rotation). Every ciphertext
 *       carries a 4-byte key id.</li>
 *   <li>It does not protect against someone who controls the running server (the key is in its memory) or against a stolen key. Keep the key
 *       in a secret manager, not next to the database backups, and add disk/tablespace encryption on top.</li>
 *   <li>Text that must be searched with SQL LIKE (names, headlines, locations, skills) stays readable to the database. Bios are encrypted and
 *       therefore not searched. Rows written before this was switched on are still read (no prefix = plaintext).</li>
 * </ul>
 */
@Service
public class Vault {
    public static final String TEXT_PREFIX = "enc:v1:";
    private static final byte[] FILE_MAGIC = {'I', 'A', 'E', '1'};
    private static final int NONCE = 12;
    private static final int KEY_ID = 4;
    private static final SecureRandom RANDOM = new SecureRandom();

    public static class VaultException extends RuntimeException {
        public VaultException(String message) { super(message); }
    }

    private final byte[] primaryId;
    private final byte[] primaryKey;
    private final Map<String, byte[]> keysById = new LinkedHashMap<>();

    public Vault(AppProperties props) {
        List<byte[]> keys = new ArrayList<>();
        String configured = props.dataEncryptionKey() == null ? "" : props.dataEncryptionKey().trim();
        if (configured.isEmpty()) keys.add(developmentKey(props.dataDir()));
        else for (String part : configured.split(",")) if (!part.isBlank()) keys.add(decodeKey(part));
        for (byte[] key : keys) keysById.put(Base64.getEncoder().encodeToString(keyId(key)), key);
        primaryKey = keys.get(0);
        primaryId = keyId(primaryKey);
    }

    private static byte[] decodeKey(String text) {
        byte[] raw;
        try {
            raw = Base64.getUrlDecoder().decode(text.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("DATA_ENCRYPTION_KEY is not url-safe base64");
        }
        if (raw.length != 32) throw new IllegalStateException("DATA_ENCRYPTION_KEY must be 32 random bytes encoded as url-safe base64");
        return raw;
    }

    private static byte[] developmentKey(String dataDir) {
        try {
            Path file = Path.of(dataDir, "data_key.txt");
            if (Files.exists(file)) return decodeKey(Files.readString(file));
            Files.createDirectories(file.getParent());
            byte[] key = new byte[32];
            RANDOM.nextBytes(key);
            Files.writeString(file, Base64.getUrlEncoder().withoutPadding().encodeToString(key));
            return key;
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create the development data key: " + e.getMessage(), e);
        }
    }

    private static byte[] keyId(byte[] key) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update("key-id|".getBytes(StandardCharsets.UTF_8));
            return Arrays.copyOf(sha.digest(key), KEY_ID);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private byte[] seal(byte[] plain, byte[] aad) {
        try {
            byte[] nonce = new byte[NONCE];
            RANDOM.nextBytes(nonce);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(primaryKey, "AES"), new GCMParameterSpec(128, nonce));
            c.updateAAD(aad);
            byte[] ct = c.doFinal(plain);
            return ByteBuffer.allocate(KEY_ID + NONCE + ct.length).put(primaryId).put(nonce).put(ct).array();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private byte[] open(byte[] body, byte[] aad) {
        if (body.length < KEY_ID + NONCE + 16) throw new VaultException("ciphertext too short");
        byte[] key = keysById.get(Base64.getEncoder().encodeToString(Arrays.copyOf(body, KEY_ID)));
        if (key == null) throw new VaultException("no key with that id is configured");
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, body, KEY_ID, NONCE));
            c.updateAAD(aad);
            return c.doFinal(body, KEY_ID + NONCE, body.length - KEY_ID - NONCE);
        } catch (GeneralSecurityException e) {
            throw new VaultException("ciphertext is damaged or does not belong here");
        }
    }

    // ------------------------------------------------------------------------------------------------ files
    private static byte[] fileAad(long ownerId, String storageName) { return ("file|" + ownerId + "|" + storageName).getBytes(StandardCharsets.UTF_8); }

    public byte[] encryptFile(byte[] data, long ownerId, String storageName) {
        byte[] body = seal(data, fileAad(ownerId, storageName));
        return ByteBuffer.allocate(FILE_MAGIC.length + body.length).put(FILE_MAGIC).put(body).array();
    }

    /** Files written before encryption was switched on (no magic bytes) are returned unchanged. */
    public byte[] decryptFile(byte[] stored, long ownerId, String storageName) {
        if (stored.length < FILE_MAGIC.length || !Arrays.equals(Arrays.copyOf(stored, FILE_MAGIC.length), FILE_MAGIC)) return stored;
        return open(Arrays.copyOfRange(stored, FILE_MAGIC.length, stored.length), fileAad(ownerId, storageName));
    }

    // ------------------------------------------------------------------------------------------------ text
    /** Every encrypted column has its own context, bound into the ciphertext: a value copied into another column (or another kind of data) does not decrypt. */
    public static final String CTX_DOCUMENT_TEXT = "documents.extracted_text";
    public static final String CTX_PROFILE_BIO = "employee_profiles.bio";
    public static final String CTX_TOTP_SECRET = "users.totp_secret";
    private static final byte[] LEGACY_TEXT_AAD = "text".getBytes(StandardCharsets.UTF_8);      // before columns were bound: read only by the migration

    private static byte[] textAad(String context) { return ("text|" + context).getBytes(StandardCharsets.UTF_8); }

    public static boolean isEncryptedText(String stored) { return stored != null && stored.startsWith(TEXT_PREFIX); }

    /**
     * Always encrypts. (It must not skip text that already starts with the prefix: a user could type "enc:v1:..." as their bio, and storing
     * that unencrypted would make every later read of the profile fail.)
     */
    public String encryptText(String text, String context) {
        if (text == null) return null;
        return TEXT_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(seal(text.getBytes(StandardCharsets.UTF_8), textAad(context)));
    }

    private static byte[] textBody(String stored) {
        try {
            return Base64.getUrlDecoder().decode(stored.substring(TEXT_PREFIX.length()));
        } catch (IllegalArgumentException e) {
            throw new VaultException("stored text is damaged");
        }
    }

    /** Text stored before encryption was switched on (no prefix) is returned unchanged; the migration encrypts it. */
    public String decryptText(String stored, String context) {
        if (stored == null || !stored.startsWith(TEXT_PREFIX)) return stored;
        return new String(open(textBody(stored), textAad(context)), StandardCharsets.UTF_8);
    }

    /**
     * For the migration only. Returns the value to store so that it is encrypted under the PRIMARY key and bound to {@code context},
     * or null when it already is. Plaintext is encrypted; ciphertext from the unbound era or from an older key is re-sealed.
     */
    public String resealText(String stored, String context) {
        if (stored == null) return null;
        if (!stored.startsWith(TEXT_PREFIX)) return encryptText(stored, context);
        byte[] body = textBody(stored);
        boolean currentKey = body.length >= KEY_ID && Arrays.equals(Arrays.copyOf(body, KEY_ID), primaryId);
        byte[] plain;
        boolean bound = true;
        try {
            plain = open(body, textAad(context));
        } catch (VaultException first) {
            plain = open(body, LEGACY_TEXT_AAD);                  // throws again when neither works: that row is counted as failed, never guessed at
            bound = false;
        }
        if (currentKey && bound) return null;
        return encryptText(new String(plain, StandardCharsets.UTF_8), context);
    }

    /** True when the file is plaintext (written before encryption) or sealed under a key that is no longer the primary one. */
    public boolean fileNeedsNewKey(byte[] stored) {
        if (stored.length < FILE_MAGIC.length + KEY_ID || !Arrays.equals(Arrays.copyOf(stored, FILE_MAGIC.length), FILE_MAGIC)) return true;
        return !Arrays.equals(Arrays.copyOfRange(stored, FILE_MAGIC.length, FILE_MAGIC.length + KEY_ID), primaryId);
    }
}
