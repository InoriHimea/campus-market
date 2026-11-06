package com.campus.market.repository;

import com.campus.market.domain.SellerApplication;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SellerApplicationRepository extends JpaRepository<SellerApplication, Long> {

    Optional<SellerApplication> findFirstByUserIdAndStatus(Long userId, SellerApplication.Status status);

    List<SellerApplication> findByUserIdOrderByCreatedAtDesc(Long userId);

    Page<SellerApplication> findByStatusOrderByCreatedAtAsc(SellerApplication.Status status, Pageable pageable);

    long countByStatus(SellerApplication.Status status);
}
