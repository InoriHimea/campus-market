package com.campus.market.repository;

import com.campus.market.domain.MeetupPoint;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MeetupPointRepository extends JpaRepository<MeetupPoint, Long> {

    List<MeetupPoint> findAllByOrderBySortOrderAscIdAsc();

    List<MeetupPoint> findByEnabledTrueOrderBySortOrderAscIdAsc();

    boolean existsByName(String name);
}
