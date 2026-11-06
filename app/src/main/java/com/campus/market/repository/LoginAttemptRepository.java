package com.campus.market.repository;

import com.campus.market.domain.LoginAttempt;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface LoginAttemptRepository extends JpaRepository<LoginAttempt, String> {

    /** 加悲观写锁读取：并发的失败登录对同一用户名串行累加，不会丢计数。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from LoginAttempt a where a.username = :username")
    Optional<LoginAttempt> findForUpdate(@Param("username") String username);

    /**
     * 首次失败时插入起始行。ON CONFLICT DO NOTHING：两个并发请求同时首次失败时，
     * 只有一个插入成功，另一个无害地跳过，随后都走 findForUpdate 串行累加。
     */
    @org.springframework.data.jpa.repository.Modifying
    @Query(value = "insert into login_attempts (username, failures, updated_at) values (:username, 0, now()) "
            + "on conflict (username) do nothing", nativeQuery = true)
    void insertIfAbsent(@Param("username") String username);
}
