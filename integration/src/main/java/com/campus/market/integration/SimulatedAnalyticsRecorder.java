package com.campus.market.integration;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 行为埋点的模拟实现：内存计数器，不持久化、不回传用户输入原文。
 *
 * <p>限制属性值的长度与数量：埋点接口一旦接受自由文本，就会变成第二条未经审核的数据通道。
 * 这里超过 64 字符的属性值直接拒绝（抛 {@link IllegalArgumentException}），由调用方改成枚举或编号。
 */
final class SimulatedAnalyticsRecorder implements AnalyticsRecorder {

    static final int MAX_ATTR_LEN = 64;

    private final Map<String, AtomicLong> totals = new ConcurrentHashMap<>();
    private final Map<String, Map<String, AtomicLong>> attrs = new ConcurrentHashMap<>();

    @Override
    public void record(String event, Map<String, String> attributes) {
        if (event == null || event.isBlank()) throw new IllegalArgumentException("event 不能为空");
        totals.computeIfAbsent(event, k -> new AtomicLong()).incrementAndGet();
        if (attributes == null) return;
        Map<String, AtomicLong> byAttr = attrs.computeIfAbsent(event, k -> new ConcurrentHashMap<>());
        attributes.forEach((k, v) -> {
            String key = k + "=" + v;
            if (key.length() > MAX_ATTR_LEN) {
                throw new IllegalArgumentException("埋点属性过长，请改用编号：" + k);
            }
            byAttr.computeIfAbsent(key, x -> new AtomicLong()).incrementAndGet();
        });
    }

    @Override
    public Map<String, Long> counts() {
        Map<String, Long> out = new TreeMap<>();
        totals.forEach((k, v) -> out.put(k, v.get()));
        return out;
    }

    @Override
    public Map<String, Map<String, Long>> breakdown(String event) {
        Map<String, AtomicLong> src = attrs.get(event);
        if (src == null) return Map.of();
        Map<String, Long> inner = new TreeMap<>();
        src.forEach((k, v) -> inner.put(k, v.get()));
        return Map.of(event, inner);
    }
}
