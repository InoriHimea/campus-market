package com.campus.market.service;

import com.campus.market.domain.AdminPermission;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 管理端仪表盘的聚合查询。只读。
 *
 * <p>口径原则：每个数字都能用一条 SQL 在数据库里复算，没有应用层估算；页面上展示的就是这里返回的值。
 * 用 JdbcTemplate 而不是 JPA：这些是跨表聚合与按日分组，写成 SQL 比拼 JPQL 更直观，也便于测试里用另一条
 * 独立的 SQL 去核对。所有 SQL 都是常量字符串，没有拼接用户输入。
 */
@Service
@Transactional(readOnly = true)
public class DashboardService {

    /** 趋势图的天数窗口，包含今天。 */
    public static final int TREND_DAYS = 14;

    public record Kpi(long users, long onSaleItems, long pendingItems, long orders, long completedOrders,
                      BigDecimal turnover, BigDecimal paidAmount, long paymentSucceeded, long paymentFailed,
                      long refundedOrders, BigDecimal refundedAmount, BigDecimal escrowBalance, BigDecimal heldAmount) {}

    public record DayPoint(LocalDate day, long newOrders, long completedOrders, BigDecimal turnover) {}

    public record Dashboard(Kpi kpi, List<DayPoint> trend, Map<String, Long> orderStatus, Map<String, Long> itemStatus,
                            List<Map<String, Object>> topCategories, List<Map<String, Object>> recentAudits) {}

    private final JdbcTemplate jdbc;
    private final AdminPermissionService permissions;

    public DashboardService(JdbcTemplate jdbc, AdminPermissionService permissions) {
        this.jdbc = jdbc;
        this.permissions = permissions;
    }

    public Dashboard load(Long viewerId) {
        return new Dashboard(kpi(), trend(), countBy("select status, count(*) from orders group by status"),
                countBy("select status, count(*) from items group by status"), topCategories(),
                permissions.has(viewerId, AdminPermission.AUDIT) ? recentAudits() : List.of());
    }

    public Kpi kpi() {
        // 成交额=已完成订单金额；已付款金额=已付款与已完成订单金额之和（买家已付、尚未必收货的资金）。
        // 退款金额=已退款订单金额；担保户余额=账本里担保户全部分录之和；在担保金额=仍处于已付款状态的订单金额之和。
        // 担保户余额与在担保金额是两条独立的查询（一条查账本，一条查订单），口径上应当相等，页面以此展示对账结果。
        return jdbc.queryForObject("""
                select (select count(*) from users),
                       (select count(*) from items where status = 'ON_SALE'),
                       (select count(*) from items where status = 'PENDING'),
                       (select count(*) from orders),
                       (select count(*) from orders where status = 'COMPLETED'),
                       (select coalesce(sum(amount), 0) from orders where status = 'COMPLETED'),
                       (select coalesce(sum(amount), 0) from orders where status in ('PAID', 'COMPLETED')),
                       (select count(*) from payments where status = 'SUCCEEDED'),
                       (select count(*) from payments where status = 'FAILED'),
                       (select count(*) from orders where status = 'REFUNDED'),
                       (select coalesce(sum(amount), 0) from orders where status = 'REFUNDED'),
                       (select coalesce(sum(e.amount), 0) from ledger_entries e
                          join ledger_accounts a on a.id = e.account_id where a.kind = 'ESCROW'),
                       (select coalesce(sum(amount), 0) from orders where status = 'PAID')
                """, (rs, i) -> new Kpi(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5),
                rs.getBigDecimal(6), rs.getBigDecimal(7), rs.getLong(8), rs.getLong(9),
                rs.getLong(10), rs.getBigDecimal(11), rs.getBigDecimal(12), rs.getBigDecimal(13)));
    }

    /**
     * 最近 TREND_DAYS 天的按日趋势。用 generate_series 生成连续日期再左连接，没有订单的日子也有一个 0 值的点，
     * 折线不会因为缺天而断开或失真。"当天完成"以 completed_at 的日期计，"当天新订单"以 created_at 的日期计。
     */
    public List<DayPoint> trend() {
        return jdbc.query("""
                with days as (
                    select d::date as day from generate_series(current_date - (? - 1), current_date, interval '1 day') d
                )
                select days.day,
                       (select count(*) from orders o where o.created_at::date = days.day),
                       (select count(*) from orders o where o.status = 'COMPLETED' and o.completed_at::date = days.day),
                       (select coalesce(sum(o.amount), 0) from orders o where o.status = 'COMPLETED' and o.completed_at::date = days.day)
                from days order by days.day
                """, (rs, i) -> new DayPoint(((Date) rs.getDate(1)).toLocalDate(), rs.getLong(2), rs.getLong(3),
                rs.getBigDecimal(4)), TREND_DAYS);
    }

    private Map<String, Long> countBy(String sql) {
        Map<String, Long> m = new LinkedHashMap<>();
        jdbc.query(sql, rs -> { m.put(rs.getString(1), rs.getLong(2)); });
        return m;
    }

    /** 在售商品数量最多的分类，前 5 个。 */
    List<Map<String, Object>> topCategories() {
        return jdbc.query("""
                select c.name, count(i.id) as cnt
                from categories c left join items i on i.category_id = c.id and i.status = 'ON_SALE'
                group by c.id, c.name order by cnt desc, c.name limit 5
                """, (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", rs.getString(1));
            row.put("count", rs.getLong(2));
            return row;
        });
    }

    private List<Map<String, Object>> recentAudits() {
        return jdbc.query("""
                select created_at, operator_name, action, target_type, target_id, detail
                from audit_logs order by created_at desc, id desc limit 8
                """, (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("at", rs.getTimestamp(1).toLocalDateTime().toString());
            row.put("operator", rs.getString(2));
            row.put("action", rs.getString(3));
            row.put("targetType", rs.getString(4));
            row.put("targetId", rs.getObject(5));
            row.put("detail", rs.getString(6));
            return row;
        });
    }
}
