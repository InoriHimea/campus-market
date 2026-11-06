package com.campus.market.integration;

import java.util.ArrayList;
import java.util.List;

/**
 * 内容预审的模拟实现。
 *
 * <p>只按调用方显式提供的词表做不区分大小写的字面量匹配，不内置任何审核词或特征。
 * 不做图片识别——没有模型就返回 UNKNOWN 并说明未实现，不返回通过。
 */
final class SimulatedContentReviewer implements ContentReviewer {

    private final List<Rule> rules;

    SimulatedContentReviewer(List<Rule> rules) {
        this.rules = List.copyOf(rules);
    }

    @Override
    public ReviewResult reviewText(String text) {
        if (text == null || text.isBlank()) {
            return new ReviewResult(Risk.LOW, false, List.of(), true, Simulated.NOTE);
        }
        List<Hit> hits = new ArrayList<>();

        for (Rule rule : rules) {
            int index = indexOfIgnoreCase(text, rule.word());
            if (index >= 0) {
                hits.add(new Hit(rule.word(), excerpt(text, index, rule.word().length()), rule.risk()));
            }
        }

        boolean high = hits.stream().anyMatch(h -> h.risk() == Risk.HIGH);
        boolean medium = hits.stream().anyMatch(h -> h.risk() == Risk.MEDIUM);
        Risk verdict = high ? Risk.HIGH : medium ? Risk.MEDIUM : Risk.LOW;
        // 命中均标记需处置；应用层将 HIGH 拦截、MEDIUM 转人工，LOW 直接放行。
        boolean reviewable = high || medium;
        return new ReviewResult(verdict, reviewable, List.copyOf(hits), true,
                Simulated.NOTE + " 文本仅按调用方提供的敏感词规则匹配，无内置词表或外链、二维码特征。");
    }

    @Override
    public ReviewResult reviewImage(byte[] bytes, String declaredContentType) {
        // 明确不假装：没有图像识别模型，就不能给出"通过"。
        return new ReviewResult(Risk.UNKNOWN, true, List.of(), true,
                "图片内容识别未实现（无可用模型），按规则一律转人工；此处不返回通过。");
    }

    private static int indexOfIgnoreCase(String text, String word) {
        for (int i = 0; i <= text.length() - word.length(); i++) {
            if (text.regionMatches(true, i, word, 0, word.length())) return i;
        }
        return -1;
    }

    /** 截取命中词附近的一小段，便于后台展示；不返回整段用户输入。 */
    private static String excerpt(String text, int index, int wordLength) {
        int from = Math.max(0, index - 6);
        int to = Math.min(text.length(), index + wordLength + 6);
        String s = text.substring(from, to).replaceAll("\\s+", " ");
        return (from > 0 ? "…" : "") + s + (to < text.length() ? "…" : "");
    }
}
