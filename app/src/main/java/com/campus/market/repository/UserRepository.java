package com.campus.market.repository;

import com.campus.market.domain.Role;
import com.campus.market.domain.User;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {
    // Serialize user aggregates without blocking FK KEY SHARE locks taken by chat/order inserts.
    @org.springframework.data.jpa.repository.Query(value = "select * from users where id = :id for no key update", nativeQuery = true)
    Optional<User> lockById(@org.springframework.data.repository.query.Param("id") Long id);

    // A stable existing row serializes role changes even after its owner is demoted.
    @org.springframework.data.jpa.repository.Query(value = "select * from users order by id limit 1 for no key update", nativeQuery = true)
    Optional<User> lockAdministration();

    long countByAdminRoleAndEnabledTrue(com.campus.market.domain.AdminRole adminRole);

    Optional<User> findByUsername(String username);

    boolean existsByUsername(String username);

    long countByRole(Role role);
}
