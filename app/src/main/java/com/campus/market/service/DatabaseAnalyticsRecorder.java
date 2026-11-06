package com.campus.market.service;

import com.campus.market.integration.AnalyticsRecorder;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** First-party, identifier-only events. JDBC joins the enclosing order/payment transaction. */
@Service
@Transactional
public class DatabaseAnalyticsRecorder implements AnalyticsRecorder {
    private static final Set<String> EVENTS = Set.of("item.browse", "item.detail", "order.created", "payment.succeeded");
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final boolean enabled;

    public DatabaseAnalyticsRecorder(JdbcTemplate jdbc, Clock clock,
            @Value("${app.analytics.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.enabled = enabled;
    }

    public boolean enabled() { return enabled; }

    @Override
    public void record(String event, Map<String, String> attributes) {
        if (event == null || !EVENTS.contains(event) || attributes == null)
            throw new IllegalArgumentException("不支持的埋点事件");
        boolean server = event.equals("order.created") || event.equals("payment.succeeded");
        if (!attributes.keySet().equals(server ? Set.of("itemId", "orderId") : Set.of("itemId")))
            throw new IllegalArgumentException("埋点只接受商品与订单编号");
        long itemId = id(attributes.get("itemId"));
        Long orderId = server ? id(attributes.get("orderId")) : null;
        if (!enabled) return;
        jdbc.update("INSERT INTO analytics_events(event,item_id,order_id,event_key,occurred_at) VALUES (?,?,?,?,?) "
                        + "ON CONFLICT (event_key) DO NOTHING", event, itemId, orderId,
                server ? event + ":" + orderId : null,
                LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Shanghai")));
    }

    public void recordClient(String event, Long itemId) {
        if (!("item.browse".equals(event) || "item.detail".equals(event)) || itemId == null || itemId <= 0)
            throw new IllegalArgumentException("只接受商品曝光与详情事件及正整数商品编号");
        if (!enabled) return;
        // Match the public detail visibility policy; never accept pending/private items.
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM items WHERE id=? "
                + "AND status IN ('ON_SALE','LOCKED','SOLD'))", Boolean.class, itemId)))
            throw new ItemService.ItemNotFoundException();
        record(event, Map.of("itemId", itemId.toString()));
    }

    private static long id(String value) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}")) throw new IllegalArgumentException("编号格式不正确");
        try { return Long.parseLong(value); }
        catch (NumberFormatException ex) { throw new IllegalArgumentException("编号超出范围"); }
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Long> counts() {
        Map<String, Long> result = new LinkedHashMap<>();
        jdbc.query("SELECT event,count(*) AS n FROM analytics_events GROUP BY event ORDER BY event", rs -> {
            result.put(rs.getString("event"), rs.getLong("n"));
        });
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Map<String, Long>> breakdown(String event) {
        if (!EVENTS.contains(event)) return Map.of();
        Map<String, Long> result = new LinkedHashMap<>();
        jdbc.query("SELECT item_id,count(*) AS n FROM analytics_events WHERE event=? GROUP BY item_id ORDER BY item_id",
                rs -> { result.put("itemId=" + rs.getLong("item_id"), rs.getLong("n")); }, event);
        return result.isEmpty() ? Map.of() : Map.of(event, result);
    }
}
