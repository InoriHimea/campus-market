package com.campus.market.integration;

import java.util.List;

/**
 * 内容预审：文本按调用方提供的敏感词规则匹配，并保留命中证据供人工复核。
 *
 * <p>不内置敏感词、外链或二维码词表。图片不做识别，没有真实模型时返回 UNKNOWN 并转人工。
 */
public interface ContentReviewer {

    enum Risk { LOW, MEDIUM, HIGH, UNKNOWN }

    /** 一条字面量匹配规则；应用层将 BLOCK 映射为 HIGH、REVIEW 映射为 MEDIUM。 */
    record Rule(String word, Risk risk) {}

    /** 一条命中明细。{@code rule} 是命中的关键词或特征名，便于在后台展示与复算。 */
    record Hit(String rule, String excerpt, Risk risk) {}

    /**
     * 审核结论。
     * @param verdict    HIGH 对应 BLOCK，由应用层拒绝提交；MEDIUM 对应 REVIEW，转人工；LOW 放行；UNKNOWN 无法判断，应转人工
     * @param reviewable 是否包含需处置的风险；应用层优先执行 HIGH 拦截，不能仅据此标记决定入队
     */
    record ReviewResult(Risk verdict, boolean reviewable, List<Hit> hits, boolean simulated, String note) {}

    /** 审核文本（标题、描述、留言、聊天）。 */
    ReviewResult reviewText(String text);

    /** 审核图片。模拟实现恒返回 UNKNOWN。 */
    ReviewResult reviewImage(byte[] bytes, String declaredContentType);
}
