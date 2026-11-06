package com.campus.market.integration;

import java.util.Map;

/**
 * 行为埋点（需求文档 2、4.6、10：埋點（瀏覽、聊天轉化、成交率）；後台可看漏斗與審核時效）。
 *
 * <p>应用层实现将白名单事件持久化于本地数据库，与业务事务同提交、同回滚。
 * 不存储用户身份、IP、自由文本或设备指纹；不是外部分析平台。
 */
public interface AnalyticsRecorder {

    /** 仅 item.browse/item.detail/order.created/payment.succeeded；属性仅正整数 itemId，服务端事件另须 orderId。 */
    void record(String event, Map<String, String> attributes);

    /** 事件名 -> 次数。 */
    Map<String, Long> counts();

    /** 事件名 -> 各属性值的次数（只返回计数，不保留任何用户输入原文）。 */
    Map<String, Map<String, Long>> breakdown(String event);
}
