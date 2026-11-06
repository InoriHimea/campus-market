package com.campus.market.repository;

import com.campus.market.domain.AuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/**
 * 审计仓库刻意只继承标记接口 Repository，只暴露 save 与分页查询：
 * 没有 delete、没有按 id 修改的入口，代码层面不可能误删审计记录。
 */
public interface AuditLogRepository extends Repository<AuditLog, Long> {

    AuditLog save(AuditLog log);

    Page<AuditLog> findAllByOrderByCreatedAtDescIdDesc(Pageable pageable);

    long count();
}
