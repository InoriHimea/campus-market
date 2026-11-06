package com.campus.market.service;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Event counts, not unique users or cohort conversion. Time bounds are local, [from,to). */
@Service
@Transactional(readOnly = true)
public class OperationsService {
    public record Totals(long browse, long detail, long order, long payment) {}
    public record ItemMetrics(long itemId, String title, long browse, long detail, long order, long payment) {}
    public record ReviewMetrics(long count, Double p50Seconds, Double p90Seconds) {}
    public record Channels(boolean inApp, boolean email, boolean sms, String note) {}
    public record Report(boolean enabled, Totals totals, List<ItemMetrics> items, ReviewMetrics review, Channels notifications) {}
    private static final String COUNTS = "count(*) FILTER (WHERE event='item.browse') AS browse,"
            + "count(*) FILTER (WHERE event='item.detail') AS detail,"
            + "count(*) FILTER (WHERE event='order.created') AS orders,"
            + "count(*) FILTER (WHERE event='payment.succeeded') AS payment";
    private final NamedParameterJdbcTemplate jdbc;
    private final DatabaseAnalyticsRecorder analytics;
    public OperationsService(NamedParameterJdbcTemplate jdbc, DatabaseAnalyticsRecorder analytics) {
        this.jdbc = jdbc;
        this.analytics = analytics;
    }

    public Report report(Long itemId, LocalDateTime from, LocalDateTime to) {
        if (itemId != null && itemId <= 0 || from != null && to != null && !from.isBefore(to))
            throw new IllegalArgumentException("商品编号或时间范围不正确");
        var params = new MapSqlParameterSource();
        String events = filter("a.item_id", "a.occurred_at", itemId, from, to, params);
        Totals totals = jdbc.queryForObject("SELECT " + COUNTS + " FROM analytics_events a WHERE " + events,
                params, (rs, row) -> new Totals(rs.getLong("browse"), rs.getLong("detail"), rs.getLong("orders"), rs.getLong("payment")));
        // Totals cover all matching events; the item ranking alone is bounded to 100 rows.
        List<ItemMetrics> items = jdbc.query("SELECT a.item_id,i.title," + COUNTS
                + " FROM analytics_events a JOIN items i ON i.id=a.item_id WHERE " + events
                + " GROUP BY a.item_id,i.title ORDER BY count(*) DESC,a.item_id LIMIT 100", params,
                (rs, row) -> new ItemMetrics(rs.getLong("item_id"), rs.getString("title"), rs.getLong("browse"),
                        rs.getLong("detail"), rs.getLong("orders"), rs.getLong("payment")));
        String reviews = filter("item_id", "reviewed_at", itemId, from, to, params);
        ReviewMetrics review = jdbc.queryForObject("SELECT count(*) AS n,"
                + "percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM (reviewed_at-created_at))) AS p50,"
                + "percentile_cont(0.9) WITHIN GROUP (ORDER BY extract(epoch FROM (reviewed_at-created_at))) AS p90"
                + " FROM review_queue WHERE status IN ('APPROVED','REJECTED') AND reviewed_at IS NOT NULL"
                + " AND reviewed_at>=created_at AND " + reviews, params,
                (rs, row) -> new ReviewMetrics(rs.getLong("n"), (Double) rs.getObject("p50"), (Double) rs.getObject("p90")));
        return new Report(analytics.enabled(), totals, items, review,
                new Channels(true, false, false, "站内通知已持久化；实时推送为模拟实现，不发送真实邮件或短信"));
    }

    private static String filter(String item, String time, Long itemId, LocalDateTime from, LocalDateTime to,
                                 MapSqlParameterSource params) {
        String sql = "1=1";
        if (itemId != null) { sql += " AND " + item + "=:itemId"; params.addValue("itemId", itemId); }
        if (from != null) { sql += " AND " + time + ">=:from"; params.addValue("from", from); }
        if (to != null) { sql += " AND " + time + "<:to"; params.addValue("to", to); }
        return sql;
    }
}
