package com.campus.market.service;

import com.campus.market.domain.AuditLog;
import com.campus.market.repository.AuditLogRepository;
import com.campus.market.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminDenialAuditService {
    private final AuditLogRepository audits;
    private final UserRepository users;
    public AdminDenialAuditService(AuditLogRepository audits, UserRepository users) {
        this.audits = audits;
        this.users = users;
    }

    /** Independent commit: denied business transactions cannot erase the access trail. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(Long operatorId, String method, String path) {
        var operator = users.findById(operatorId).orElseThrow();
        int query = path.indexOf('?');
        if (query >= 0) path = path.substring(0, query);
        String detail = method.substring(0, Math.min(method.length(), 16)) + " " + path;
        audits.save(new AuditLog(operatorId, operator.getUsername(), "ADMIN_ACCESS_DENIED", "HTTP", null,
                detail.substring(0, Math.min(detail.length(), 300))));
    }
}
