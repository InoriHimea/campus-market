package com.campus.market.domain;

/** 商品状态：PENDING 待审核 -> ON_SALE 在售 -> LOCKED 交易中(有未完成订单) -> SOLD 已售出；另有 OFF_SHELF 已下架、REJECTED 审核驳回。 */
public enum ItemStatus {
    DRAFT("草稿", "secondary"),
    PENDING("待审核", "warning"),
    ON_SALE("在售", "success"),
    LOCKED("交易中", "info"),
    SOLD("已售出", "secondary"),
    OFF_SHELF("已下架", "dark"),
    REJECTED("审核驳回", "danger");

    private final String label;
    private final String css;

    ItemStatus(String label, String css) { this.label = label; this.css = css; }

    public String getLabel() { return label; }

    public String getCss() { return css; }
}
