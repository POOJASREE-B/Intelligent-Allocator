package com.intelligentallocator.web;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * A sliding one-minute window per (bucket, account), kept in this process. With several instances the effective limit is instances x the
 * number shown, which is enough to stop one account keeping every instance busy; a shared store (Redis) would make it exact.
 */
@Component
public class RateLimiter {
    private static final long WINDOW_NANOS = 60_000_000_000L;
    private static final int MAX_KEYS = 50_000;

    private record Key(String bucket, long userId) {}

    private final Map<Key, ArrayDeque<Long>> windows = new ConcurrentHashMap<>();

    public void reset() { windows.clear(); }

    /** Records one call and returns 0 when it is allowed, else the seconds until the oldest call leaves the window. */
    public int allow(String bucket, long userId, int perMinute) { return allow(bucket, userId, perMinute, System.nanoTime()); }

    public int allow(String bucket, long userId, int perMinute, long now) {
        if (windows.size() > MAX_KEYS) windows.entrySet().removeIf(e -> { synchronized (e.getValue()) { return e.getValue().isEmpty() || now - e.getValue().peekLast() > WINDOW_NANOS; } });
        ArrayDeque<Long> calls = windows.computeIfAbsent(new Key(bucket, userId), k -> new ArrayDeque<>());
        synchronized (calls) {
            for (Iterator<Long> it = calls.iterator(); it.hasNext() && now - it.next() >= WINDOW_NANOS; ) it.remove();
            if (calls.size() >= perMinute) return (int) Math.max(1, (WINDOW_NANOS - (now - calls.peekFirst())) / 1_000_000_000L);
            calls.addLast(now);
            return 0;
        }
    }
}
