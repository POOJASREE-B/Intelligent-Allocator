package com.intelligentallocator.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Stateless JWT security. URL rules separate "public" from "signed in" and fence off whole role areas; the finer rules (and the plan routes shared by
 * both roles) are declared on each controller method with @PreAuthorize, next to the code they protect. Both layers must agree.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, JwtAuthFilter jwtFilter, ObjectMapper mapper) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)            // no cookies are used: the bearer token is not sent by the browser on its own
            .cors(Customizer.withDefaults())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                .requestMatchers("/api/auth/register", "/api/auth/login", "/api/auth/refresh", "/api/auth/logout",
                    "/api/auth/forgot-password", "/api/auth/reset-password", "/api/health").permitAll()
                .requestMatchers("/actuator/health/**", "/actuator/info", "/docs/**", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                // Role rules at the URL level too, so a wrong-role caller is refused BEFORE the request body is read or validated (method-level
                // @PreAuthorize only runs after argument binding, which would answer 400/422 to a body it should never have looked at).
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                .requestMatchers("/api/me/**").hasRole("EMPLOYEE")
                .requestMatchers("/api/employees/**", "/api/problems/**", "/api/matching/**", "/api/employer/**", "/api/plans/**").hasRole("EMPLOYER")
                .requestMatchers("/api/analytics/**").hasAnyRole("EMPLOYER", "ADMIN")
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/allocations").hasRole("EMPLOYER")
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/allocations/*/cancel", "/api/allocations/*/complete").hasRole("EMPLOYER")
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/allocations/*/weeks/propose", "/api/allocations/*/weeks/goals").hasRole("EMPLOYER")
                .requestMatchers(org.springframework.http.HttpMethod.PATCH, "/api/allocations/*/weeks/goals/*").hasRole("EMPLOYER")
                .requestMatchers(org.springframework.http.HttpMethod.DELETE, "/api/allocations/*/weeks/goals/*").hasRole("EMPLOYER")
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/allocations/*/weeks/propose-tasks", "/api/allocations/*/plan/extra").hasRole("EMPLOYEE")
                .requestMatchers("/api/**").authenticated()
                .anyRequest().denyAll())
            .exceptionHandling(e -> e
                .authenticationEntryPoint((req, res, ex) -> writeJson(mapper, res, 401, "Not authenticated"))
                .accessDeniedHandler((req, res, ex) -> writeJson(mapper, res, 403, "Your account type cannot do this.")))
            .headers(h -> h.contentTypeOptions(Customizer.withDefaults()).frameOptions(f -> f.deny())
                .referrerPolicy(r -> r.policy(org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)))
            .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /** Argon2id, the current OWASP first choice for password hashing. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    private static void writeJson(ObjectMapper mapper, jakarta.servlet.http.HttpServletResponse res, int status, String detail) throws java.io.IOException {
        res.setStatus(status);
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        if (status == 401) res.setHeader("WWW-Authenticate", "Bearer");
        mapper.writeValue(res.getOutputStream(), Map.of("detail", detail));
    }
}
