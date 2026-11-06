package com.campus.market.integration;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 即时消息推送的模拟实现：不建长连接、不接托管服务，只把消息记入内存并按 topic 提供历史。
 *
 * <p>{@code seq} 用全局单调递增计数器：同一个 JVM 内可断言"后投递的一定更大"。
 * 每个 topic 最多保留 {@value #MAX_PER_TOPIC} 条，超出丢最旧，避免演示时内存无限增长。
 * 进程重启即清空——这一点必须写在论文的局限里，不能写成"消息可持久化"。
 */
final class SimulatedMessagePusher implements MessagePusher {

    static final int MAX_PER_TOPIC = 200;

    private final Clock clock;
    private final AtomicLong seq = new AtomicLong();
    private final Map<String, Deque<Push>> topics = new ConcurrentHashMap<>();

    SimulatedMessagePusher(Clock clock) {
        this.clock = clock;
    }

    @Override
    public Push push(String topic, String type, String payload) {
        if (topic == null || topic.isBlank()) throw new IllegalArgumentException("topic 不能为空");
        Push p = new Push(topic, type, payload, seq.incrementAndGet(), clock.instant(), true);
        topics.compute(topic, (k, q) -> {
            Deque<Push> d = q == null ? new ArrayDeque<>() : q;
            d.addLast(p);
            while (d.size() > MAX_PER_TOPIC) d.removeFirst();
            return d;
        });
        return p;
    }

    @Override
    public List<Push> history(String topic) {
        Deque<Push> d = topics.get(topic);
        return d == null ? List.of() : List.copyOf(d);
    }
}
