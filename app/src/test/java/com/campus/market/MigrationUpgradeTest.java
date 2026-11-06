package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 迁移升级测试：在一个<b>独立的临时库</b>里先只执行 V1，插入 V1 时代的真实数据（含已取消订单），
 * 再升级到最新版本，验证 V2 的回填与约束不会让带数据的旧库升级失败。
 * 不使用 Spring 上下文，也不碰共享的测试库。
 */
class MigrationUpgradeTest {

    private static final String BASE = System.getenv().getOrDefault("TEST_DB_URL", "jdbc:postgresql://127.0.0.1:55433/campus_market_test");
    private static final String USER = System.getenv().getOrDefault("TEST_DB_USER", "postgres");
    private static final String PASS = System.getenv().getOrDefault("TEST_DB_PASSWORD", "");
    private static final String DB = "campus_market_upgrade_tmp";

    private String adminUrl() { return BASE.substring(0, BASE.lastIndexOf('/') + 1) + "postgres"; }
    private String tmpUrl() { return BASE.substring(0, BASE.lastIndexOf('/') + 1) + DB; }

    private void adminExec(String sql) throws Exception {
        try (Connection c = DriverManager.getConnection(adminUrl(), USER, PASS); Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    @BeforeEach
    void createDb() throws Exception {
        adminExec("DROP DATABASE IF EXISTS " + DB + " WITH (FORCE)");
        adminExec("CREATE DATABASE " + DB);
    }

    @AfterEach
    void dropDb() throws Exception {
        adminExec("DROP DATABASE IF EXISTS " + DB + " WITH (FORCE)");
    }

    private Flyway flyway(String target) {
        // Flyway 的 target(String) 不接受 null；"latest" 表示迁移到最新版本。
        return Flyway.configure().dataSource(tmpUrl(), USER, PASS).locations("classpath:db/migration")
                .target(target == null ? "latest" : target).load();
    }

    @Test
    @DisplayName("V1 库里已有已取消订单时升级到 V2：回填 cancel_reason=BUYER，新约束生效，其余订单不受影响")
    void upgradeWithExistingCancelledOrders() throws Exception {
        flyway("1").migrate();
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            s.execute("insert into users(username,password_hash,nickname,role) values "
                    + "('s','h','卖家','USER'),('b','h','买家','USER')");
            s.execute("insert into categories(name) values ('c')");
            s.execute("insert into items(seller_id,category_id,title,description,price,item_condition,status) values "
                    + "(1,1,'t1','d',10,'GOOD','ON_SALE'),(1,1,'t2','d',20,'GOOD','LOCKED')");
            s.execute("insert into orders(order_no,item_id,buyer_id,seller_id,amount,status,cancelled_at) values "
                    + "('N1',1,2,1,10,'CANCELLED',now())");
            s.execute("insert into orders(order_no,item_id,buyer_id,seller_id,amount,status) values "
                    + "('N2',2,2,1,20,'PENDING_PAYMENT')");
        }

        var result = flyway(null).migrate();
        assertThat(result.success).isTrue();

        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            var rs = s.executeQuery("select order_no, status, cancel_reason from orders order by order_no");
            rs.next(); assertThat(rs.getString(3)).isEqualTo("BUYER");
            rs.next(); assertThat(rs.getString(2)).isEqualTo("PENDING_PAYMENT"); assertThat(rs.getString(3)).isNull();
            for (String t : new String[] {"audit_logs", "login_attempts"}) {
                var r = s.executeQuery("select to_regclass('" + t + "') is not null");
                r.next(); assertThat(r.getBoolean(1)).as(t).isTrue();
            }
        }
    }

