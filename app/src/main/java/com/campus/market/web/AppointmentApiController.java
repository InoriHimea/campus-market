package com.campus.market.web;

import com.campus.market.service.AppointmentService;
import com.campus.market.web.dto.AppointmentDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders/{id:\\d+}/appointment")
public class AppointmentApiController {
    public record ProposeRequest(@NotNull(message = "请选择面交点") Long pointId,
                                 @NotNull(message = "请选择面交时间") LocalDateTime scheduledAt) {}

    private final AppointmentService appointments;

    public AppointmentApiController(AppointmentService appointments) {
        this.appointments = appointments;
    }

    @GetMapping
    public ResponseEntity<?> get(@PathVariable Long id) {
        AppointmentDto appointment = appointments.get(CurrentUser.idOrNull(), id);
        // A null controller return value produces an empty body, not the required JSON null.
        return appointment == null ? ResponseEntity.ok().header("Content-Type", "application/json").body("null")
                : ResponseEntity.ok(appointment);
    }

    @PostMapping
    public AppointmentDto propose(@PathVariable Long id, @Valid @RequestBody ProposeRequest request) {
        return appointments.propose(CurrentUser.idOrNull(), id, request.pointId(), request.scheduledAt());
    }

    @PostMapping("/confirm")
    public AppointmentDto confirm(@PathVariable Long id) {
        return appointments.confirm(CurrentUser.idOrNull(), id);
    }

    @PostMapping("/cancel")
    public AppointmentDto cancel(@PathVariable Long id) {
        return appointments.cancel(CurrentUser.idOrNull(), id);
    }
}
