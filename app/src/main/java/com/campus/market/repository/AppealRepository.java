package com.campus.market.repository;
import com.campus.market.domain.Appeal;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.*;
import jakarta.persistence.LockModeType;
public interface AppealRepository extends JpaRepository<Appeal,Long> {
 Optional<Appeal> findByReportId(Long report);
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select a from Appeal a where a.id=:id") Optional<Appeal> lockById(@Param("id") Long id);
 Page<Appeal> findByStatusOrderByCreatedAtAscIdAsc(String status,Pageable page);
}
