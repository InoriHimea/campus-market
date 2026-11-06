package com.campus.market.repository;

import com.campus.market.domain.Favorite;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FavoriteRepository extends JpaRepository<Favorite, Long> {
    Optional<Favorite> findByUserIdAndItemId(Long userId, Long itemId);

    boolean existsByUserIdAndItemId(Long userId, Long itemId);

    List<Favorite> findByUserIdOrderByCreatedAtDesc(Long userId);

    long countByItemId(Long itemId);
}
