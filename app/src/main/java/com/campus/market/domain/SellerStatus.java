package com.campus.market.domain;

/** 卖家资格状态。与 users.seller_status 的 CHECK 约束一一对应（见 V5 迁移）。 */
public enum SellerStatus {
    NONE("未申请"),
    PENDING("审核中"),
    APPROVED("已通过"),
    REJECTED("已驳回"),
    SUSPENDED("已取消");

    private final String label;

    SellerStatus(String label) { this.label = label; }

    public String getLabel() { return label; }

    /** 是否可发布商品：只有已通过。 */
    public boolean canPublish() { return this == APPROVED; }
}
