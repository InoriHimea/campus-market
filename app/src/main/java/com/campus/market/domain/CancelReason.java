package com.campus.market.domain;

/** 订单取消原因：买家主动取消，或待付款超时被系统取消。仅当订单状态为 CANCELLED 时有值（数据库约束保证）。 */
public enum CancelReason {
    BUYER("买家取消"),
    EXPIRED("超时未付款，系统自动取消");

    private final String label;

    CancelReason(String label) { this.label = label; }

    public String getLabel() { return label; }
}
