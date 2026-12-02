package com.intelligentallocator.service;

import com.intelligentallocator.config.AppProperties;
import com.intelligentallocator.domain.RefreshToken;
import com.intelligentallocator.domain.User;
import com.intelligentallocator.dto.AuthDtos.TokenOut;
import com.intelligentallocator.repository.RefreshTokenRepository;
import com.intelligentallocator.security.JwtService;
import com.intelligentallocator.util.Hashes;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.springframework.stereotype.Service;

/** Issues a JWT access token plus an opaque, single-use refresh token (stored only as a hash), and ends sessions. */
@Service
public class TokenService {
    private final JwtService jwt;
    private final RefreshTokenRepository refreshTokens;
    private final AppProperties props;

    public TokenService(JwtService jwt, RefreshTokenRepository refreshTokens, AppProperties props) {
        this.jwt = jwt;
        this.refreshTokens = refreshTokens;
        this.props = props;
    }

    public TokenOut issue(User user) {
        String access = jwt.createAccessToken(user);
        String raw = Hashes.randomToken(48);
        RefreshToken row = new RefreshToken();
        row.setUserId(user.getId());
        row.setTokenHash(Hashes.sha256(raw));
        row.setExpiresAt(LocalDateTime.now(ZoneOffset.UTC).plusDays(props.jwt().refreshDays()));
        refreshTokens.save(row);
        return TokenOut.of(access, raw, jwt.accessSeconds());
    }

    /**
     * Signs the person out everywhere: old access tokens stop working at once (version bump) and refresh tokens are DELETED, not flagged -
     * a flagged token presented again is treated as theft and would end every session, including the one the person just opened.
     */
    public void endAllSessions(User user) {
        user.setTokenVersion(user.getTokenVersion() + 1);
        refreshTokens.deleteAllOf(user.getId());
    }
}
