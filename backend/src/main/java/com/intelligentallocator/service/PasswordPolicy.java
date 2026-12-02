package com.intelligentallocator.service;

import com.intelligentallocator.exception.ApiException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class PasswordPolicy {
    private PasswordPolicy() {}
    public static final int MIN = 8;
    public static final int MAX = 128;
    private static final Pattern UPPER = Pattern.compile("[A-Z]");
    private static final Pattern LOWER = Pattern.compile("[a-z]");
    private static final Pattern DIGIT = Pattern.compile("\\d");
    private static final Pattern SYMBOL = Pattern.compile("[^A-Za-z0-9\\s]");

    public static List<String> problems(String password) {
        List<String> p = new ArrayList<>();
        if (password.length() < MIN) p.add("at least " + MIN + " characters");
        if (password.length() > MAX) p.add("at most " + MAX + " characters");
        if (!UPPER.matcher(password).find()) p.add("an uppercase letter");
        if (!LOWER.matcher(password).find()) p.add("a lowercase letter");
        if (!DIGIT.matcher(password).find()) p.add("a digit");
        if (!SYMBOL.matcher(password).find()) p.add("a symbol");
        return p;
    }

    public static void require(String password) {
        List<String> problems = problems(password);
        if (!problems.isEmpty()) throw ApiException.unprocessable("Password needs " + String.join(", ", problems));
    }
}
