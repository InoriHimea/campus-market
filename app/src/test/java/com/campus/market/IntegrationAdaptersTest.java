package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campus.market.integration.CampusIdentityVerifier;
import com.campus.market.integration.ContentReviewer;
import com.campus.market.integration.ImageProcessor;
import com.campus.market.integration.MessagePusher;
import com.campus.market.integration.SimulatedAdapters;
import com.campus.market.integration.VerificationCodeSender;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 外部接口模拟实现的测试。这些不连数据库，也不起 Spring：模拟实现本身就是纯 Java，
 * 直接构造、直接断言，跑得快，也证明 integration 模块确实没有依赖框架。
 *
 * <p>断言的重点不是"方法能调用"，而是模拟实现的三条承诺：确定性、可解释、不假装成功。
 */
class IntegrationAdaptersTest {

    private static final Clock FIXED = Clock.fixed(Instant.parse("2026-11-05T02:00:00Z"), ZoneOffset.UTC);
    private static final List<ContentReviewer.Rule> REVIEW_RULES = List.of(
            new ContentReviewer.Rule("代考", ContentReviewer.Risk.HIGH),
            new ContentReviewer.Rule("走私", ContentReviewer.Risk.MEDIUM),
            new ContentReviewer.Rule("扫码", ContentReviewer.Risk.MEDIUM),
            new ContentReviewer.Rule("https://", ContentReviewer.Risk.HIGH));

    // ---- 校园身份校验 ----

    @Test
    @DisplayName("校园邮箱：清单内域名判为校园，清单外判为非校园，且都标记 simulated")
    void campusEmailRules() {
        CampusIdentityVerifier v = SimulatedAdapters.identity();

        var inside = v.checkEmail("zhangsan@stu.campus.edu.cn");
        assertThat(inside.campus()).isTrue();
        assertThat(inside.matchedDomain()).isEqualTo("stu.campus.edu.cn");
        assertThat(inside.simulated()).isTrue();

        var outside = v.checkEmail("zhangsan@example.com");
        assertThat(outside.campus()).isFalse();
        assertThat(outside.rule()).contains("不在清单内");

        // 不是合法邮箱时为 false 且说明原因，而不是抛异常
        var bad = v.checkEmail("not-an-email");
        assertThat(bad.campus()).isFalse();
        assertThat(bad.rule()).contains("合法邮箱");
    }

    @Test
    @DisplayName("学号：8–12 位纯数字通过，含字母或过短不通过；不受前后空格影响")
    void studentNoRules() {
        CampusIdentityVerifier v = SimulatedAdapters.identity();
        assertThat(v.checkStudentNo("20231234").campus()).isTrue();
        assertThat(v.checkStudentNo(" 2023123456 ").campus()).isTrue();
        assertThat(v.checkStudentNo("2023123").campus()).isFalse();
        assertThat(v.checkStudentNo("2023123a").campus()).isFalse();
        assertThat(v.checkStudentNo(null).campus()).isFalse();
    }

    // ---- 验证码 ----

    @Test
    @DisplayName("验证码：同输入同码（确定性）、不同用途不同码、成功后一次性作废")
    void verificationCodeIsDeterministicAndSingleUse() {
        VerificationCodeSender s = SimulatedAdapters.verificationCodes(FIXED, Duration.ofSeconds(60));

        var a = s.send(VerificationCodeSender.Channel.EMAIL, "zhangsan@stu.campus.edu.cn", "REGISTER");
        var b = s.send(VerificationCodeSender.Channel.EMAIL, "zhangsan@stu.campus.edu.cn", "REGISTER");
        assertThat(a.code()).isEqualTo(b.code()).hasSize(6).containsOnlyDigits();
        assertThat(a.simulated()).isTrue();
        assertThat(a.validSeconds()).isEqualTo(60);

        var login = s.send(VerificationCodeSender.Channel.EMAIL, "zhangsan@stu.campus.edu.cn", "LOGIN");
        assertThat(login.code()).isNotEqualTo(a.code());

        assertThat(s.check(VerificationCodeSender.Channel.EMAIL, "zhangsan@stu.campus.edu.cn", "REGISTER", "000000").ok())
                .as("错误码不应通过").isFalse();
        assertThat(s.check(VerificationCodeSender.Channel.EMAIL, "zhangsan@stu.campus.edu.cn", "REGISTER", a.code()).ok())
                .isTrue();
        var second = s.check(VerificationCodeSender.Channel.EMAIL, "zhangsan@stu.campus.edu.cn", "REGISTER", a.code());
        assertThat(second.ok()).as("同一验证码只能用一次").isFalse();
        assertThat(second.reason()).contains("没有已下发");
    }

