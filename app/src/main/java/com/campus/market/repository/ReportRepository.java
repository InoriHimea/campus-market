package com.campus.market.repository;
import com.campus.market.domain.Report;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.*;
import jakarta.persistence.LockModeType;
public interface ReportRepository extends JpaRepository<Report,Long> {
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select r from Report r where r.id=:id") Optional<Report> lockById(@Param("id") Long id);
 boolean existsByReporterIdAndTargetTypeAndTargetId(Long reporter,String type,Long target);
 boolean existsByTargetTypeAndTargetIdAndStatus(String type,Long target,String status);
 List<Report> findByTargetTypeAndTargetId(String type,Long target);
 List<Report> findByReporterIdOrderByCreatedAtDesc(Long user);
 List<Report> findByTargetUserIdAndStatusInOrderByCreatedAtDesc(Long user,Collection<String> statuses);
 @Query("select r from Report r where r.status=:status order by case when r.priority='HIGH' then 0 else 1 end,r.createdAt,r.id") Page<Report> queue(@Param("status") String status,Pageable page);
}
