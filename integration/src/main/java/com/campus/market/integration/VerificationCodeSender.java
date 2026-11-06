package com.campus.market.integration;

/**
 * 验证码下发（需求文档 4.1、8.5：校園郵箱註冊登錄，郵箱驗證碼登錄；60 秒倒計時；6 位驗證碼）。
 *
 * <p>模拟实现不发邮件/短信，而是把验证码<b>由收件人与用途确定性派生</b>，并在返回值里给出它，
 * 供联调与测试使用；同时记录"已下发"以便校验时有据可依。
 * 真实实现应换成邮件/短信网关，且绝不能把验证码回传给调用方。
 */
public interface VerificationCodeSender {

    enum Channel { EMAIL, SMS }

    /** 下发结果。{@code simulated=true} 时 {@code debugCode} 才有值。 */
    record SendResult(Channel channel, String target, String code, int validSeconds, boolean simulated, String note) {}

    /** 校验结果。{@code reason} 说明失败原因（未下发、已过期、不匹配、尝试次数过多）。 */
    record CheckResult(boolean ok, String reason) {}

    /**
     * 向 target 下发一次性验证码。
     * @param target 邮箱或手机号
     * @param purpose 用途（REGISTER / LOGIN / RESET），参与派生，使同邮箱不同用途的码不同
     */
    SendResult send(Channel channel, String target, String purpose);

    /** 校验验证码；成功后该码作废（一次性）。 */
    CheckResult check(Channel channel, String target, String purpose, String code);
}
