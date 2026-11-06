package com.campus.market.service;

import com.campus.market.domain.AdminPermission;
import com.campus.market.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminPermissionService {
    private final UserRepository users;
    public AdminPermissionService(UserRepository users) { this.users = users; }

    @Transactional(readOnly = true)
    public boolean has(Long userId, AdminPermission permission) {
        return userId != null && users.findById(userId)
                .filter(u -> u.isEnabled() && u.getAdminRole().permissions().contains(permission)).isPresent();
    }
}
