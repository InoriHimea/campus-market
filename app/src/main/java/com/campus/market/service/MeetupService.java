package com.campus.market.service;

import com.campus.market.domain.MeetupPoint;
import com.campus.market.repository.MeetupPointRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 面交点的查询与维护。写操作由 {@link AdminOperationService} 包一层审计后才对管理员开放。 */
@Service
@Transactional
public class MeetupService {

    private final MeetupPointRepository points;

    public MeetupService(MeetupPointRepository points) {
        this.points = points;
    }

    @Transactional(readOnly = true)
    public List<MeetupPoint> listAll() {
        return points.findAllByOrderBySortOrderAscIdAsc();
    }

    @Transactional(readOnly = true)
    public List<MeetupPoint> listEnabled() {
        return points.findByEnabledTrueOrderBySortOrderAscIdAsc();
    }

    /** 下单时取面交点：必须存在且启用，否则业务异常。 */
    @Transactional(readOnly = true)
    public MeetupPoint requireEnabled(Long id) {
        if (id == null) {
            throw new BusinessException("请选择面交点");
        }
        MeetupPoint p = points.findById(id).orElseThrow(() -> new BusinessException("面交点不存在"));
        if (!p.isEnabled()) {
            throw new BusinessException("该面交点已停用，请重新选择");
        }
        return p;
    }

    public MeetupPoint create(String name, int sortOrder) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty() || n.length() > 40) {
            throw new BusinessException("面交点名称需为 1 到 40 个字符");
        }
        if (points.existsByName(n)) {
            throw new BusinessException("面交点名称已存在");
        }
        return points.save(new MeetupPoint(n, sortOrder));
    }

    public MeetupPoint setEnabled(Long id, boolean enabled) {
        MeetupPoint p = points.findById(id).orElseThrow(() -> new BusinessException("面交点不存在"));
        p.setEnabled(enabled);
        return p;
    }
}