    @Test
    @DisplayName("接入旧库：用 schema.sql 时代建好的库(无 Flyway 历史表)以 baseline=1 接入，只执行 V1 之后的全部迁移")
    void baselineExistingLegacyDatabase() throws Exception {
        flyway("1").migrate(); // 用 V1 造出与旧 schema.sql 等价的表结构
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            s.execute("drop table flyway_schema_history");
        }
        var fw = Flyway.configure().dataSource(tmpUrl(), USER, PASS).locations("classpath:db/migration")
                .baselineOnMigrate(true).baselineVersion("1").load();
        // 期望执行的迁移数 = 版本号大于 1 的脚本数，从迁移目录实际计数，新增迁移时无需改本测试。
        long expected = java.util.Arrays.stream(fw.info().pending())
                .filter(i -> i.getVersion() != null && i.getVersion().compareTo(org.flywaydb.core.api.MigrationVersion.fromVersion("1")) > 0)
                .count();
        assertThat(expected).as("V1 之后至少还有一个迁移").isGreaterThanOrEqualTo(2);
        var result = fw.migrate();
        assertThat(result.success).isTrue();
        assertThat(result.migrationsExecuted).isEqualTo((int) expected);
        assertThat(fw.info().current().getVersion()).isEqualTo(fw.info().all()[fw.info().all().length - 1].getVersion());
        // V1 脚本没有被重新执行：它在历史里是 BASELINE_IGNORED，并另有一条类型为 BASELINE 的基线记录。
        var all = java.util.Arrays.asList(fw.info().all());
        assertThat(all).anySatisfy(i -> {
            assertThat(i.getVersion().getVersion()).isEqualTo("1");
            assertThat(i.getState().name()).isEqualTo("BASELINE_IGNORED");
        });
        assertThat(all).anySatisfy(i -> assertThat(i.getType().name()).isEqualTo("BASELINE"));
    }

    @Test
    @DisplayName("V3 库里已有已付款与已完成订单时升级到 V4：账本回填后担保户余额等于已付款订单金额、卖家户等于已完成金额，全账本平衡，旧订单可退款")
    void upgradeBackfillsLedgerFromV3Orders() throws Exception {
        flyway("3").migrate();
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            s.execute("insert into users(username,password_hash,nickname,role) values "
                    + "('s','h','卖家','USER'),('b','h','买家','USER')");
            s.execute("insert into categories(name) values ('c')");
            s.execute("insert into items(seller_id,category_id,title,description,price,item_condition,status) values "
                    + "(1,1,'t1','d',100,'GOOD','SOLD'),(1,1,'t2','d',50.5,'GOOD','LOCKED'),(1,1,'t3','d',20,'GOOD','LOCKED'),(1,1,'t4','d',9,'GOOD','ON_SALE')");
            s.execute("insert into orders(order_no,item_id,buyer_id,seller_id,amount,status,paid_at,completed_at) values "
                    + "('C1',1,2,1,100,'COMPLETED',now(),now())");
            s.execute("insert into orders(order_no,item_id,buyer_id,seller_id,amount,status,paid_at) values "
                    + "('P1',2,2,1,50.5,'PAID',now()),('P2',3,2,1,20,'PAID',now())");
        }

        assertThat(flyway(null).migrate().success).isTrue();

        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            var rs = s.executeQuery("select coalesce(sum(e.amount),0) from ledger_entries e join ledger_accounts a on a.id=e.account_id where a.code='ESCROW'");
            rs.next(); assertThat(rs.getBigDecimal(1)).as("担保户 = 已付款未完成").isEqualByComparingTo("70.50");
            rs = s.executeQuery("select coalesce(sum(e.amount),0) from ledger_entries e join ledger_accounts a on a.id=e.account_id where a.kind='USER'");
            rs.next(); assertThat(rs.getBigDecimal(1)).as("卖家户 = 已完成").isEqualByComparingTo("100.00");
            rs = s.executeQuery("select coalesce(sum(amount),0) from ledger_entries");
            rs.next(); assertThat(rs.getBigDecimal(1)).as("全账本平衡").isEqualByComparingTo("0");
            rs = s.executeQuery("select count(*) from ledger_txns");
            rs.next(); assertThat(rs.getInt(1)).as("3 笔付款 + 1 笔放款").isEqualTo(4);
            // 旧订单没有面交点与核销码，约束对它们成立；V4 的新约束不要求旧数据补列
            rs = s.executeQuery("select count(*) from orders where meetup_point_id is null and verify_code_hash is null");
            rs.next(); assertThat(rs.getInt(1)).isEqualTo(3);
            // 已退款需有退款时间：直接退款一个旧的已付款订单，约束与账本触发器都应通过
            s.execute("update orders set status='REFUNDED', refunded_at=now() where order_no='P2'");
            rs = s.executeQuery("select count(*) from orders where status='REFUNDED'");
            rs.next(); assertThat(rs.getInt(1)).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("V4 的订单约束：已退款必须有退款时间；核销码只能在已付款订单上；有核销时间的必须是已完成")
    void v4OrderConstraintsHold() throws Exception {
        flyway(null).migrate();
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            s.execute("insert into users(username,password_hash,nickname,role) values "
                    + "('s','h','卖家','USER'),('b','h','买家','USER')");
            s.execute("insert into categories(name) values ('c')");
            s.execute("insert into items(seller_id,category_id,title,description,price,item_condition,status) values "
                    + "(1,1,'t1','d',10,'GOOD','LOCKED')");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> s.execute(
                    "insert into orders(order_no,item_id,buyer_id,seller_id,amount,status) values ('R1',1,2,1,10,'REFUNDED')"))
                    .hasMessageContaining("ck_orders_refunded_at");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> s.execute(
                    "insert into orders(order_no,item_id,buyer_id,seller_id,amount,status,verify_code_hash) values ('R2',1,2,1,10,'PENDING_PAYMENT',repeat('a',64))"))
                    .hasMessageContaining("ck_orders_verify_code");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> s.execute(
                    "insert into orders(order_no,item_id,buyer_id,seller_id,amount,status,verified_at) values ('R3',1,2,1,10,'PAID',now())"))
                    .hasMessageContaining("ck_orders_verified_at");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> s.execute(
                    "insert into orders(order_no,item_id,buyer_id,seller_id,amount,status,meetup_point_id) values ('R4',1,2,1,10,'PENDING_PAYMENT',1)"))
                    .hasMessageContaining("ck_orders_meetup_pair");
        }
    }

    @Test
    @DisplayName("已应用的迁移被改动会被 Flyway 校验发现(校验和不一致)")
    void tamperedMigrationIsDetected() throws Exception {
        flyway(null).migrate();
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            s.execute("update flyway_schema_history set checksum = checksum + 1 where version = '1'");
        }
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> flyway(null).validate())
                .hasMessageContaining("checksum");
    }
}
