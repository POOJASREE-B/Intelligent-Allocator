package com.intelligentallocator.repository;

import com.intelligentallocator.domain.Role;
import com.intelligentallocator.domain.User;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface UserRepository extends JpaRepository<User, Long>, JpaSpecificationExecutor<User> {
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
    long countByRole(Role role);
    long countByActiveFalse();
    long countByCreatedAtGreaterThanEqual(LocalDateTime since);
    long countByRoleAndActiveTrueAndIdNot(Role role, Long id);
}
