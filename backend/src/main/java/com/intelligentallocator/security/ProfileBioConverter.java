package com.intelligentallocator.security;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.springframework.stereotype.Component;

/** Stores a String attribute as "enc:v1:..." ciphertext bound to its own column ({@link Vault#CTX_PROFILE_BIO}) and reads it back as plain text. */
@Component
@Converter
public class ProfileBioConverter implements AttributeConverter<String, String> {
    private final Vault vault;

    public ProfileBioConverter(Vault vault) { this.vault = vault; }

    @Override public String convertToDatabaseColumn(String attribute) { return vault.encryptText(attribute, Vault.CTX_PROFILE_BIO); }
    @Override public String convertToEntityAttribute(String dbData) { return vault.decryptText(dbData, Vault.CTX_PROFILE_BIO); }
}
