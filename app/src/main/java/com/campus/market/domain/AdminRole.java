package com.campus.market.domain;

import java.util.Set;

public enum AdminRole {
    NONE(Set.of()),
    REVIEWER(Set.of(AdminPermission.REVIEW, AdminPermission.DASHBOARD)),
    SUPPORT(Set.of(AdminPermission.SUPPORT, AdminPermission.DASHBOARD)),
    SUPER(Set.of(AdminPermission.values()));

    private final Set<AdminPermission> permissions;

    AdminRole(Set<AdminPermission> permissions) { this.permissions = permissions; }

    public Set<AdminPermission> permissions() { return permissions; }
}
