package com.intelligentallocator.security;

import com.intelligentallocator.domain.User;
import com.intelligentallocator.repository.UserRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Reads "Authorization: Bearer ...", checks the signature, then checks the account in the database: unknown, deactivated, or signed out
 * everywhere since the token was issued (token version) all mean "not authenticated" at once, without a revocation list.
 */
@Component
public class JwtAuthFilter extends OncePerRequestFilter {
    private final JwtService jwt;
    private final UserRepository users;

    public JwtAuthFilter(JwtService jwt, UserRepository users) {
        this.jwt = jwt;
        this.users = users;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            try {
                Claims claims = jwt.parseAccessToken(header.substring(7).trim());
                User user = users.findById(Long.parseLong(claims.getSubject())).orElse(null);
                Integer version = claims.get("ver", Integer.class);
                if (user != null && user.isActive() && version != null && version == user.getTokenVersion()) {
                    var auth = new UsernamePasswordAuthenticationToken(AuthUser.of(user), null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
                    SecurityContextHolder.getContext().setAuthentication(auth);
                }
            } catch (JwtException | IllegalArgumentException ignored) {
                // no authentication is set; protected endpoints answer 401
            }
        }
        chain.doFilter(request, response);
    }
}
