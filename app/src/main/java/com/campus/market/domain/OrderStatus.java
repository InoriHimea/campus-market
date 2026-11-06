package com.campus.market.domain;

/**
 * 订单状态机：PENDING_PAYMENT -> PAID -> COMPLETED；PENDING_PAYMENT -> CANCELLED；PAID -> REFUNDED。
 * 已付款订单不能“取消”，只能走退款（资金回渠道）或完成（资金放给卖家）；这两条出路互斥，都由条件更新保证。
 */
public enum OrderStatus {
    PENDING_PAYMENT("待付款", "warning"),
    PAID("已付款", "primary"),
    COMPLETED("已完成", "success"),
    CANCELLED("已取消", "secondary"),
    REFUNDED("已退款", "dark");

    private final String label;
    private final String css;

    OrderStatus(String label, String css) { this.label = label; this.css = css; }

    public String getLabel() { return label; }

    public String getCss() { return css; }
}
