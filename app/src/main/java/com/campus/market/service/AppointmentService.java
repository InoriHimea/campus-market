package com.campus.market.service;

import com.campus.market.domain.Appointment;
import com.campus.market.domain.MeetupPoint;
import com.campus.market.domain.OrderStatus;
import com.campus.market.domain.TradeOrder;
import com.campus.market.domain.User;
import com.campus.market.repository.AppointmentRepository;
import com.campus.market.repository.OrderRepository;
import com.campus.market.web.dto.AppointmentDto;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class AppointmentService {
    private final AppointmentRepository appointments;
    private final OrderRepository orders;
    private final MeetupService meetups;
    private final TradingEvents events;
    private final ChatService chat;
    private final Clock clock;

    public AppointmentService(AppointmentRepository appointments, OrderRepository orders, MeetupService meetups,
                              TradingEvents events, ChatService chat, Clock clock) {
        this.appointments = appointments;
        this.orders = orders;
        this.meetups = meetups;
        this.events = events;
        this.chat = chat;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AppointmentDto get(Long userId, Long orderId) {
        TradeOrder order = orders.findById(orderId).orElseThrow(() -> new BusinessException("订单不存在"));
        requireParticipant(order, userId);
        return appointments.findByOrderId(orderId).map(AppointmentDto::of).orElse(null);
    }

    public AppointmentDto propose(Long userId, Long orderId, Long pointId, LocalDateTime scheduledAt) {
        TradeOrder order = lockPaidOrder(userId, orderId);
        Appointment appointment = appointments.findByOrderId(orderId).orElse(null);
        if (appointment != null && appointment.getStatus() != Appointment.Status.CANCELLED) {
            throw new BusinessException("请先取消当前面交约定再重新提议");
        }
        MeetupPoint point = meetups.requireEnabled(pointId);
        requireFuture(scheduledAt);
        User proposer = order.getBuyer().getId().equals(userId) ? order.getBuyer() : order.getSeller();
        if (appointment == null) {
            appointment = new Appointment(order, point, scheduledAt, proposer);
        } else {
            appointment.propose(point, scheduledAt, proposer);
        }
        appointment = appointments.save(appointment);
        announce(order, userId, "APPOINTMENT_PROPOSED", "已提议面交：" + point.getName() + "，" + scheduledAt);
        return AppointmentDto.of(appointment);
    }

    public AppointmentDto confirm(Long userId, Long orderId) {
        TradeOrder order = lockPaidOrder(userId, orderId);
        Appointment appointment = requireAppointment(orderId);
        if (appointment.getStatus() != Appointment.Status.PROPOSED) {
            throw new BusinessException("只有待确认的面交约定可以确认");
        }
        if (appointment.getProposer().getId().equals(userId)) {
            throw new BusinessException("不能确认自己提议的面交约定");
        }
        meetups.requireEnabled(appointment.getPoint().getId());
        requireFuture(appointment.getScheduledAt());
        appointment.confirm();
        announce(order, userId, "APPOINTMENT_CONFIRMED", "已确认面交约定");
        return AppointmentDto.of(appointment);
    }

    public AppointmentDto cancel(Long userId, Long orderId) {
        TradeOrder order = lockPaidOrder(userId, orderId);
        Appointment appointment = requireAppointment(orderId);
        if (appointment.getStatus() == Appointment.Status.CANCELLED) {
            throw new BusinessException("面交约定已取消");
        }
        appointment.cancel();
        announce(order, userId, "APPOINTMENT_CANCELLED", "已取消面交约定");
        return AppointmentDto.of(appointment);
    }

    private TradeOrder lockPaidOrder(Long userId, Long orderId) {
        TradeOrder order = orders.lockById(orderId).orElseThrow(() -> new BusinessException("订单不存在"));
        requireParticipant(order, userId);
        if (order.getStatus() != OrderStatus.PAID) {
            throw new BusinessException("仅已付款且未结束的订单可以操作面交约定");
        }
        return order;
    }

    private void requireParticipant(TradeOrder order, Long userId) {
        if (userId == null || (!order.getBuyer().getId().equals(userId) && !order.getSeller().getId().equals(userId))) {
            throw new ForbiddenException("not-order-participant", "只有订单买卖双方可以查看或操作面交约定");
        }
    }

    private Appointment requireAppointment(Long orderId) {
        return appointments.findByOrderId(orderId).orElseThrow(() -> new BusinessException("尚未提议面交约定"));
    }

    private void requireFuture(LocalDateTime scheduledAt) {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Shanghai"));
        if (scheduledAt == null || !scheduledAt.isAfter(now)) {
            throw new BusinessException("面交时间必须晚于当前时间");
        }
    }

    private void announce(TradeOrder order, Long actorId, String type, String content) {
        Long recipient = order.getBuyer().getId().equals(actorId) ? order.getSeller().getId() : order.getBuyer().getId();
        events.changed(recipient, type, "/my/orders?tab=" + (order.getBuyer().getId().equals(recipient) ? "buy" : "sell"));
        chat.system(order.getItem().getId(), order.getBuyer().getId(), content);
    }
}
