package com.intelligentallocator.web;

import com.intelligentallocator.exception.ApiException;

/** Range checks for query parameters. Answers 422 with the parameter name, like every other validation error. */
final class Q {
    private Q() {}

    static int range(String name, int value, int min, int max) {
        if (value < min || value > max) throw ApiException.unprocessable(name + ": must be between " + min + " and " + max);
        return value;
    }

    static String maxLen(String name, String value, int max) {
        if (value != null && value.length() > max) throw ApiException.unprocessable(name + ": must be at most " + max + " characters");
        return value;
    }
}
