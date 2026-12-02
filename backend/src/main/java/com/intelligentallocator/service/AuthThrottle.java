package com.intelligentallocator.service;

import com.intelligentallocator.domain.AuthAttempt;
import com.intelligentallocator.repository.AuthAttemptRepository;
import com.intelligentallocator.util.ClientInfo;
import com.intelligentallocator.util.Hashes;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Brute-force and spam protection kept in the database (table auth_attempts), so the limit holds across restarts and across several
 * instances. Each call commits on its own: a failed sign-in must stay counted even though the request itself ends in an error.
 */
@Service
public class AuthThrottle {
    public static final int MAX_FAILURES = 8;                          // wrong passwords per email + client ...
    public static final Duration WINDOW = Duration.ofMinutes(10);
    public static final int MAX_ACCOUNT_FAILURES = 30;                 // ... and per email from ANY address: stops a botnet rotating addresses
    public static final Duration ACCOUNT_WINDOW = Duration.ofHours(1);
    public static final int MAX_REGISTRATIONS = 20;                    // new accounts per client ...
    public static final Duration REGISTER_WINDOW = Duration.ofHours(1);
    public static final int MAX_RESET_REQUESTS = 5;
    public static final Duration RESET_WINDOW = Duration.ofHours(1);

    private final AuthAttemptRepository repo;

    public AuthThrottle(AuthAttemptRepository repo) { this.repo = repo; }

    public static String key(String kind, String email) {
        return Hashes.sha256(kind + "|" + (email == null ? "" : email) + "|" + ClientInfo.ip());
    }

    public static String accountKey(String email) { return Hashes.sha256("login-account|" + (email == null ? "" : email)); }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public long attempts(String key, Duration window) {
        LocalDateTime cutoff = LocalDateTime.now(ZoneOffset.UTC).minus(window);
        return repo.countSince(key, cutoff);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String key) {
        AuthAttempt a = new AuthAttempt();
        a.setAttemptKey(key);
        repo.save(a);
        if (Hashes.randomInt(50) == 0) repo.pruneBefore(LocalDateTime.now(ZoneOffset.UTC).minusDays(1));   // occasional global prune
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void clear(String key) { repo.deleteByKey(key); }
}
