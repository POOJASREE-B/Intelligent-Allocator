package com.intelligentallocator.security;

import com.intelligentallocator.config.AppProperties;
import com.intelligentallocator.domain.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Service;

/** HS256 (pinned) access tokens carrying the user id, role and token version. Refresh tokens are opaque and live in the database. */
@Service
public class JwtService {
    public static final String ISSUER = "intelligent-allocator";
    private final AppProperties props;
    private final byte[] secret;
    private final SecretKey key;

    public JwtService(AppProperties props) {
        this.props = props;
        this.secret = resolveSecret(props);
        this.key = Keys.hmacShaKeyFor(secret);
    }

    /** The signing secret (also used to derive the key that seals two-factor secrets). */
    public byte[] secretBytes() { return secret.clone(); }

    public int accessSeconds() { return props.jwt().accessMinutes() * 60; }

    public String createAccessToken(User user) {
        Date now = new Date();
        return Jwts.builder().subject(String.valueOf(user.getId())).issuer(ISSUER)
            .claim("role", user.getRole().name()).claim("type", "access").claim("ver", user.getTokenVersion())
            .issuedAt(now).expiration(new Date(now.getTime() + accessSeconds() * 1000L)).signWith(key, Jwts.SIG.HS256).compact();
    }

    /** @throws JwtException when the token is malformed, expired, forged or not an access token */
    public Claims parseAccessToken(String token) {
        Jws<Claims> jws = Jwts.parser().verifyWith(key).requireIssuer(ISSUER).build().parseSignedClaims(token);
        // Pinned: the algorithm is whatever we issue, not whatever the key size would also allow (an HS512 token is refused).
        if (!"HS256".equals(jws.getHeader().getAlgorithm())) throw new JwtException("unexpected signing algorithm");
        Claims claims = jws.getPayload();
        // A token that never expires must not be usable, even when it is correctly signed.
        if (claims.getExpiration() == null) throw new JwtException("token has no expiry");
        if (!"access".equals(claims.get("type", String.class))) throw new JwtException("not an access token");
        return claims;
    }

    private static byte[] resolveSecret(AppProperties props) {
        String configured = props.jwt().secret() == null ? "" : props.jwt().secret().trim();
        if (!configured.isEmpty()) {
            if (configured.length() < 32) throw new IllegalStateException("JWT_SECRET must be at least 32 characters");
            return configured.getBytes(StandardCharsets.UTF_8);
        }
        try {                         // development convenience: generate one once and keep it on disk
            Path file = Path.of(props.dataDir(), "jwt_secret.txt");
            if (Files.exists(file)) return Files.readString(file).trim().getBytes(StandardCharsets.UTF_8);
            Files.createDirectories(file.getParent());
            byte[] random = new byte[48];
            new SecureRandom().nextBytes(random);
            String generated = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
            Files.writeString(file, generated);
            return generated.getBytes(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create the development JWT secret: " + e.getMessage(), e);
        }
    }
}
