package com.campus.market.repository;

import com.campus.market.domain.PriceOffer;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface PriceOfferRepository extends JpaRepository<PriceOffer, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PriceOffer o where o.id = :id")
    Optional<PriceOffer> lockById(@Param("id") Long id);

    List<PriceOffer> findByItemIdOrderByCreatedAtDesc(Long itemId);
    List<PriceOffer> findByItemIdAndBuyerIdOrderByCreatedAtDesc(Long itemId, Long buyerId);
    List<PriceOffer> findByBuyerIdOrderByCreatedAtDesc(Long buyerId);
    List<PriceOffer> findByItemSellerIdOrderByCreatedAtDesc(Long sellerId);

    @Modifying(flushAutomatically = true)
    @Query("update PriceOffer o set o.status = :expired "
            + "where o.item.id = :itemId and o.status = :pending")
    int expirePendingForItem(@Param("itemId") Long itemId,
                            @Param("pending") PriceOffer.Status pending, @Param("expired") PriceOffer.Status expired);
    @Modifying(flushAutomatically = true)
    @Query("update PriceOffer o set o.status = :expired "
            + "where o.status = :pending and o.expiresAt <= :now "
            + "and (o.buyer.id = :viewerId or o.item.seller.id = :viewerId)")
    int expireVisible(@Param("viewerId") Long viewerId, @Param("now") LocalDateTime now,
                      @Param("pending") PriceOffer.Status pending, @Param("expired") PriceOffer.Status expired);
}
