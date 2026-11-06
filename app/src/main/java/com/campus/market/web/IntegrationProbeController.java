package com.campus.market.web;

import com.campus.market.integration.AnalyticsRecorder;
import com.campus.market.integration.CampusIdentityVerifier;
import com.campus.market.integration.ContentReviewer;
import com.campus.market.integration.ImageProcessor;
import com.campus.market.integration.MessagePusher;
import com.campus.market.integration.Simulated;
import com.campus.market.integration.VerificationCodeSender;
import com.campus.market.service.ModerationService;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/**
 * 外部接口的探针。只做只读判断与"演练"，不落库、不改任何业务状态，用途是：
 * 一是让模拟实现的行为可以被接口层验证（而不是只在单元测试里）；
 * 二是答辩时可以现场演示"这些第三方能力是怎么被抽象出来的、模拟与真实差在哪里"。
 *
 * <p>为什么放在 /api/admin 下：这些都是运营/研发侧的工具，普通用户不该调用；
 * SecurityConfig 要求动态 INTEGRATION 权限。状态区分本地数据库埋点和模拟第三方能力。
 */
@RestController
@RequestMapping("/api/admin/integration")
public class IntegrationProbeController {

    private final CampusIdentityVerifier identity;
    private final VerificationCodeSender codes;
    private final ContentReviewer reviewer;
    private final ImageProcessor images;
    private final MessagePusher pusher;
    private final AnalyticsRecorder analytics;
    private final ModerationService moderation;

    public IntegrationProbeController(CampusIdentityVerifier identity, VerificationCodeSender codes,
                                      ContentReviewer reviewer, ImageProcessor images, MessagePusher pusher,
                                      AnalyticsRecorder analytics, ModerationService moderation) {
        this.identity = identity;
        this.codes = codes;
        this.reviewer = reviewer;
        this.images = images;
        this.pusher = pusher;
        this.analytics = analytics;
        this.moderation = moderation;
    }

    /** 外部接口清单与当前实现状态。真实实现的接入状态如实写成 not-implemented。 */
    @GetMapping("/status")
    public Map<String, Object> status() {
        return Map.of(
                "note", "第三方能力为本地模拟实现；埋点为本地数据库实现，未接入外部分析平台",
                "adapters", List.of(
                        adapter("campus-identity", "校园身份校验（邮箱域名 / 学号）"),
                        adapter("verification-code", "验证码下发与校验（邮箱 / 短信）"),
                        adapter("content-review", "内容预审（数据库敏感词规则、图片待人工）"),
                        adapter("image-process", "图片处理（压缩、去 EXIF、水印）"),
                        adapter("realtime-push", "即时消息推送"),
                        Map.of("id", "analytics", "purpose", "行为埋点", "implementation", "database", "real", "not-implemented")),
                "realImplementations", List.of(),
                "limitations", List.of(
                        "不发送任何邮件或短信；验证码由收件人与用途确定性派生并直接返回",
                        "图片内容识别未实现，一律转人工，不返回通过",
                        "图片只按文件头识别格式与尺寸，不压缩、不去 EXIF、不加水印",
                        "即时消息不建长连接，只记入内存，进程重启即丢",
                        "埋点持久化于本地数据库，仅允许商品/订单结构化编号；未接入外部分析平台"));
    }

    private static Map<String, String> adapter(String id, String purpose) {
        return Map.of("id", id, "purpose", purpose, "implementation", "simulated", "real", "not-implemented");
    }

    /** 校验一个邮箱或学号，看它与示例校园规则的关系。 */
    @GetMapping("/identity")
    public Map<String, Object> identity(@RequestParam String value, @RequestParam(defaultValue = "email") String kind) {
        CampusIdentityVerifier.IdentityResult r = "studentNo".equalsIgnoreCase(kind)
                ? identity.checkStudentNo(value)
                : identity.checkEmail(value);
        return Map.of("kind", kind, "value", value, "campus", r.campus(),
                "matchedDomain", r.matchedDomain() == null ? "" : r.matchedDomain(),
                "rule", r.rule(), "simulated", r.simulated(), "note", Simulated.NOTE);
    }

