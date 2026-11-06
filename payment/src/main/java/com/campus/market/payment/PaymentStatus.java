package com.campus.market.payment;

/** 支付单状态：CREATED -> SUCCEEDED | FAILED。两个终态不可再变。 */
public enum PaymentStatus {
    CREATED("待支付"),
    SUCCEEDED("支付成功"),
    FAILED("支付失败");

    private final String label;

    PaymentStatus(String label) { this.label = label; }

    public String getLabel() { return label; }

    public boolean isTerminal() { return this != CREATED; }
}