    @Test
    @DisplayName("验证码：过期后拒绝；连续错误达上限后正确码也被拒绝；通道与收件人不同则互不影响")
    void verificationCodeExpiryAttemptsAndScope() {
        MutableClock clock = new MutableClock(Instant.parse("2026-11-05T02:00:00Z"));
        VerificationCodeSender s = SimulatedAdapters.verificationCodes(clock, Duration.ofSeconds(60));

        var sent = s.send(VerificationCodeSender.Channel.SMS, "13800000000", "LOGIN");
        clock.advance(Duration.ofSeconds(61));
        var expired = s.check(VerificationCodeSender.Channel.SMS, "13800000000", "LOGIN", sent.code());
        assertThat(expired.ok()).isFalse();
        assertThat(expired.reason()).contains("过期");

        // 重新下发，连续错 5 次后第 6 次即使码正确也被拒
        var again = s.send(VerificationCodeSender.Channel.SMS, "13800000000", "LOGIN");
        for (int i = 0; i < 5; i++) {
            assertThat(s.check(VerificationCodeSender.Channel.SMS, "13800000000", "LOGIN", "999999").ok()).isFalse();
        }
        var blocked = s.check(VerificationCodeSender.Channel.SMS, "13800000000", "LOGIN", again.code());
        assertThat(blocked.ok()).isFalse();
        assertThat(blocked.reason()).contains("次数过多");

        // 另一个收件人不受影响
        var other = s.send(VerificationCodeSender.Channel.EMAIL, "lisi@campus.edu.cn", "LOGIN");
        assertThat(s.check(VerificationCodeSender.Channel.EMAIL, "lisi@campus.edu.cn", "LOGIN", other.code()).ok()).isTrue();
    }