    /** 下发一个验证码（模拟：直接返回码），可选地立即校验，用于验证一次性与失败原因。 */
    @PostMapping("/verification-code")
    public Map<String, Object> sendCode(@RequestBody CodeRequest r) {
        var channel = "SMS".equalsIgnoreCase(r.channel())
                ? VerificationCodeSender.Channel.SMS : VerificationCodeSender.Channel.EMAIL;
        VerificationCodeSender.SendResult s = codes.send(channel, r.target(), r.purpose());
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("channel", s.channel().name());
        out.put("target", s.target());
        out.put("code", s.code());
        out.put("validSeconds", s.validSeconds());
        out.put("simulated", s.simulated());
        out.put("note", s.note());
        if (r.verifyWith() != null) {
            VerificationCodeSender.CheckResult c = codes.check(channel, r.target(), r.purpose(), r.verifyWith());
            out.put("check", Map.of("ok", c.ok(), "reason", c.reason() == null ? "" : c.reason()));
        }
        return out;
    }

    public record CodeRequest(String channel, String target, String purpose, String verifyWith) {}

    /** 审核一段文本；返回命中明细，便于核对敏感词与规则。 */
    @PostMapping("/review/text")
    public ContentReviewer.ReviewResult reviewText(@RequestBody TextRequest r) {
        return reviewer.reviewText(r.text());
    }

    public record TextRequest(String text) {}

    /** 按文件头检查图片（内容以 base64 传入），返回格式与尺寸，以及"未做处理"的说明。 */
    @PostMapping("/review/image")
    public ImageProcessor.ProcessResult reviewImage(@RequestBody ImageRequest r) {
        byte[] bytes;
        try {
            bytes = java.util.Base64.getDecoder().decode(r.base64() == null ? "" : r.base64());
        } catch (IllegalArgumentException e) {
            bytes = new byte[0];
        }
        return images.inspect(bytes);
    }

    public record ImageRequest(String base64, String contentType) {}

    /** 投递一条模拟推送并返回它，用于核对 seq 单调。 */
    @PostMapping("/push")
    public MessagePusher.Push push(@RequestBody PushRequest r) {
        return pusher.push(r.topic(), r.type(), r.payload());
    }

    public record PushRequest(String topic, String type, String payload) {}

    /** 查看某 topic 的模拟推送历史。 */
    @GetMapping("/push")
    public List<MessagePusher.Push> pushHistory(@RequestParam String topic) {
        return pusher.history(topic);
    }

    /** 本地数据库事件计数；探针只读，不能伪造订单或支付事件。 */
    @GetMapping("/analytics")
    public Map<String, Long> analyticsCounts() {
        return analytics.counts();
    }


    /** 演示"未实现即拒绝"：模拟实现明确不提供的能力。 */
    @GetMapping("/unsupported")
    public Map<String, String> unsupported() {
        return Map.of("capability", "ocr-and-face-recognition",
                "supported", "false",
                "reason", "需要真实模型与凭据，本系统未实现；接口直接声明不支持，而不是返回空结果假装成功。");
    }

    /** 当前启用的数据库规则；不存在独立的外链或二维码内置特征表。 */
    @GetMapping("/review/rules")
    public Map<String, Object> reviewRules() {
        var rules = moderation.words().stream().filter(word -> word.isEnabled()).toList();
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("blockWords", rules.stream().filter(word -> "BLOCK".equals(word.getStrategy()))
                .map(word -> word.getWord()).toList());
        out.put("reviewWords", rules.stream().filter(word -> "REVIEW".equals(word.getStrategy()))
                .map(word -> word.getWord()).toList());
        out.put("linkMarkers", List.of());
        out.put("qrMarkers", List.of());
        out.put("imageReview", "未实现：图片一律转人工，不返回通过");
        out.put("note", Simulated.NOTE + " 文本规则来自数据库当前启用的敏感词：BLOCK 拦截、REVIEW 转人工。"
                + " linkMarkers 和 qrMarkers 为空：不内置外链或二维码特征；需要时由管理员作为敏感词配置。");
        return out;
    }
}
