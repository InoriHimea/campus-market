package com.campus.market.config;

import com.campus.market.integration.CampusIdentityVerifier;
import com.campus.market.integration.ContentReviewer;
import com.campus.market.integration.ImageProcessor;
import com.campus.market.integration.MessagePusher;
import com.campus.market.integration.SimulatedAdapters;
import com.campus.market.integration.VerificationCodeSender;
import com.campus.market.repository.SensitiveWordRepository;
import java.time.Clock;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 外部接口的装配。业务代码只注入端口接口，不 import 任何 {@code Simulated*} 实现类，
 * 于是"换成真实服务"只需在这里换一个 Bean，不动业务代码——和 {@code payment} 模块处理支付渠道的方式相同。
 *
 * <p>第三方能力为模拟实现；文本审核使用数据库中当前启用的敏感词。
 * 埋点由应用层 DatabaseAnalyticsRecorder 持久化；不连接第三方、不发送真实邮件短信。
 * 管理端状态如实区分 database 与 simulated；真实外部服务仍未接入。
 */
@Configuration
public class IntegrationConfig {

    /** 统一时钟来源，固定为业务时区；测试可替换成固定时钟（模拟实现里凡是与时间有关的都从这里取）。 */
    @Bean
    Clock integrationClock() {
        return Clock.system(java.time.ZoneId.of(com.campus.market.CampusMarketApplication.ZONE));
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
    ContentReviewer contentReviewer(SensitiveWordRepository sensitiveWords) {
        ContentReviewer imageReviewer = SimulatedAdapters.contentReviewer(List.of());
        return new ContentReviewer() {
            @Override
            public ReviewResult reviewText(String text) {
                List<Rule> rules = sensitiveWords.findByEnabledTrueOrderByIdAsc().stream()
                        .map(word -> new Rule(word.getWord(),
                                "BLOCK".equals(word.getStrategy()) ? Risk.HIGH : Risk.MEDIUM))
                        .toList();
                return SimulatedAdapters.contentReviewer(rules).reviewText(text);
            }

            @Override
            public ReviewResult reviewImage(byte[] bytes, String declaredContentType) {
                return imageReviewer.reviewImage(bytes, declaredContentType);
            }
        };
    }

    @Bean
    ImageProcessor imageProcessor() {
        return SimulatedAdapters.imageProcessor();
    }

    @Bean
    MessagePusher messagePusher(Clock integrationClock) {
        return SimulatedAdapters.messagePusher(integrationClock);
    }

}
