package com.campus.market;

import static org.assertj.core.api.Assertions.*;

import com.campus.market.domain.*;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

class CreditTest extends AbstractIntegrationTest {
    private User seller, buyer;
    private int sequence;

    private TradeOrder order() {
        if (seller == null) { seller = newUser("creditseller"); buyer = newUser("creditbuyer"); }
        int n = ++sequence;
        return place(buyer.getId(), onSaleItem(seller, newCategory("信用分类" + n), "信用商品" + n, "20").getId());
    }

    private long events(Long user, String reason) {
        return jdbc.queryForObject("select count(*) from credit_events where user_id=? and reason_code=?", Long.class, user, reason);
    }

    private int delta(Long user) {
        return jdbc.queryForObject("select coalesce(sum(delta),0) from credit_events where user_id=?", Integer.class, user);
    }

    private void cancel() { TradeOrder o = order(); orderService.cancel(buyer.getId(), o.getId()); }
    private TradeOrder complete() {
        TradeOrder o = order(); orderService.pay(buyer.getId(), o.getId()); orderService.confirm(buyer.getId(), o.getId()); return o;
    }

    @Test void completionAwardsBothParticipantsOnceAndEventsAreImmutable() {
        TradeOrder o = complete();
        assertThat(events(buyer.getId(), "ORDER_COMPLETED")).isEqualTo(1);
        assertThat(events(seller.getId(), "ORDER_COMPLETED")).isEqualTo(1);
        assertThat(delta(buyer.getId())).isEqualTo(1);
        assertThat(delta(seller.getId())).isEqualTo(1);
        assertThatThrownBy(() -> orderService.confirm(buyer.getId(), o.getId())).isInstanceOf(RuntimeException.class);
        assertThat(events(buyer.getId(), "ORDER_COMPLETED")).isEqualTo(1);
        assertThat(events(seller.getId(), "ORDER_COMPLETED")).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.update("update credit_events set delta=100 where user_id=?", buyer.getId())).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("delete from credit_events where user_id=?", buyer.getId())).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("insert into credit_events(user_id,delta,reason_code,ref_id,created_at) values (?,1,'ORDER_COMPLETED',?,localtimestamp)", buyer.getId(), o.getId())).isInstanceOf(DataAccessException.class);
        assertThat(delta(buyer.getId())).isEqualTo(1);
    }

    @Test void everyThirdManualCancellationPenalizesOnlyBuyerAndCompletionResetsStreak() {
        cancel(); cancel();
        assertThat(events(buyer.getId(), "CANCELLATION_STREAK")).isZero();
        complete();
        cancel(); cancel();
        assertThat(events(buyer.getId(), "CANCELLATION_STREAK")).isZero();
        cancel();
        assertThat(events(buyer.getId(), "CANCELLATION_STREAK")).isEqualTo(1);
        assertThat(delta(buyer.getId())).isEqualTo(-4);
        cancel(); cancel(); cancel();
        assertThat(events(buyer.getId(), "CANCELLATION_STREAK")).isEqualTo(2);
        assertThat(events(buyer.getId(), "ORDER_CANCELLED")).isEqualTo(8);
        assertThat(events(seller.getId(), "ORDER_CANCELLED")).isZero();
        assertThat(delta(seller.getId())).isEqualTo(1);
    }

    @Test void expiredOrdersAndRefundsNeitherCountNorResetManualCancellationStreak() {
        cancel(); cancel();
        TradeOrder expired = order();
        jdbc.update("update orders set created_at=now()-interval '2 days' where id=?", expired.getId());
        assertThat(expiryService.expireDueOrders()).isEqualTo(1);
        TradeOrder refunded = order();
        orderService.pay(buyer.getId(), refunded.getId());
        orderService.refund(seller.getId(), refunded.getId());
        assertThat(jdbc.queryForObject("select count(*) from credit_events where ref_id in (?,?)", Long.class, expired.getId(), refunded.getId())).isZero();
        cancel();
        assertThat(events(buyer.getId(), "CANCELLATION_STREAK")).isEqualTo(1);
        assertThat(events(buyer.getId(), "ORDER_CANCELLED")).isEqualTo(3);
        assertThat(delta(buyer.getId())).isEqualTo(-5);
        assertThat(delta(seller.getId())).isZero();
    }
}
