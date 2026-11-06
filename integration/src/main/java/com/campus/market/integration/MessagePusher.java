package com.campus.market.integration;

import java.time.Instant;

/**
 * 即时消息推送（需求文档 6.1、8.7、12：即時聊天用託管實時服務；首期不自建 WebSocket）。
 *
 * <p>模拟实现不建立任何长连接，只把"要推送什么"记录下来并可查询，
 * 用来验证业务侧确实在正确时机产生了推送（订单状态、审核结果、聊天消息），
 * 而不必先引入 Socket.io/Ably。真实实现应替换为托管实时服务的客户端。
 */
public interface MessagePusher {

    /** 一条待推送消息。{@code topic} 形如 {@code chat:12}、{@code user:3}。 */
    record Push(String topic, String type, String payload, long seq, Instant at, boolean simulated) {}

    /**
     * 投递一条消息。{@code seq} 由 topic 与 payload 确定性派生（本系统内单调可复算），用于测试断言顺序与幂等。
     * @return 实际入队的消息
     */
    Push push(String topic, String type, String payload);

    /** 某个 topic 上已投递的消息（按投递顺序）。上限由实现决定，超出时丢最旧的。 */
    java.util.List<Push> history(String topic);
}
