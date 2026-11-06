package com.campus.market.repository;

import com.campus.market.domain.AuditLog;
import java.time.LocalDateTime;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/**
 * 审计仓库刻意只继承标记接口 Repository，只暴露 save 与分页查询：
 * 没有 delete、没有按 id 修改的入口，代码层面不可能误删审计记录。
 */
public interface AuditLogRepository extends Repository<AuditLog, Long> {

    AuditLog save(AuditLog log);

    @Query("""
            select a from AuditLog a
            where (:operatorId is null or a.operatorId = :operatorId)
              and (:action is null or a.action = :action)
              and (cast(:from as timestamp) is null or a.createdAt >= :from)
              and (cast(:to as timestamp) is null or a.createdAt < :to)
            order by a.createdAt desc, a.id desc
            """)
    Page<AuditLog> search(@Param("operatorId") Long operatorId, @Param("action") String action,
                          @Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
                          Pageable pageable);

    long count();
}
