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

    @org.springframework.data.jpa.repository.Query("select f.user.id from Favorite f where f.item.id = :itemId and f.user.id <> :sellerId")
    List<Long> findWatcherIds(@org.springframework.data.repository.query.Param("itemId") Long itemId,
                              @org.springframework.data.repository.query.Param("sellerId") Long sellerId);
}
