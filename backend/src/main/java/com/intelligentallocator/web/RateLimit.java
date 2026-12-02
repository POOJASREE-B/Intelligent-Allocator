package com.intelligentallocator.web;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A per-account request budget for endpoints that cost real CPU or disk (matching, text extraction, uploads). A method-level annotation
 * overrides the class-level one. Sign-in and registration have their own database-backed throttling instead.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface RateLimit {
    String value();
    int perMinute();
}
