package com.intelligentallocator.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class PasswordPolicyTest {
    @Test
    void acceptsAStrongPassword() { assertThat(PasswordPolicy.problems("Str0ng-Passw0rd!")).isEmpty(); }

    @Test
    void listsEveryMissingRule() {
        List<String> p = PasswordPolicy.problems("abc");
        assertThat(p).anyMatch(s -> s.contains("at least")).anyMatch(s -> s.contains("uppercase")).anyMatch(s -> s.contains("digit")).anyMatch(s -> s.contains("symbol"));
    }

    @Test
    void refusesVeryLongPasswords() { assertThat(PasswordPolicy.problems("Aa1!" + "x".repeat(200))).anyMatch(s -> s.contains("at most")); }
}
