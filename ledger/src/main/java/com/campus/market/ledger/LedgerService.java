package com.campus.market.ledger;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 担保复式账本的唯一对外入口。订单模块在状态变更的同一事务里调用它，资金流向与订单状态同成功同失败。
 *
 * <p>三种账务，每笔都是两条符号相反的分录：
 * <ul>
 *   <li>PAYMENT 付款：渠道户 -金额，担保户 +金额</li>
 *   <li>RELEASE 放款（交易完成）：担保户 -金额，卖家户 +金额</li>
 *   <li>REFUND 退款：担保户 -金额，渠道户 +金额</li>
 * </ul>
 * 平衡（每笔账务分录之和为 0）、只追加（分录与账务不可改不可删）、同一订单同类账务至多一笔，
 * 三条不变量都由数据库约束与触发器保证（见迁移 V4），本类的代码即使有 bug 也无法写出不平衡或重复的账。
 *
 * <p>模块边界：只依赖 JdbcTemplate，不引用订单、用户等业务类型，参数全是编号与金额。
 */
@Service
@Transactional
public class LedgerService {

    public static final String CHANNEL = "CHANNEL";
    public static final String ESCROW = "ESCROW";

    public record Entry(String account, BigDecimal amount) {}

    public record Txn(Long id, String kind, Long orderId, String memo, java.time.LocalDateTime createdAt,
                      List<Entry> entries) {}

    private final JdbcTemplate jdbc;

    public LedgerService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 付款入担保：渠道户出、担保户入。 */
    public void recordPayment(Long orderId, BigDecimal amount, String memo) {
        post("PAYMENT", orderId, memo, CHANNEL, ESCROW, amount);
    }

    /** 放款：担保户出、卖家户入。 */
    public void release(Long orderId, Long sellerId, BigDecimal amount, String memo) {
        post("RELEASE", orderId, memo, ESCROW, userAccount(sellerId), amount);
    }

    /** 退款：担保户出、渠道户入。 */
    public void refund(Long orderId, BigDecimal amount, String memo) {
        post("REFUND", orderId, memo, ESCROW, CHANNEL, amount);
    }

    /** 从 from 户转 amount 到 to 户。唯一索引 (order_id, kind) 使同一订单的同类账务重复写入失败。 */
    private void post(String kind, Long orderId, String memo, String fromCode, String toCode, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("账务金额必须为正数: " + amount);
        }
        Long txnId = jdbc.queryForObject("insert into ledger_txns (kind, order_id, memo) values (?, ?, ?) returning id",
                Long.class, kind, orderId, memo);
        jdbc.update("insert into ledger_entries (txn_id, account_id, amount) values (?, ?, ?)",
                txnId, accountId(fromCode), amount.negate());
        jdbc.update("insert into ledger_entries (txn_id, account_id, amount) values (?, ?, ?)",
                txnId, accountId(toCode), amount);
    }

    private Long accountId(String code) {
        return jdbc.queryForObject("select id from ledger_accounts where code = ?", Long.class, code);
    }

    /** 卖家户按需创建；并发创建同一账户靠 ON CONFLICT 去重。返回账户编码。 */
    private String userAccount(Long userId) {
        String code = "USER:" + userId;
        jdbc.update("insert into ledger_accounts (code, kind, user_id) values (?, 'USER', ?) on conflict (code) do nothing",
                code, userId);
        return code;
    }

    @Transactional(readOnly = true)
    public BigDecimal balance(String code) {
        return jdbc.queryForObject("""
                select coalesce(sum(e.amount), 0) from ledger_entries e
                join ledger_accounts a on a.id = e.account_id where a.code = ?
                """, BigDecimal.class, code);
    }

    @Transactional(readOnly = true)
    public BigDecimal userBalance(Long userId) {
        return balance("USER:" + userId);
    }

    /** 所有卖家户余额之和（已放款给卖家的钱）。 */
    @Transactional(readOnly = true)
    public BigDecimal totalSellerBalance() {
        return jdbc.queryForObject("""
                select coalesce(sum(e.amount), 0) from ledger_entries e
                join ledger_accounts a on a.id = e.account_id where a.kind = 'USER'
                """, BigDecimal.class);
    }

    /** 全账本分录之和。复式记账下恒为 0，是一道独立于触发器的对账。 */
    @Transactional(readOnly = true)
    public BigDecimal grandTotal() {
        return jdbc.queryForObject("select coalesce(sum(amount), 0) from ledger_entries", BigDecimal.class);
    }

    @Transactional(readOnly = true)
    public List<Txn> recentTxns(int limit) {
        List<Txn> heads = jdbc.query("select id, kind, order_id, memo, created_at from ledger_txns order by id desc limit ?",
                (rs, i) -> new Txn(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getString(4),
                        rs.getTimestamp(5).toLocalDateTime(), List.of()), limit);
        return heads.stream().map(t -> new Txn(t.id(), t.kind(), t.orderId(), t.memo(), t.createdAt(), entriesOf(t.id())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Txn> txnsOfOrder(Long orderId) {
        List<Txn> heads = jdbc.query("select id, kind, order_id, memo, created_at from ledger_txns where order_id = ? order by id",
                (rs, i) -> new Txn(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getString(4),
                        rs.getTimestamp(5).toLocalDateTime(), List.of()), orderId);
        return heads.stream().map(t -> new Txn(t.id(), t.kind(), t.orderId(), t.memo(), t.createdAt(), entriesOf(t.id())))
                .toList();
    }

    private List<Entry> entriesOf(Long txnId) {
        return jdbc.query("""
                select a.code, e.amount from ledger_entries e join ledger_accounts a on a.id = e.account_id
                where e.txn_id = ? order by e.amount
                """, (rs, i) -> new Entry(rs.getString(1), rs.getBigDecimal(2)), txnId);
    }
}
