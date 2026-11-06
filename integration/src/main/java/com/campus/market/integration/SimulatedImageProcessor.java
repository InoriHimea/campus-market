package com.campus.market.integration;

/**
 * 图片处理的模拟实现。
 *
 * <p>真的做：按文件头识别 JPEG/PNG/GIF/WEBP 与尺寸（PNG/JPEG 的尺寸可从头部读出，不需要解码整图）。
 * 不真的做：重编码压缩、去 EXIF、水印。返回 {@code processed=false} 与原因，
 * 因为这三件事需要真实的图像库与安全审计，假装做了就等于对"图片已去位置信息"撒谎。
 */
final class SimulatedImageProcessor implements ImageProcessor {

    @Override
    public ProcessResult inspect(byte[] bytes) {
        if (bytes == null || bytes.length < 12) {
            return new ProcessResult("UNKNOWN", 0, 0, false, false, false, "数据太短，无法识别格式");
        }
        String format = detectFormat(bytes);
        int[] size = dimensions(bytes, format);
        return new ProcessResult(format, size[0], size[1], false, false, false,
                "仅按文件头识别格式与尺寸；未压缩、未去除 EXIF、未加水印（模拟实现不做重编码）。");
    }

    private static String detectFormat(byte[] b) {
        if (u(b, 0, 0xFF, 0xD8, 0xFF)) return "JPEG";
        if (u(b, 0, 0x89, 0x50, 0x4E, 0x47)) return "PNG";
        if (u(b, 0, 0x47, 0x49, 0x46, 0x38)) return "GIF";
        if (b.length >= 12 && u(b, 0, 0x52, 0x49, 0x46, 0x46) && u(b, 8, 0x57, 0x45, 0x42, 0x50)) return "WEBP";
        return "UNKNOWN";
    }

    /** 返回 {宽, 高}；解析不了就给 0。 */
    private static int[] dimensions(byte[] b, String format) {
        return switch (format) {
            case "PNG" -> b.length >= 24
                    ? new int[]{be32(b, 16), be32(b, 20)}
                    : new int[]{0, 0};
            case "GIF" -> b.length >= 10
                    ? new int[]{le16(b, 6), le16(b, 8)}
                    : new int[]{0, 0};
            case "WEBP" -> webpSize(b);
            case "JPEG" -> jpegSize(b);
            default -> new int[]{0, 0};
        };
    }

    private static int[] webpSize(byte[] b) {
        if (b.length < 30) return new int[]{0, 0};
        // VP8X: 画布宽高各 3 字节（减 1），位于偏移 24 / 27
        if (u(b, 12, 0x56, 0x50, 0x38, 0x58)) {
            return new int[]{le24(b, 24) + 1, le24(b, 27) + 1};
        }
        // VP8L: 14 位宽高
        if (u(b, 12, 0x56, 0x50, 0x38, 0x4C) && b.length >= 25) {
            int bits = (b[21] & 0xff) | ((b[22] & 0xff) << 8) | ((b[23] & 0xff) << 16) | ((b[24] & 0xff) << 24);
            return new int[]{(bits & 0x3FFF) + 1, ((bits >> 14) & 0x3FFF) + 1};
        }
        return new int[]{0, 0};
    }

    /** 扫描 SOFn 段取宽高。 */
    private static int[] jpegSize(byte[] b) {
        int i = 2;
        while (i + 9 < b.length) {
            if ((b[i] & 0xff) != 0xFF) { i++; continue; }
            int marker = b[i + 1] & 0xff;
            if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) { i += 2; continue; }
            int len = be16(b, i + 2);
            // SOF0..SOF15，排除 0xC4(DHT)、0xC8、0xCC
            if (marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                return new int[]{be16(b, i + 7), be16(b, i + 5)};
            }
            i += 2 + len;
        }
        return new int[]{0, 0};
    }

    private static boolean u(byte[] b, int off, int... sig) {
        if (b.length < off + sig.length) return false;
        for (int k = 0; k < sig.length; k++) {
            if ((b[off + k] & 0xff) != sig[k]) return false;
        }
        return true;
    }

    private static int be16(byte[] b, int o) { return ((b[o] & 0xff) << 8) | (b[o + 1] & 0xff); }

    private static int be32(byte[] b, int o) {
        return ((b[o] & 0xff) << 24) | ((b[o + 1] & 0xff) << 16) | ((b[o + 2] & 0xff) << 8) | (b[o + 3] & 0xff);
    }

    private static int le16(byte[] b, int o) { return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8); }

    private static int le24(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8) | ((b[o + 2] & 0xff) << 16);
    }
}
