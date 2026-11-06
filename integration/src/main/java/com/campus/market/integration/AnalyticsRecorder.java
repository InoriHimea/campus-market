package com.campus.market.integration;

import java.util.Map;

/**
 * 行为埋点（需求文档 2、4.6、10：埋點（瀏覽、聊天轉化、成交率）；後台可看漏斗與審核時效）。
 *
 * <p>模拟实现把事件计入内存计数器，供管理端探针接口读出，用来验证"某处确实打了点"。
 * 真实实现应接入埋点平台；本系统不持久化埋点，进程重启即清零。
 */
public interface AnalyticsRecorder {

    /** 记录一次事件。event 形如 {@code item.view}、{@code order.created}；attributes 只接受短字符串，不接受自由文本。 */
    void record(String event, Map<String, String> attributes);

    /** 事件名 -> 次数。 */
    Map<String, Long> counts();

    /** 事件名 -> 各属性值的次数（只返回计数，不保留任何用户输入原文）。 */
    Map<String, Map<String, Long>> breakdown(String event);
}
