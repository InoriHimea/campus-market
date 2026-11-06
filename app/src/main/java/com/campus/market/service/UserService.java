package com.campus.market.service;

import com.campus.market.domain.Role;
import com.campus.market.domain.AdminRole;
import com.campus.market.domain.User;
import com.campus.market.repository.UserRepository;
import java.util.List;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class UserService {

    private final UserRepository users;
    private final PasswordEncoder encoder;

    public UserService(UserRepository users, PasswordEncoder encoder) {
        this.users = users;
        this.encoder = encoder;
    }

    public User register(String username, String rawPassword, String nickname, String contact) {
        if (users.existsByUsername(username)) {
            throw new BusinessException("用户名已被注册");
        }
        return users.save(build(username, rawPassword, nickname, contact, Role.USER));
    }

    public User createWithRole(String username, String rawPassword, String nickname, String contact, Role role) {
        return users.save(build(username, rawPassword, nickname, contact, role));
    }

    private User build(String username, String rawPassword, String nickname, String contact, Role role) {
        User u = new User();
        u.setUsername(username);
        u.setPasswordHash(encoder.encode(rawPassword));
        u.setNickname(nickname);
        u.setContact(contact == null || contact.isBlank() ? null : contact.trim());
        u.setAdminRole(role == Role.ADMIN ? AdminRole.SUPER : AdminRole.NONE);
        return u;
    }

    @Transactional(readOnly = true)
    public List<User> listAll() {
        return users.findAll().stream().sorted(java.util.Comparator.comparing(User::getId)).toList();
    }

    @Transactional(readOnly = true)
    public User get(Long id) {
        return users.findById(id).orElseThrow(() -> new BusinessException("用户不存在"));
    }

    /** Keep the historical protection against disabling any administrator. */
    public void setEnabled(Long userId, boolean enabled) {
        users.lockAdministration();
        User u = get(userId);
        if (!enabled && u.getAdminRole() != AdminRole.NONE) {
            throw new BusinessException("不能禁用管理员账号");
        }
        u.setEnabled(enabled);
    }

    public void setAdminRole(Long operatorId, Long userId, AdminRole adminRole) {
        users.lockAdministration();
        User operator = get(operatorId);
        if (!operator.isEnabled() || operator.getAdminRole() != AdminRole.SUPER) {
            throw new ForbiddenException("ADMIN_PERMISSION_DENIED", "无权修改管理员角色");
        }
        User target = get(userId);
        if (target.isEnabled() && target.getAdminRole() == AdminRole.SUPER && adminRole != AdminRole.SUPER
                && users.countByAdminRoleAndEnabledTrue(AdminRole.SUPER) <= 1) {
            throw new BusinessException("不能移除最后一位启用的超级管理员");
        }
        target.setAdminRole(adminRole);
    }
}
