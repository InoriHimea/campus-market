package com.campus.market.integration;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 由输入派生确定值的小工具：模拟实现全部靠它保证"同样输入永远同样输出"。 */
final class Derive {

    private Derive() {}

    static byte[] sha256(String input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM 必须提供 SHA-256", e);
        }
    }

    static String hex(String input) {
        return HexFormat.of().formatHex(sha256(input));
    }

    /** 把输入映射成 [0, bound) 的确定整数。 */
    static int intBelow(String input, int bound) {
        byte[] d = sha256(input);
        int v = ((d[0] & 0xff) << 24) | ((d[1] & 0xff) << 16) | ((d[2] & 0xff) << 8) | (d[3] & 0xff);
        return Math.floorMod(v, bound);
    }

    /** 6 位数字验证码，由 channel|target|purpose 派生。 */
    static String sixDigits(String seed) {
        return String.format("%06d", intBelow("code:" + seed, 1_000_000));
    }
}
