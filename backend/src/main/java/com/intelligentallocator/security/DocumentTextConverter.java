package com.intelligentallocator.security;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Stores a String attribute as "enc:v1:..." ciphertext bound to its own column ({@link Vault#CTX_DOCUMENT_TEXT}) and reads it back as plain text. */
@Component
@Converter
public class DocumentTextConverter implements AttributeConverter<String, String> {
    private static final Logger log = LoggerFactory.getLogger(DocumentTextConverter.class);
    private final Vault vault;

    public DocumentTextConverter(Vault vault) { this.vault = vault; }

    @Override public String convertToDatabaseColumn(String attribute) { return vault.encryptText(attribute, Vault.CTX_DOCUMENT_TEXT); }
    /**
     * A value that does not decrypt (damaged, copied from another column, or sealed with a retired key) is withheld, never returned as plain text and never guessed at.
     * It is logged loudly, and it does not throw: this converter runs for every row a list, a ranking or a summary loads, so one bad row must not turn those into errors for everyone.
     */
    @Override public String convertToEntityAttribute(String dbData) {
        try {
            return vault.decryptText(dbData, Vault.CTX_DOCUMENT_TEXT);
        } catch (Vault.VaultException e) {
            log.error("A stored document text could not be decrypted and is being withheld ({}). Check for tampering or a missing key.", e.getMessage());
            return "";
        }
    }
}