    /** 可推进的时钟，避免测试里 sleep。 */
    private static final class MutableClock extends Clock {
        private Instant now;
        MutableClock(Instant now) { this.now = now; }
        void advance(Duration d) { now = now.plus(d); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    // ---- 内容预审 ----

    @Test
    @DisplayName("预审文本：显式规则决定风险；命中词和片段可复算")
    void reviewTextVerdicts() {
        ContentReviewer r = SimulatedAdapters.contentReviewer(REVIEW_RULES);

        var clean = r.reviewText("九成新，宿舍自提，图书馆门口当面交易");
        assertThat(clean.verdict()).isEqualTo(ContentReviewer.Risk.LOW);
        assertThat(clean.reviewable()).isFalse();
        assertThat(clean.hits()).isEmpty();
        assertThat(clean.simulated()).isTrue();

        String word = "代考";
        var blocked = r.reviewText("可以" + word + "，价格好谈");
        assertThat(blocked.verdict()).isEqualTo(ContentReviewer.Risk.HIGH);
        assertThat(blocked.reviewable()).isTrue();
        assertThat(blocked.hits()).anyMatch(h -> h.rule().equals(word) && h.risk() == ContentReviewer.Risk.HIGH);

        var link = r.reviewText("详情见 https://example.com/x");
        assertThat(link.verdict()).isEqualTo(ContentReviewer.Risk.HIGH);
        assertThat(link.hits()).anyMatch(h -> h.rule().equals("https://") && h.excerpt().contains("https://"));
    }

    @Test
    @DisplayName("预审文本：结论与命中明细一致（有 HIGH 必 HIGH，否则有 MEDIUM 则 MEDIUM），且命中都是词表里的词")
    void reviewVerdictIsRecomputableFromHits() {
        ContentReviewer r = SimulatedAdapters.contentReviewer(REVIEW_RULES);
        List<String> samples = List.of(
                "普通描述", "走私手表", "扫码加好友", "走私并扫码", "代考服务", "全新未拆封");

        for (String s : samples) {
            var res = r.reviewText(s);
            boolean high = res.hits().stream().anyMatch(h -> h.risk() == ContentReviewer.Risk.HIGH);
            boolean medium = res.hits().stream().anyMatch(h -> h.risk() == ContentReviewer.Risk.MEDIUM);
            var expected = high ? ContentReviewer.Risk.HIGH : medium ? ContentReviewer.Risk.MEDIUM : ContentReviewer.Risk.LOW;
            assertThat(res.verdict()).as("样本：" + s).isEqualTo(expected);
            assertThat(res.reviewable()).as("样本：" + s).isEqualTo(high || medium);
            assertThat(res.hits()).allMatch(h -> REVIEW_RULES.contains(new ContentReviewer.Rule(h.rule(), h.risk())));
        }
    }

    @Test
    @DisplayName("敏感词比较按字面量：正则元字符不会当成模式执行")
    void reviewTreatsInputLiterally() {
        ContentReviewer r = SimulatedAdapters.contentReviewer(REVIEW_RULES);
        // 若把输入当正则，".*" 会匹配任何词表项；这里必须判为干净
        assertThat(r.reviewText(".*").verdict()).isEqualTo(ContentReviewer.Risk.LOW);
        assertThat(r.reviewText("(代考|走私)?).*").verdict())
                .as("字面量里出现了词表词，按字面命中是正确行为").isEqualTo(ContentReviewer.Risk.HIGH);
    }

    @Test
    @DisplayName("预审图片：明确返回 UNKNOWN 与转人工，不返回通过（不假装有识别能力）")
    void reviewImageNeverPretends() {
        ContentReviewer r = SimulatedAdapters.contentReviewer(List.of());
        var res = r.reviewImage(new byte[]{1, 2, 3}, "image/png");
        assertThat(res.verdict()).isEqualTo(ContentReviewer.Risk.UNKNOWN);
        assertThat(res.reviewable()).isTrue();
        assertThat(res.note()).contains("未实现");
    }

    @Test
    @DisplayName("空规则不隐含敏感词、外链或二维码规则；空白和 null 文本放行")
    void emptyRulesHaveNoHiddenMarkers() {
        ContentReviewer r = SimulatedAdapters.contentReviewer(List.of());
        assertThat(r.reviewText("代考 走私 https://example.com 加微信 扫码 二维码").hits()).isEmpty();
        assertThat(r.reviewText("代考 走私 https://example.com 加微信 扫码 二维码").verdict())
                .isEqualTo(ContentReviewer.Risk.LOW);
        assertThat(r.reviewText(null).reviewable()).isFalse();
        assertThat(r.reviewText("  ").hits()).isEmpty();
    }

    @Test
    @DisplayName("规则词按字面量且忽略大小写匹配，证据保留原词与原文")
    void explicitRulesAreLiteralAndCaseInsensitive() {
        ContentReviewer r = SimulatedAdapters.contentReviewer(List.of(
                new ContentReviewer.Rule("A.*B", ContentReviewer.Risk.MEDIUM)));
        assertThat(r.reviewText("AxyzB").hits()).isEmpty();
        var result = r.reviewText("出售 a.*b 商品");
        assertThat(result.verdict()).isEqualTo(ContentReviewer.Risk.MEDIUM);
        assertThat(result.reviewable()).isTrue();
        assertThat(result.hits()).containsExactly(
                new ContentReviewer.Hit("A.*B", "出售 a.*b 商品", ContentReviewer.Risk.MEDIUM));
    }

    // ---- 图片处理 ----

    @Test
    @DisplayName("图片检查：按文件头识别 PNG/JPEG/GIF 读尺寸；始终声明未做压缩、去 EXIF、水印")
    void imageInspectReadsHeadersOnly() {
        ImageProcessor p = SimulatedAdapters.imageProcessor();

        byte[] png = pngHeader(120, 90);
        var r = p.inspect(png);
        assertThat(r.detectedFormat()).isEqualTo("PNG");
        assertThat(r.width()).isEqualTo(120);
        assertThat(r.height()).isEqualTo(90);
        assertThat(r.processed()).as("不做重编码，必须如实说没处理").isFalse();
        assertThat(r.strippedExif()).isFalse();
        assertThat(r.watermarked()).isFalse();
        assertThat(r.note()).contains("未压缩");

        assertThat(p.inspect(new byte[]{1, 2, 3}).detectedFormat()).isEqualTo("UNKNOWN");
        assertThat(p.inspect(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 0, 0, 0, 0, 0, 0, 0, 0}).detectedFormat())
                .isEqualTo("JPEG");
    }

