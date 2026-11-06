package com.campus.market.integration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 内容预审的模拟实现。
 *
 * <p>做的是可以复算的规则：敏感词表命中（分"直接拦截"与"转人工"两档）、外链与二维码特征。
 * 不做的是图片识别——没有模型就返回 UNKNOWN 并说明"未实现"，绝不给"通过"。
 *
 * <p>词表是本机构造的示例值，不是任何真实词库；论文里必须这么写，不能声称采用了第三方敏感词库。
 * 命中判断用 {@link String#contains} 而不是正则，避免把用户输入当模式执行。
 */
final class SimulatedContentReviewer implements ContentReviewer {

    private static final List<String> BLOCK_WORDS = ReviewRules.BLOCK_WORDS;
    private static final List<String> REVIEW_WORDS = ReviewRules.REVIEW_WORDS;
    private static final List<String> LINK_MARKERS = ReviewRules.LINK_MARKERS;
    private static final List<String> QR_MARKERS = ReviewRules.QR_MARKERS;

    @Override
    public ReviewResult reviewText(String text) {
        if (text == null || text.isBlank()) {
            return new ReviewResult(Risk.LOW, false, List.of(), true, Simulated.NOTE);
        }
        String lower = text.toLowerCase(Locale.ROOT);
        List<Hit> hits = new ArrayList<>();

        for (String w : BLOCK_WORDS) {
            if (lower.contains(w.toLowerCase(Locale.ROOT))) hits.add(new Hit(w, excerpt(text, w), Risk.HIGH));
        }
        for (String w : LINK_MARKERS) {
            if (lower.contains(w.toLowerCase(Locale.ROOT))) hits.add(new Hit("外链特征:" + w, excerpt(text, w), Risk.HIGH));
        }
        for (String w : QR_MARKERS) {
            if (lower.contains(w.toLowerCase(Locale.ROOT))) hits.add(new Hit("二维码特征:" + w, excerpt(text, w), Risk.MEDIUM));
        }
        for (String w : REVIEW_WORDS) {
            if (lower.contains(w.toLowerCase(Locale.ROOT))) hits.add(new Hit(w, excerpt(text, w), Risk.MEDIUM));
        }

        boolean high = hits.stream().anyMatch(h -> h.risk() == Risk.HIGH);
        boolean medium = hits.stream().anyMatch(h -> h.risk() == Risk.MEDIUM);
        Risk verdict = high ? Risk.HIGH : medium ? Risk.MEDIUM : Risk.LOW;
        // 有命中就要人工看；HIGH 必进人工队列，MEDIUM 也进，LOW 直接放行
        boolean reviewable = high || medium;
        return new ReviewResult(verdict, reviewable, List.copyOf(hits), true,
                Simulated.NOTE + " 敏感词表为本机构造示例，非真实词库。");
    }

    @Override
    public ReviewResult reviewImage(byte[] bytes, String declaredContentType) {
        // 明确不假装：没有图像识别模型，就不能给出"通过"。
        return new ReviewResult(Risk.UNKNOWN, true, List.of(), true,
                "图片内容识别未实现（无可用模型），按规则一律转人工；此处不返回通过。");
    }

    /** 截取命中词附近的一小段，便于后台展示；不返回整段用户输入。 */
    private static String excerpt(String text, String word) {
        int i = text.toLowerCase(Locale.ROOT).indexOf(word.toLowerCase(Locale.ROOT));
        if (i < 0) return "";
        int from = Math.max(0, i - 6);
        int to = Math.min(text.length(), i + word.length() + 6);
        String s = text.substring(from, to).replaceAll("\\s+", " ");
        return (from > 0 ? "…" : "") + s + (to < text.length() ? "…" : "");
    }
}
