package com.campus.market.repository;

import com.campus.market.domain.Appointment;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppointmentRepository extends JpaRepository<Appointment, Long> {
    Optional<Appointment> findByOrderId(Long orderId);
}
