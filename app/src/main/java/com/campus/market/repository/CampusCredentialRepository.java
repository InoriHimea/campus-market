package com.campus.market.repository;

import com.campus.market.domain.CampusCredential;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CampusCredentialRepository extends JpaRepository<CampusCredential, Long> {

    Optional<CampusCredential> findByUserId(Long userId);

    boolean existsByKindAndValueHash(CampusCredential.Kind kind, String valueHash);
}
