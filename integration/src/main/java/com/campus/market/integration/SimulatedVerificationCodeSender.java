package com.campus.market.integration;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 验证码的模拟实现：不发邮件/短信，验证码由 channel|target|purpose 确定性派生并直接返回，
 * 供联调与自动化测试使用。校验成功后该码立即作废（与真实验证码一致，只能使用一次）。
 *
 * <p>失败原因必须能区分"没发过""已过期""码不对""试太多次"，否则调用方（与测试）无法判断是哪一层出了问题。
 * 试错上限与有效期沿用需求文档 8.5 的 60 秒倒计时与常见 6 位码设定，可由配置覆盖。
 */
final class SimulatedVerificationCodeSender implements VerificationCodeSender {

    static final int MAX_ATTEMPTS = 5;

    private record Issued(String code, Instant expiresAt) {}

    private final Clock clock;
    private final Duration ttl;
    private final Map<String, Issued> issued = new ConcurrentHashMap<>();
    private final Map<String, Integer> attempts = new ConcurrentHashMap<>();

    SimulatedVerificationCodeSender(Clock clock, Duration ttl) {
        this.clock = clock;
        this.ttl = ttl;
    }

    private static String key(Channel channel, String target, String purpose) {
        return channel.name() + "|" + target.trim().toLowerCase() + "|" + purpose.trim().toUpperCase();
    }

    @Override
    public SendResult send(Channel channel, String target, String purpose) {
        String k = key(channel, target, purpose);
        String code = Derive.sixDigits(k);
        issued.put(k, new Issued(code, clock.instant().plus(ttl)));
        attempts.remove(k);
        return new SendResult(channel, target, code, (int) ttl.toSeconds(), true,
                "模拟下发：验证码由收件人与用途确定性派生，未发送任何邮件或短信。");
    }

    @Override
    public CheckResult check(Channel channel, String target, String purpose, String code) {
        String k = key(channel, target, purpose);
        Issued i = issued.get(k);
        if (i == null) {
            return new CheckResult(false, "该收件人没有已下发的验证码");
        }
        if (clock.instant().isAfter(i.expiresAt())) {
            issued.remove(k);
            return new CheckResult(false, "验证码已过期");
        }
        int used = attempts.merge(k, 1, Integer::sum);
        if (used > MAX_ATTEMPTS) {
            return new CheckResult(false, "尝试次数过多，请重新获取验证码");
        }
        if (code == null || !i.code().equals(code.trim())) {
            return new CheckResult(false, "验证码不正确");
        }
        issued.remove(k); // 一次性：成功即作废
        attempts.remove(k);
        return new CheckResult(true, null);
    }
}
