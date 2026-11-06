package com.campus.market.service;

import com.campus.market.config.AppProperties;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

/**
 * 面交核销码的生成与摘要。
 *
 * <p>为什么用 HMAC 而不是普通 SHA-256：核销码只有 6 位数字（10^6 种），普通哈希泄露后可以在毫秒内穷举还原；
 * HMAC 带服务端密钥，库被拖走也无法离线穷举。摘要里混入订单编号，同一个码在不同订单上的摘要不同。
 * 在线猜测由"每个码最多 N 次错误"限制（见 OrderService.verify），6 位码 + 5 次的单码猜中概率是 5/10^6。
 */
@Service
public class VerifyCodeService {

    public static final int CODE_LENGTH = 6;
    private static final Pattern FORMAT = Pattern.compile("\\d{" + CODE_LENGTH + "}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final byte[] secret;

    public VerifyCodeService(AppProperties props) {
        String s = props.getVerify().getSecret();
        if (s == null || s.isBlank()) {
            // 启动即失败：没有密钥就不应该提供核销功能，更不能退化成无密钥哈希。
            throw new IllegalStateException("app.verify.secret 未配置（环境变量 VERIFY_SECRET）");
        }
        this.secret = s.getBytes(StandardCharsets.UTF_8);
    }

    /** 生成新的 6 位数字核销码（含前导零）。 */
    public String newCode() {
        return String.format("%0" + CODE_LENGTH + "d", RANDOM.nextInt(1_000_000));
    }

    public static boolean isWellFormed(String code) {
        return code != null && FORMAT.matcher(code).matches();
    }

    /** 订单编号与核销码的 HMAC-SHA256，十六进制 64 位。 */
    public String hash(Long orderId, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((orderId + ":" + code).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC-SHA256 不可用", e);
        }
    }
}
