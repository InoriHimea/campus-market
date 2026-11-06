package com.campus.market.integration;

import java.time.Clock;
import java.time.Duration;

/**
 * 模拟实现的组装入口。刻意不依赖 Spring：本模块只有端口与模拟实现，装配（谁注入什么）由 app 层的配置类负责，
 * 这样 integration 模块可以被单元测试直接 new 出来，也不会把框架带进端口定义里。
 *
 * <p>用法（app 层）：
 * <pre>{@code
 * @Bean CampusIdentityVerifier verifier() { return SimulatedAdapters.identity(); }
 * }</pre>
 */
public final class SimulatedAdapters {

    private SimulatedAdapters() {}

    /** 验证码默认有效期，对应需求文档 8.5 的 60 秒倒计时。 */
    public static final Duration DEFAULT_CODE_TTL = Duration.ofSeconds(60);

    public static CampusIdentityVerifier identity() {
        return new SimulatedCampusIdentityVerifier();
    }

    public static VerificationCodeSender verificationCodes(Clock clock, Duration ttl) {
        return new SimulatedVerificationCodeSender(clock, ttl);
    }

    public static ContentReviewer contentReviewer() {
        return new SimulatedContentReviewer();
    }

    public static ImageProcessor imageProcessor() {
        return new SimulatedImageProcessor();
    }

    public static MessagePusher messagePusher(Clock clock) {
        return new SimulatedMessagePusher(clock);
    }

    public static AnalyticsRecorder analytics() {
        return new SimulatedAnalyticsRecorder();
    }
}
