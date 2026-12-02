package com.intelligentallocator.security;

import com.intelligentallocator.domain.Role;
import com.intelligentallocator.domain.User;

/** The signed-in person as the controllers see them (set by {@link JwtAuthFilter}). */
public record AuthUser(Long id, String email, String fullName, Role role, String company) {
    public static AuthUser of(User u) { return new AuthUser(u.getId(), u.getEmail(), u.getFullName(), u.getRole(), u.getCompany()); }
    public boolean isEmployee() { return role == Role.EMPLOYEE; }
    public boolean isEmployer() { return role == Role.EMPLOYER; }
}
