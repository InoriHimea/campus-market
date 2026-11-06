package com.campus.market.web.dto;

import com.campus.market.domain.Appointment;
import java.time.LocalDateTime;

public record AppointmentDto(Long id, Long orderId, Long pointId, String pointName,
                             LocalDateTime scheduledAt, Appointment.Status status, Long proposerId) {
    public static AppointmentDto of(Appointment appointment) {
        return new AppointmentDto(appointment.getId(), appointment.getOrder().getId(),
                appointment.getPoint().getId(), appointment.getPoint().getName(),
                appointment.getScheduledAt(), appointment.getStatus(), appointment.getProposer().getId());
    }
}
