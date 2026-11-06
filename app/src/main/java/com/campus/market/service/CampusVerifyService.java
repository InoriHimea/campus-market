package com.campus.market.service;

import com.campus.market.domain.CampusCredential;
import com.campus.market.domain.User;
import com.campus.market.integration.CampusIdentityVerifier;
import com.campus.market.integration.VerificationCodeSender;
import com.campus.market.repository.CampusCredentialRepository;
import com.campus.market.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 校园认证：下发验证码 → 校验 → 写入认证凭据并把用户标记为已认证。
 *
 * <p>两个外部能力都走 {@code integration} 的端口（{@link VerificationCodeSender}、{@link CampusIdentityVerifier}），
 * 当前是确定性模拟实现。因此本类里"校验通过"只意味着<b>符合示例规则</b>，不代表学校确认了身份；
 * 接口响应会带 {@code simulated} 说明这一点，论文里也必须照实写。
 *
 * <p>顺序刻意定死：先判形态（邮箱域名/学号规则）→ 再判占用（同一邮箱不能认证两个账号）→ 才下发验证码。
 * 反过来会先浪费一次下发，用户拿到码之后才发现根本不符合规则。
 */
@Service
@Transactional
public class CampusVerifyService {

    /** 验证码用途，参与派生，使同一邮箱的认证码与登录码不同。 */
    static final String PURPOSE = "CAMPUS_VERIFY";

    private final UserRepository users;
    private final CampusCredentialRepository credentials;
    private final CampusIdentityVerifier verifier;
    private final VerificationCodeSender codes;

    public CampusVerifyService(UserRepository users, CampusCredentialRepository credentials,
                               CampusIdentityVerifier verifier, VerificationCodeSender codes) {
        this.users = users;
        this.credentials = credentials;
        this.verifier = verifier;
        this.codes = codes;
    }

    /** 下发验证码。形态不合规直接拒绝，不消耗一次下发。 */
    public VerificationCodeSender.SendResult sendCode(Long userId, CampusCredential.Kind kind, String target) {
        String value = normalize(kind, target);
        rejectIfNotCampus(kind, value);
        rejectIfTaken(kind, value, userId);
        User u = users.findById(userId).orElseThrow(() -> new BusinessException("用户不存在"));
        if (u.getCampusVerifiedAt() != null) {
            throw new BusinessException("已完成校园认证，无需重复认证");
        }
        return codes.send(channelOf(kind), value, PURPOSE);
    }

    /** 提交验证码完成认证。重复认证、非校园身份、码不对都会给出可区分的原因。 */
    public User verify(Long userId, CampusCredential.Kind kind, String target, String code) {
        String value = normalize(kind, target);
        rejectIfNotCampus(kind, value);
        rejectIfTaken(kind, value, userId);
        User u = users.findById(userId).orElseThrow(() -> new BusinessException("用户不存在"));
        if (u.getCampusVerifiedAt() != null) {
            throw new BusinessException("已完成校园认证，无需重复认证");
        }
        VerificationCodeSender.CheckResult r = codes.check(channelOf(kind), value, PURPOSE, code);
        if (!r.ok()) {
            throw new BusinessException(r.reason());
        }
        String hash = sha256(kind.name() + ":" + value);
        CampusCredential c = credentials.findByUserId(userId).orElseGet(CampusCredential::new);
        c.setUserId(userId);
        c.setKind(kind);
        c.setValueHash(hash);
        c.setValueMasked(masked(kind, value));
        c.setVerifiedAt(LocalDateTime.now());
        credentials.save(c);

        u.setCampusVerifiedAt(LocalDateTime.now());
        return u;
    }

    @Transactional(readOnly = true)
    public String maskedCredentialOf(Long userId) {
        return credentials.findByUserId(userId).map(CampusCredential::getValueMasked).orElse(null);
    }

    @Transactional(readOnly = true)
    public CampusCredential.Kind kindOf(Long userId) {
        return credentials.findByUserId(userId).map(CampusCredential::getKind).orElse(null);
    }

    private void rejectIfNotCampus(CampusCredential.Kind kind, String value) {
        CampusIdentityVerifier.IdentityResult r = kind == CampusCredential.Kind.EMAIL
                ? verifier.checkEmail(value) : verifier.checkStudentNo(value);
        if (!r.campus()) {
            throw new BusinessException("不是校园身份：" + r.rule());
        }
    }

    private void rejectIfTaken(CampusCredential.Kind kind, String value, Long userId) {
        String hash = sha256(kind.name() + ":" + value);
        if (credentials.findByUserId(userId).map(CampusCredential::getValueHash).filter(hash::equals).isPresent()) {
            throw new BusinessException("该账号已用这个身份认证");
        }
        if (credentials.existsByKindAndValueHash(kind, hash)) {
            throw new BusinessException("该" + kind.getLabel() + "已被其他账号认证");
        }
    }

    private static VerificationCodeSender.Channel channelOf(CampusCredential.Kind kind) {
        return kind == CampusCredential.Kind.EMAIL
                ? VerificationCodeSender.Channel.EMAIL : VerificationCodeSender.Channel.SMS;
    }

    /** 去掉首尾空白并统一小写（邮箱大小写不敏感）；学号只去空白。 */
    static String normalize(CampusCredential.Kind kind, String target) {
        if (target == null || target.isBlank()) {
            throw new BusinessException("请填写" + kind.getLabel());
        }
        String v = target.trim();
        return kind == CampusCredential.Kind.EMAIL ? v.toLowerCase(Locale.ROOT) : v;
    }

    /** 掩码只用于展示，不是脱敏存储的替代：库里存的是哈希，掩码无法还原原文。 */
    static String masked(CampusCredential.Kind kind, String value) {
        if (kind == CampusCredential.Kind.EMAIL) {
            int at = value.indexOf('@');
            String local = at > 0 ? value.substring(0, at) : value;
            String domain = at > 0 ? value.substring(at) : "";
            return (local.isEmpty() ? "*" : local.charAt(0)) + "***" + domain;
        }
        return value.length() <= 4 ? "****" : value.substring(0, 2) + "****" + value.substring(value.length() - 2);
    }

    static String sha256(String input) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM 必须提供 SHA-256", e);
        }
    }
}
