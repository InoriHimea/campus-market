package com.campus.market.integration;

import java.util.List;

/**
 * 内容预审（需求文档 2、5.4：機器預審（敏感詞、圖片）加人工複審；命中高風險直接進人工隊列；
 * 聊天風控：外鏈與二維碼攔截）。
 *
 * <p>模拟实现只做<b>规则可查询、结论可复算</b>的那部分：敏感词命中、外链/二维码特征。
 * 它对图片不做任何识别——没有真实模型就不假装能识别，图片一律返回 UNKNOWN 并说明原因。
 * 这样论文与答辩可以如实说"文本规则是真实实现的，图片识别是未实现的端口"，而不是含糊其辞。
 */
public interface ContentReviewer {

    enum Risk { LOW, MEDIUM, HIGH, UNKNOWN }

    /** 一条命中明细。{@code rule} 是命中的关键词或特征名，便于在后台展示与复算。 */
    record Hit(String rule, String excerpt, Risk risk) {}

    /**
     * 审核结论。
     * @param verdict    HIGH 表示必须进人工队列，LOW 表示可直接放行，UNKNOWN 表示无法判断（应转人工）
     * @param reviewable 是否需要在人工队列里复核
     */
    record ReviewResult(Risk verdict, boolean reviewable, List<Hit> hits, boolean simulated, String note) {}

    /** 审核文本（标题、描述、留言、聊天）。 */
    ReviewResult reviewText(String text);

    /** 审核图片。模拟实现恒返回 UNKNOWN。 */
    ReviewResult reviewImage(byte[] bytes, String declaredContentType);
}
