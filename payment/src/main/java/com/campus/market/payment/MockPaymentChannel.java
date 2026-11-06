package com.campus.market.payment;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * 模拟渠道：不连接任何真实支付渠道，不产生真实扣款。默认总是成功；
 * 为了能测试失败分支，金额尾数为 .13 的订单会被模拟为"余额不足"失败——这是演示用的约定，不是业务规则。
 */
@Component
public class MockPaymentChannel implements PaymentChannel {

    public static final String NAME = "MOCK";
    /** 触发模拟失败的金额分位。 */
    static final BigDecimal FAIL_CENTS = new BigDecimal("0.13");

    @Override
    public String name() { return NAME; }

    @Override
    public ChargeResult charge(String paymentNo, BigDecimal amount) {
        if (amount.remainder(BigDecimal.ONE).compareTo(FAIL_CENTS) == 0) {
            return ChargeResult.fail("模拟渠道：余额不足");
        }
        return ChargeResult.ok("MOCK-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
    }
}
