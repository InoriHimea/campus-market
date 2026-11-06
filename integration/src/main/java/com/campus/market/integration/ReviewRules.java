package com.campus.market.integration;

import java.util.List;

/**
 * 内容预审的规则清单。
 *
 * <p>放在公开位置是为了两件事：后台能列出"到底按什么规则判的"（可解释），
 * 测试能直接断言词表与判定一致（可复算）。**这些词是本机构造的示例值，不是任何真实词库**，
 * 论文与演示中不得声称采用了第三方敏感词库。
 */
public final class ReviewRules {

    private ReviewRules() {}

    /** 出现即判 HIGH，直接进人工队列。示例词。 */
    public static final List<String> BLOCK_WORDS = List.of("代考", "枪手", "银行卡出租", "套现");

    /** 可能合法但需要人工看，判 MEDIUM。示例词。 */
    public static final List<String> REVIEW_WORDS = List.of("走私", "发票", "处方药", "外挂");

    /** 站外引流特征，判 HIGH（对应需求文档「聊天風控：外鏈與二維碼攔截」）。 */
    public static final List<String> LINK_MARKERS = List.of("http://", "https://", "www.", "加微信", "加QQ", "支付宝转账");

    /** 二维码相关特征，判 MEDIUM。 */
    public static final List<String> QR_MARKERS = List.of("二维码", "扫码", "pay码");

    public static List<String> blockWords() { return BLOCK_WORDS; }
    public static List<String> reviewWords() { return REVIEW_WORDS; }
    public static List<String> linkMarkers() { return LINK_MARKERS; }
    public static List<String> qrMarkers() { return QR_MARKERS; }
}
