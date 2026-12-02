package com.intelligentallocator.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RateLimiterTest {
    private static final long SECOND = 1_000_000_000L;

    @Test
    void allowsTheBudgetThenAsksToWait() {
        RateLimiter limiter = new RateLimiter();
        long t = 5 * SECOND;
        for (int i = 0; i < 3; i++) assertEquals(0, limiter.allow("match", 1, 3, t + i * SECOND));
        int wait = limiter.allow("match", 1, 3, t + 3 * SECOND);
        assertTrue(wait >= 1 && wait <= 60, "wait was " + wait);
    }

    @Test
    void theWindowSlidesAndBudgetsAreSeparatePerAccountAndBucket() {
        RateLimiter limiter = new RateLimiter();
        long t = 10 * SECOND;
        assertEquals(0, limiter.allow("match", 1, 1, t));
        assertTrue(limiter.allow("match", 1, 1, t + SECOND) > 0);
        assertEquals(0, limiter.allow("match", 2, 1, t + SECOND));          // another account
        assertEquals(0, limiter.allow("upload", 1, 1, t + SECOND));         // another bucket
        assertEquals(0, limiter.allow("match", 1, 1, t + 61 * SECOND));     // a minute later
    }
}