    private static byte[] pngHeader(int w, int h) {
        byte[] b = new byte[33];
        b[0] = (byte) 0x89; b[1] = 'P'; b[2] = 'N'; b[3] = 'G';
        b[4] = 0x0D; b[5] = 0x0A; b[6] = 0x1A; b[7] = 0x0A;
        b[12] = 'I'; b[13] = 'H'; b[14] = 'D'; b[15] = 'R';
        b[16] = (byte) (w >>> 24); b[17] = (byte) (w >>> 16); b[18] = (byte) (w >>> 8); b[19] = (byte) w;
        b[20] = (byte) (h >>> 24); b[21] = (byte) (h >>> 16); b[22] = (byte) (h >>> 8); b[23] = (byte) h;
        return b;
    }

    // ---- 推送与埋点 ----

    @Test
    @DisplayName("模拟推送：seq 单调递增、按 topic 隔离、历史顺序与投递一致")
    void pushIsMonotonicAndScoped() {
        MessagePusher m = SimulatedAdapters.messagePusher(FIXED);

        var p1 = m.push("chat:12", "TEXT", "在吗");
        var p2 = m.push("user:3", "ORDER", "订单已付款");
        var p3 = m.push("chat:12", "TEXT", "在的");

        assertThat(p1.seq()).isLessThan(p2.seq());
        assertThat(p2.seq()).isLessThan(p3.seq());
        assertThat(m.history("chat:12")).extracting(MessagePusher.Push::payload).containsExactly("在吗", "在的");
        assertThat(m.history("user:3")).hasSize(1);
        assertThat(m.history("nobody")).isEmpty();
        assertThat(p1.simulated()).isTrue();
        assertThatThrownBy(() -> m.push("  ", "X", "y")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("模拟推送：单 topic 超过上限时丢最旧，历史长度有界")
    void pushHistoryIsBounded() {
        MessagePusher m = SimulatedAdapters.messagePusher(FIXED);
        for (int i = 0; i < 205; i++) m.push("burn", "TEXT", "m" + i);
        var h = m.history("burn");
        assertThat(h).hasSize(200);
        assertThat(h.get(h.size() - 1).payload()).isEqualTo("m204");
        assertThat(h.get(0).payload()).isEqualTo("m5");
    }


    @Test
    @DisplayName("模拟实现不依赖框架：返回结果里都带 simulated 标记，便于调用方区分真假")
    void everyAdapterMarksItselfAsSimulated() {
        assertThat(SimulatedAdapters.identity().checkEmail("a@campus.edu.cn").simulated()).isTrue();
        assertThat(SimulatedAdapters.contentReviewer(List.of()).reviewText("x").simulated()).isTrue();
        assertThat(SimulatedAdapters.imageProcessor().inspect(new byte[0]).processed()).isFalse();
        assertThat(SimulatedAdapters.verificationCodes(FIXED, Duration.ofSeconds(30))
                .send(VerificationCodeSender.Channel.EMAIL, "a@b.c", "REGISTER").simulated()).isTrue();
        assertThat(SimulatedAdapters.messagePusher(FIXED).push("t", "X", "y").simulated()).isTrue();
    }
}
