package com.campus.market.payment;

import java.math.BigDecimal;

/**
 * 发起支付所需的最小信息。支付模块只认识订单编号、付款人编号和金额这三个数，
 * 不依赖订单、商品、用户的实体类，这是模块边界的一部分（由架构测试守住）。
 */
public record PaymentCommand(Long orderId, Long payerId, BigDecimal amount) {

    public PaymentCommand {
        if (orderId == null || payerId == null) {
            throw new IllegalArgumentException("订单与付款人不能为空");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("支付金额必须大于 0");
        }
    }
}
