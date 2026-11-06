package com.campus.market.config;

import com.campus.market.integration.AnalyticsRecorder;
import com.campus.market.integration.CampusIdentityVerifier;
import com.campus.market.integration.ContentReviewer;
import com.campus.market.integration.ImageProcessor;
import com.campus.market.integration.MessagePusher;
import com.campus.market.integration.SimulatedAdapters;
import com.campus.market.integration.VerificationCodeSender;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 外部接口的装配。业务代码只注入端口接口，不 import 任何 {@code Simulated*} 实现类，
 * 于是"换成真实服务"只需在这里换一个 Bean，不动业务代码——和 {@code payment} 模块处理支付渠道的方式相同。
 *
 * <p>这里的实现全部是模拟的：不连接任何第三方、不发送任何邮件短信、不建立长连接、不持久化埋点与消息。
 * 管理端 {@code /api/admin/integration/status} 会如实返回这一点，包括"当前没有真实实现"。
 */
@Configuration
public class IntegrationConfig {

    /** 统一时区来源，便于测试替换成固定时钟（模拟实现里凡是与时间有关的都从这里取）。 */
    @Bean
    Clock integrationClock() {
        return Clock.systemDefaultZone();
    }

    @Bean
    CampusIdentityVerifier campusIdentityVerifier() {
        return SimulatedAdapters.identity();
    }

    @Bean
    VerificationCodeSender verificationCodeSender(Clock integrationClock) {
        return SimulatedAdapters.verificationCodes(integrationClock, SimulatedAdapters.DEFAULT_CODE_TTL);
    }

    @Bean
    ContentReviewer contentReviewer() {
        return SimulatedAdapters.contentReviewer();
    }

    @Bean
    ImageProcessor imageProcessor() {
        return SimulatedAdapters.imageProcessor();
    }

    @Bean
    MessagePusher messagePusher(Clock integrationClock) {
        return SimulatedAdapters.messagePusher(integrationClock);
    }

    @Bean
    AnalyticsRecorder analyticsRecorder() {
        return SimulatedAdapters.analytics();
    }
}
