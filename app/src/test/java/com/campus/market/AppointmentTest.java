package com.campus.market;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.*;
import com.campus.market.repository.AppointmentRepository;
import com.campus.market.service.*;
import java.time.*;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@Import(AppointmentTest.TimeConfig.class)
class AppointmentTest extends AbstractIntegrationTest {
    @Autowired AppointmentService appointments;
    @Autowired AppointmentRepository appointmentRepo;
    @Autowired MockMvc mvc;
    @Autowired TestClock clock;
    User seller, buyer, outsider;
    TradeOrder order;
    Long pointId;
    LocalDateTime future;

    @TestConfiguration
    static class TimeConfig {
        @Bean @Primary TestClock appointmentClock() { return new TestClock(); }
    }

    static class TestClock extends Clock {
        volatile Instant value = Instant.parse("2026-11-05T02:00:00Z");
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(value, zone); }
        public Instant instant() { return value; }
    }

    @BeforeEach
    void prepare() {
        clock.value = Instant.parse("2026-11-05T02:00:00Z");
        seller = newUser("seller");
        buyer = newUser("buyer");
        outsider = newUser("outsider");
        order = place(buyer.getId(), onSaleItem(seller, newCategory("面交"), "书桌", "30.00").getId());
        pointId = meetupService.listEnabled().get(0).getId();
        future = LocalDateTime.of(2026, 11, 5, 11, 0);
    }

    @Test
    void lifecycleReusesOneRowAndNotifiesCounterparty() {
        orderService.pay(buyer.getId(), order.getId());
        assertThat(appointments.get(buyer.getId(), order.getId())).isNull();
        var proposed = appointments.propose(buyer.getId(), order.getId(), pointId, future);
        assertThat(proposed.status()).isEqualTo(Appointment.Status.PROPOSED);
        assertThat(proposed.proposerId()).isEqualTo(buyer.getId());
        assertThat(proposed.pointName()).isEqualTo(meetupRepo.findById(pointId).orElseThrow().getName());
        assertThatThrownBy(() -> appointments.confirm(buyer.getId(), order.getId())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> appointments.propose(seller.getId(), order.getId(), pointId, future)).isInstanceOf(BusinessException.class);
        assertThat(appointments.confirm(seller.getId(), order.getId()).status()).isEqualTo(Appointment.Status.CONFIRMED);
        assertThatThrownBy(() -> appointments.confirm(seller.getId(), order.getId())).isInstanceOf(BusinessException.class);
        assertThat(appointments.cancel(buyer.getId(), order.getId()).status()).isEqualTo(Appointment.Status.CANCELLED);
        assertThatThrownBy(() -> appointments.confirm(seller.getId(), order.getId())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> appointments.cancel(seller.getId(), order.getId())).isInstanceOf(BusinessException.class);
        var replacement = appointments.propose(seller.getId(), order.getId(), pointId, future.plusHours(1));
        assertThat(replacement.id()).isEqualTo(proposed.id());
        assertThat(replacement.proposerId()).isEqualTo(seller.getId());
        assertThat(appointmentRepo.count()).isEqualTo(1);
        assertThat(appointments.confirm(buyer.getId(), order.getId()).status()).isEqualTo(Appointment.Status.CONFIRMED);
        appointments.cancel(seller.getId(), order.getId());
        assertThat(jdbc.queryForObject("select count(*) from notifications where type = 'SYSTEM' and link like '/my/orders?tab=%'", Long.class)).isEqualTo(6);
        assertThat(jdbc.queryForObject("select count(*) from notifications where user_id = ? and type = 'SYSTEM' and link = '/my/orders?tab=sell'", Long.class, seller.getId())).isEqualTo(3);
        assertThat(jdbc.queryForObject("select count(*) from messages where kind = 'SYSTEM'", Long.class)).isEqualTo(6);
    }

    @Test
    void enabledPointAndFutureTimeAreRecheckedOnConfirmation() {
        orderService.pay(buyer.getId(), order.getId());
        LocalDateTime now = future.minusHours(1);
        for (LocalDateTime invalid : List.of(now, now.minusSeconds(1))) {
            assertThatThrownBy(() -> appointments.propose(buyer.getId(), order.getId(), pointId, invalid)).isInstanceOf(BusinessException.class);
        }
        meetupService.setEnabled(pointId, false);
        assertThatThrownBy(() -> appointments.propose(buyer.getId(), order.getId(), pointId, future)).isInstanceOf(BusinessException.class);
        meetupService.setEnabled(pointId, true);
        appointments.propose(buyer.getId(), order.getId(), pointId, future);
        meetupService.setEnabled(pointId, false);
        assertThatThrownBy(() -> appointments.confirm(seller.getId(), order.getId())).isInstanceOf(BusinessException.class);
        meetupService.setEnabled(pointId, true);
        clock.value = future.atZone(ZoneId.of("Asia/Shanghai")).toInstant();
        assertThatThrownBy(() -> appointments.confirm(seller.getId(), order.getId())).isInstanceOf(BusinessException.class);
        assertThat(appointments.get(buyer.getId(), order.getId()).status()).isEqualTo(Appointment.Status.PROPOSED);
        appointments.cancel(seller.getId(), order.getId());
    }

    @Test
    void onlyParticipantsCanReadOrMutateAndOnlyPaidOrdersCanAct() {
        assertThatThrownBy(() -> appointments.get(outsider.getId(), order.getId())).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> appointments.propose(buyer.getId(), order.getId(), pointId, future)).isInstanceOf(BusinessException.class);
        orderService.pay(buyer.getId(), order.getId());
        appointments.propose(buyer.getId(), order.getId(), pointId, future);
        assertThatThrownBy(() -> appointments.propose(outsider.getId(), order.getId(), pointId, future)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> appointments.confirm(outsider.getId(), order.getId())).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> appointments.cancel(outsider.getId(), order.getId())).isInstanceOf(ForbiddenException.class);
        orderService.confirm(buyer.getId(), order.getId());
        assertNoActions();
        assertThat(appointments.get(seller.getId(), order.getId()).status()).isEqualTo(Appointment.Status.PROPOSED);
    }

    @Test
    void refundedAndCancelledOrdersPreventActions() {
        orderService.pay(buyer.getId(), order.getId());
        appointments.propose(seller.getId(), order.getId(), pointId, future);
        orderService.refund(seller.getId(), order.getId());
        assertNoActions();
        TradeOrder pending = place(buyer.getId(), onSaleItem(seller, newCategory("其他"), "台灯", "20.00").getId());
        orderService.cancel(buyer.getId(), pending.getId());
        assertThatThrownBy(() -> appointments.propose(buyer.getId(), pending.getId(), pointId, future)).isInstanceOf(BusinessException.class);
    }

    private void assertNoActions() {
        assertThatThrownBy(() -> appointments.propose(buyer.getId(), order.getId(), pointId, future)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> appointments.confirm(seller.getId(), order.getId())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> appointments.cancel(buyer.getId(), order.getId())).isInstanceOf(BusinessException.class);
    }

    @Test
    void concurrentProposalsSerializeOnOrderRow() throws Exception {
        orderService.pay(buyer.getId(), order.getId());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<Boolean> propose = () -> {
                start.await();
                try {
                    appointments.propose(buyer.getId(), order.getId(), pointId, future);
                    return true;
                } catch (BusinessException expected) {
                    return false;
                }
            };
            Future<Boolean> a = pool.submit(propose), b = pool.submit(propose);
            start.countDown();
            assertThat(List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);
            assertThat(appointmentRepo.count()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void apiReturnsJsonNullDtoAndParticipantErrors() throws Exception {
        String path = "/api/orders/" + order.getId() + "/appointment";
        mvc.perform(get(path).with(user(new AppUserDetails(buyer))))
                .andExpect(status().isOk()).andExpect(content().string("null"));
        mvc.perform(get(path).with(user(new AppUserDetails(outsider)))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf()).with(user(new AppUserDetails(buyer)))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        orderService.pay(buyer.getId(), order.getId());
        mvc.perform(post(path).with(csrf()).with(user(new AppUserDetails(buyer)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pointId\":" + pointId + ",\"scheduledAt\":\"" + future + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(order.getId()))
                .andExpect(jsonPath("$.pointId").value(pointId)).andExpect(jsonPath("$.pointName").isString())
                .andExpect(jsonPath("$.scheduledAt").isString()).andExpect(jsonPath("$.status").value("PROPOSED"))
                .andExpect(jsonPath("$.proposerId").value(buyer.getId()));
        mvc.perform(post(path + "/confirm").with(csrf()).with(user(new AppUserDetails(buyer))))
                .andExpect(status().isConflict());
        mvc.perform(post(path + "/confirm").with(csrf()).with(user(new AppUserDetails(seller))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
        mvc.perform(post(path + "/cancel").with(csrf()).with(user(new AppUserDetails(seller))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
    }
}
