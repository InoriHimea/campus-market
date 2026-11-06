package com.campus.market.service;

import com.campus.market.config.AppProperties;
import com.campus.market.domain.LoginAttempt;
import com.campus.market.repository.LoginAttemptRepository;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 登录失败节流：同一用户名连续失败 N 次后锁定一段时间，锁定期内即使密码正确也拒绝。
 * 状态存数据库而不是内存，应用重启或多实例部署都不会丢失；按用户名而不是按 IP 计数，
 * 因为校园网内大量用户共用出口地址，按 IP 会误伤。代价是攻击者可以故意输错来锁定他人账号，
 * 所以锁定是有时限的自动解除，而不是永久禁用。
 */
@Service
public class LoginThrottleService {

    private final LoginAttemptRepository attempts;
    private final AppProperties props;

    public LoginThrottleService(LoginAttemptRepository attempts, AppProperties props) {
        this.attempts = attempts;
        this.props = props;
    }

    /** 当前是否处于锁定期。 */
    @Transactional(readOnly = true)
    public boolean isLocked(String username) {
        return attempts.findById(username)
                .map(a -> a.getLockedUntil() != null && a.getLockedUntil().isAfter(LocalDateTime.now()))
                .orElse(false);
    }

    /** 记录一次失败。独立事务：不能被外层回滚吞掉。达到上限时设置锁定截止时间并把计数清零。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(String username) {
        attempts.insertIfAbsent(username);
        LoginAttempt a = attempts.findForUpdate(username).orElseThrow();
        LocalDateTime now = LocalDateTime.now();
        if (a.getLockedUntil() != null && a.getLockedUntil().isAfter(now)) {
            return; // 已在锁定期：不延长，避免攻击者通过持续尝试把受害者永久锁住
        }
        int n = a.getFailures() + 1;
        if (n >= props.getLogin().getMaxFailures()) {
            a.setLockedUntil(now.plus(props.getLogin().getLockDuration()));
            a.setFailures(0);
        } else {
            a.setFailures(n);
        }
        a.touch(now);
    }

    /** 登录成功：清除该用户名的失败记录。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordSuccess(String username) {
        attempts.deleteById(username);
    }
}
