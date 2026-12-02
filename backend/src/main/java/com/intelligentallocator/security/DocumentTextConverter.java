package com.intelligentallocator.security;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.springframework.stereotype.Component;

/** Stores a String attribute as "enc:v1:..." ciphertext bound to its own column ({@link Vault#CTX_DOCUMENT_TEXT}) and reads it back as plain text. */
@Component
@Converter
public class DocumentTextConverter implements AttributeConverter<String, String> {
    private final Vault vault;

    public DocumentTextConverter(Vault vault) { this.vault = vault; }

    @Override public String convertToDatabaseColumn(String attribute) { return vault.encryptText(attribute, Vault.CTX_DOCUMENT_TEXT); }
    @Override public String convertToEntityAttribute(String dbData) { return vault.decryptText(dbData, Vault.CTX_DOCUMENT_TEXT); }
}
