package com.campus.market.service;

import com.campus.market.domain.CreditEvent;
import com.campus.market.domain.TradeOrder;
import com.campus.market.domain.User;
import com.campus.market.repository.CreditEventRepository;
import com.campus.market.repository.UserRepository;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class CreditService {
    public record EventDto(Long id, int delta, String reasonCode, Long refId, LocalDateTime createdAt) {}
    public record CreditDto(Long userId, String nickname, long score, List<EventDto> events) {}
    private final CreditEventRepository events;
    private final UserRepository users;
    private final Clock clock;

    public CreditService(CreditEventRepository events, UserRepository users, Clock clock) {
        this.events = events; this.users = users; this.clock = clock;
    }

    /** All multi-user operations take this same ascending lock order before touching orders/items. */
    public void lockUsers(Collection<Long> ids) {
        ids.stream().distinct().sorted().forEach(id -> users.lockById(id)
                .orElseThrow(() -> new BusinessException("用户不存在")));
    }

    /** An immutable event identity makes retries harmless without aborting the transaction. */
    public boolean append(Long userId, int delta, String reasonCode, Long refId) {
        lockUsers(List.of(userId));
        return events.append(userId, delta, reasonCode, refId,
                LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Shanghai"))) == 1;
    }

    public void completed(TradeOrder order) {
        append(order.getBuyer().getId(), 1, "ORDER_COMPLETED", order.getId());
        append(order.getSeller().getId(), 1, "ORDER_COMPLETED", order.getId());
    }

    public void cancelled(TradeOrder order) {
        Long buyer = order.getBuyer().getId();
        if (append(buyer, 0, "ORDER_CANCELLED", order.getId())
                && events.cancellationsSinceBuyerCompletion(buyer) % 3 == 0) {
            append(buyer, -5, "CANCELLATION_STREAK", order.getId());
        }
    }

    @Transactional(readOnly = true)
    public CreditDto score(Long userId) {
        User user = users.findById(userId).orElseThrow(() -> new BusinessException("用户不存在"));
        List<CreditEvent> history = events.findByUserIdOrderByIdDesc(userId);
        long score = 100L + history.stream().mapToLong(CreditEvent::getDelta).sum();
        return new CreditDto(userId, user.getNickname(), score, history.stream().map(e ->
                new EventDto(e.getId(), e.getDelta(), e.getReasonCode(), e.getRefId(), e.getCreatedAt())).toList());
    }
}
