package com.campus.market.service;

import com.campus.market.domain.ItemLifecycleLog;
import com.campus.market.repository.ItemLifecycleLogRepository;
import com.campus.market.repository.ItemRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Independent of order expiry: one atomic conditional transition and durable log per item. */
@Service
public class ItemExpiryService {
    private static final Logger log = LoggerFactory.getLogger(ItemExpiryService.class);
    private final ItemRepository items;
    private final ItemLifecycleLogRepository logs;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ItemExpiryService(ItemRepository items, ItemLifecycleLogRepository logs, TransactionTemplate tx, Clock clock) {
        this.items = items;
        this.logs = logs;
        this.tx = tx;
        this.clock = clock;
    }

    public int expireDueItems() {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Shanghai"));
        int expired = 0;
        for (Long id : items.findDueIds(now, PageRequest.of(0, 200))) {
            try {
                if (Boolean.TRUE.equals(tx.execute(status -> {
                    if (items.expire(id, now) == 0) return false;
                    logs.save(new ItemLifecycleLog(id, "EXPIRED", now));
                    return true;
                }))) expired++;
            } catch (RuntimeException e) {
                log.error("商品 {} 自动过期失败，留待下一轮", id, e);
            }
        }
        return expired;
    }

    @Service
    @ConditionalOnProperty(name = "app.item.expire-scan-enabled", havingValue = "true", matchIfMissing = true)
    public static class Scheduler {
        private final ItemExpiryService expiry;
        public Scheduler(ItemExpiryService expiry) { this.expiry = expiry; }
        @Scheduled(fixedDelayString = "${app.item.expire-scan-interval}",
                initialDelayString = "${app.item.expire-scan-interval}")
        public void scan() {
            try { expiry.expireDueItems(); }
            catch (RuntimeException e) { log.error("商品过期扫描失败", e); }
        }
    }
}
