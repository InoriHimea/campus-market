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
    void upgradeV10AddsAnalyticsWithoutInventingHistory() throws Exception {
        flyway("10").migrate();
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            s.execute("insert into users(username,password_hash,nickname,role,admin_role) values ('legacy','h','旧用户','USER','NONE')");
        }
        assertThat(flyway("11").migrate().success).isTrue();
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            var rs = s.executeQuery("select count(*) from analytics_events");
            rs.next(); assertThat(rs.getLong(1)).isZero();
            rs = s.executeQuery("select nickname from users where username='legacy'");
            rs.next(); assertThat(rs.getString(1)).isEqualTo("旧用户");
            rs = s.executeQuery("select count(*) from flyway_schema_history where version='11' and success");
            rs.next(); assertThat(rs.getLong(1)).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("V9 已有管理员和用户升级 V10：保留账户资料，ADMIN 回填 SUPER，USER 回填 NONE")
    void upgradeV9BackfillsAdminRoles() throws Exception {
        flyway("9").migrate();
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            s.execute("insert into users(username,password_hash,nickname,role,enabled) values "
                    + "('legacy_admin','admin_hash','旧管理员','ADMIN',true),"
                    + "('disabled_admin','disabled_hash','停用管理员','ADMIN',false),"
                    + "('legacy_user','user_hash','旧用户','USER',true)");
        }
        assertThat(flyway("10").migrate().success).isTrue();
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            var rs = s.executeQuery("select username,password_hash,nickname,role,admin_role,enabled from users order by username");
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("username")).isEqualTo("disabled_admin");
            assertThat(rs.getString("password_hash")).isEqualTo("disabled_hash");
            assertThat(rs.getString("role")).isEqualTo("ADMIN");
            assertThat(rs.getString("admin_role")).isEqualTo("SUPER");
            assertThat(rs.getBoolean("enabled")).isFalse();
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("username")).isEqualTo("legacy_admin");
            assertThat(rs.getString("nickname")).isEqualTo("旧管理员");
            assertThat(rs.getString("password_hash")).isEqualTo("admin_hash");
            assertThat(rs.getString("role")).isEqualTo("ADMIN");
            assertThat(rs.getString("admin_role")).isEqualTo("SUPER");
            assertThat(rs.getBoolean("enabled")).isTrue();
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("username")).isEqualTo("legacy_user");
            assertThat(rs.getString("password_hash")).isEqualTo("user_hash");
            assertThat(rs.getString("nickname")).isEqualTo("旧用户");
            assertThat(rs.getString("role")).isEqualTo("USER");
            assertThat(rs.getString("admin_role")).isEqualTo("NONE");
            assertThat(rs.getBoolean("enabled")).isTrue();
            assertThat(rs.next()).isFalse();
        }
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
    @DisplayName("V5 带商品、订单与收藏升级 V6：保留资料，回填原价与在售期限，新状态与日志可用")
    void upgradePopulatedV5ItemLifecycle() throws Exception {
        flyway("5").migrate();
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            s.execute("insert into users(username,password_hash,nickname,role) values ('s','h','卖家','USER'),('b','h','买家','USER')");
            s.execute("insert into categories(name) values ('c')");
            s.execute("insert into items(seller_id,category_id,title,description,price,item_condition,status) values "
                    + "(1,1,'在售','旧描述',10,'GOOD','ON_SALE'),(1,1,'锁定','d',20,'GOOD','LOCKED'),"
                    + "(1,1,'待审','d',30,'GOOD','PENDING'),(1,1,'下架','d',40,'GOOD','OFF_SHELF')");
            s.execute("insert into item_images(item_id,file_name,sort_order) values (1,'old.png',0)");
            s.execute("insert into favorites(user_id,item_id) values (2,1)");
            s.execute("insert into orders(order_no,item_id,buyer_id,seller_id,amount,status) values ('V5',2,2,1,20,'PENDING_PAYMENT')");
        }
        assertThat(flyway(null).migrate().success).isTrue();
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            var rs = s.executeQuery("select count(*) from items where origin_price=price and negotiable=false and refreshed_at is null and off_shelf_reason is null");
            rs.next(); assertThat(rs.getInt(1)).isEqualTo(4);
            rs = s.executeQuery("select count(*) from items where status='ON_SALE' and expire_at between now()+interval '29 days' and now()+interval '31 days'");
            rs.next(); assertThat(rs.getInt(1)).isEqualTo(1);
            rs = s.executeQuery("select count(*) from items where status<>'ON_SALE' and expire_at is null");
            rs.next(); assertThat(rs.getInt(1)).isEqualTo(3);
            rs = s.executeQuery("select i.description, im.file_name, (select count(*) from favorites), (select amount from orders where order_no='V5') "
                    + "from items i join item_images im on im.item_id=i.id where i.id=1");
            rs.next(); assertThat(rs.getString(1)).isEqualTo("旧描述");
            assertThat(rs.getString(2)).isEqualTo("old.png");
            assertThat(rs.getInt(3)).isEqualTo(1);
            assertThat(rs.getBigDecimal(4)).isEqualByComparingTo("20");
            s.execute("update items set status='DRAFT' where id=3");
            s.execute("insert into item_price_history(item_id,old_price,new_price) values (1,10,9)");
            s.execute("insert into item_refresh_log(item_id,user_id) values (1,1)");
            s.execute("insert into item_lifecycle_log(item_id,action) values (1,'EXPIRED')");
        }
    }

    @Test
    @DisplayName("V6 留言与回复升级 V7：历史内容默认通过，敏感词策略入库且可编辑删除")
    void upgradePopulatedV6Moderation() throws Exception {
        flyway("6").migrate();
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            s.execute("insert into users(username,password_hash,nickname,role) values ('s','h','卖家','USER'),('b','h','买家','USER')");
            s.execute("insert into categories(name) values ('c')");
            s.execute("insert into items(seller_id,category_id,title,description,price,item_condition,status) values (1,1,'历史教材','旧描述',10,'GOOD','ON_SALE')");
            s.execute("insert into comments(item_id,author_id,content,reply,replied_at) values (1,2,'历史问题','历史回复',now()),(1,2,'尚未回复',null,null)");
        }
        assertThat(flyway("7").migrate().success).isTrue();
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            var rs = s.executeQuery("select content,reply,moderation_status,reply_moderation_status from comments order by id");
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1)).isEqualTo("历史问题");
            assertThat(rs.getString(2)).isEqualTo("历史回复");
            assertThat(rs.getString(3)).isEqualTo("APPROVED");
            assertThat(rs.getString(4)).isEqualTo("APPROVED");
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1)).isEqualTo("尚未回复");
            assertThat(rs.getString(2)).isNull();
            assertThat(rs.getString(3)).isEqualTo("APPROVED");
            assertThat(rs.getString(4)).isNull();
            rs = s.executeQuery("select word,strategy,enabled from sensitive_words order by id");
            java.util.Map<String, String> rules = new java.util.LinkedHashMap<>();
            while (rs.next()) {
                rules.put(rs.getString(1), rs.getString(2));
                assertThat(rs.getBoolean(3)).isTrue();
            }
            assertThat(rules).containsExactlyInAnyOrderEntriesOf(java.util.Map.ofEntries(
                    java.util.Map.entry("代考", "BLOCK"), java.util.Map.entry("枪手", "BLOCK"),
                    java.util.Map.entry("银行卡出租", "BLOCK"), java.util.Map.entry("套现", "BLOCK"),
                    java.util.Map.entry("走私", "REVIEW"), java.util.Map.entry("发票", "REVIEW"),
                    java.util.Map.entry("处方药", "REVIEW"), java.util.Map.entry("外挂", "REVIEW"),
                    java.util.Map.entry("http://", "BLOCK"), java.util.Map.entry("https://", "BLOCK"),
                    java.util.Map.entry("www.", "BLOCK"), java.util.Map.entry("加微信", "BLOCK"),
                    java.util.Map.entry("加QQ", "BLOCK"), java.util.Map.entry("支付宝转账", "BLOCK"),
                    java.util.Map.entry("二维码", "REVIEW"), java.util.Map.entry("扫码", "REVIEW"),
                    java.util.Map.entry("pay码", "REVIEW")));
            rs = s.executeQuery("select count(*) from review_queue");
            rs.next(); assertThat(rs.getInt(1)).isZero();
            // There is no immutable hard-coded policy: seeded rules remain normal mutable rows.
            s.execute("update sensitive_words set strategy='REVIEW',enabled=false where word='代考'");
            s.execute("delete from sensitive_words where word='https://'");
            s.execute("insert into sensitive_words(word,strategy) values ('新增规则','BLOCK')");
            rs = s.executeQuery("select strategy,enabled from sensitive_words where word='代考'");
            rs.next(); assertThat(rs.getString(1)).isEqualTo("REVIEW"); assertThat(rs.getBoolean(2)).isFalse();
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> s.execute(
                    "insert into sensitive_words(word,strategy) values ('非法策略','ALLOW')")).isInstanceOf(java.sql.SQLException.class);
        }
    }

    @Test
    void upgradePopulatedV7AddsPrivateTradingWithoutChangingExistingData() throws Exception {
        flyway("7").migrate();
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            s.execute("insert into users(username,password_hash,nickname,role) values ('s','h','卖家','USER'),('b','h','买家','USER')");
            s.execute("insert into categories(name) values ('c')");
            s.execute("insert into items(seller_id,category_id,title,description,price,origin_price,item_condition,status) values (1,1,'V7商品','历史描述',20,20,'GOOD','LOCKED')");
            s.execute("insert into orders(order_no,item_id,buyer_id,seller_id,amount,status,paid_at) values ('V7PAID',1,2,1,20,'PAID',now())");
            s.execute("insert into comments(item_id,author_id,content,moderation_status) values (1,2,'历史待审发票','PENDING')");
            s.execute("insert into review_queue(target_type,target_id,item_id,title,content,images,risk,hits) values ('COMMENT',1,1,'V7商品','历史待审发票','[]','MEDIUM','[]')");
        }
        assertThat(flyway(null).migrate().success).isTrue();
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            var rs = s.executeQuery("select amount,status from orders where order_no='V7PAID'");
            rs.next(); assertThat(rs.getBigDecimal(1)).isEqualByComparingTo("20"); assertThat(rs.getString(2)).isEqualTo("PAID");
            rs = s.executeQuery("select content,moderation_status from comments where id=1");
            rs.next(); assertThat(rs.getString(1)).isEqualTo("历史待审发票"); assertThat(rs.getString(2)).isEqualTo("PENDING");
            for (String table : new String[]{"conversations","messages","appointments","price_offers"}) {
                rs = s.executeQuery("select count(*) from " + table); rs.next(); assertThat(rs.getLong(1)).isZero();
            }
            s.execute("insert into conversations(item_id,buyer_id,seller_id) values(1,2,1)");
            s.execute("insert into messages(conversation_id,sender_id,kind,content,moderation_status) values(1,2,'TEXT','私密消息','PENDING')");
            s.execute("insert into review_queue(target_type,target_id,item_id,title,content,images,risk,hits) values ('MESSAGE',1,1,'V7商品','私密消息','[]','MEDIUM','[]')");
            s.execute("insert into appointments(order_id,point_id,scheduled_at,status,proposer_id) select 1,id,now()+interval '1 day','PROPOSED',2 from meetup_points order by id limit 1");
            s.execute("insert into price_offers(item_id,buyer_id,amount,status,expires_at,meetup_point_id) select 1,2,15,'PENDING',now()+interval '1 day',id from meetup_points order by id limit 1");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> s.execute("insert into conversations(item_id,buyer_id,seller_id) values(1,2,1)"))
                    .hasMessageContaining("uk_conversation_item_buyer");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> s.execute("insert into messages(conversation_id,sender_id,kind,content,moderation_status) values(1,2,'IMAGE','fake','APPROVED')"))
                    .hasMessageContaining("ck_message_body");
        }
    }

    @Test
    @DisplayName("V8 已有聊天及历史交易升级 V9：保留私密数据，按真实终态时间回填信用与取消连击")
    void upgradePopulatedV8BackfillsCreditChronologicallyAndPreservesChat() throws Exception {
        flyway("8").migrate();
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            s.execute("insert into users(username,password_hash,nickname,role) values ('s','h','卖家','USER'),('b','h','买家','USER')");
            s.execute("insert into categories(name) values ('c')");
            // Deliberately insert out of terminal-time order: migration must not use identity chronology.
            String[] states = {"COMPLETED", "CANCELLED", "CANCELLED", "CANCELLED", "CANCELLED", "CANCELLED", "CANCELLED", "CANCELLED", "REFUNDED"};
            int[] days = {4, 1, 2, 3, 5, 6, 7, 8, 9};
            for (int i = 0; i < states.length; i++) {
                int id = i + 1;
                String time = "timestamp '2025-01-" + String.format("%02d", days[i]) + " 12:34:56'";
                s.execute("insert into items(seller_id,category_id,title,description,price,origin_price,item_condition,status) values (1,1,'历史" + id + "','描述',20,20,'GOOD','" + (i == 0 ? "SOLD" : "ON_SALE") + "')");
                String terminal = i == 0 ? ",paid_at,completed_at" : i == 8 ? ",paid_at,refunded_at" : ",cancelled_at,cancel_reason";
                String values = i == 0 || i == 8 ? "," + time + "," + time : "," + time + ",'" + (i == 7 ? "EXPIRED" : "BUYER") + "'";
                s.execute("insert into orders(order_no,item_id,buyer_id,seller_id,amount,status,created_at" + terminal + ") values ('V8-" + id + "'," + id + ",2,1,20,'" + states[i] + "',timestamp '2024-12-01 01:02:03'" + values + ")");
            }
            s.execute("insert into conversations(item_id,buyer_id,seller_id,buyer_read_id,seller_read_id,last_message_at) values (1,2,1,1,0,timestamp '2025-02-01 10:00:00')");
            s.execute("insert into messages(conversation_id,sender_id,kind,content,moderation_status,created_at) values (1,2,'TEXT','历史私密文本','APPROVED',timestamp '2025-02-01 10:00:00')");
            s.execute("insert into messages(conversation_id,sender_id,kind,image_data,image_type,moderation_status) values (1,1,'IMAGE',decode('89504e470d0a1a0a','hex'),'image/png','PENDING')");
        }
        assertThat(flyway("9").migrate().success).isTrue();
        try (Connection c = DriverManager.getConnection(tmpUrl(), USER, PASS); Statement s = c.createStatement()) {
            var rs = s.executeQuery("select user_id,delta,created_at from credit_events where reason_code='ORDER_COMPLETED' order by user_id");
            assertThat(rs.next()).isTrue(); assertThat(rs.getLong(1)).isEqualTo(1); assertThat(rs.getInt(2)).isEqualTo(1);
            assertThat(rs.getTimestamp(3).toLocalDateTime()).isEqualTo(java.time.LocalDateTime.of(2025,1,4,12,34,56));
            assertThat(rs.next()).isTrue(); assertThat(rs.getLong(1)).isEqualTo(2); assertThat(rs.getInt(2)).isEqualTo(1);
            assertThat(rs.getTimestamp(3).toLocalDateTime()).isEqualTo(java.time.LocalDateTime.of(2025,1,4,12,34,56)); assertThat(rs.next()).isFalse();
            rs = s.executeQuery("select count(*),sum(delta) from credit_events where reason_code='ORDER_CANCELLED'");
            rs.next(); assertThat(rs.getInt(1)).isEqualTo(6); assertThat(rs.getInt(2)).isZero();
            rs = s.executeQuery("select count(*) from credit_events e join orders o on o.id=e.ref_id where e.reason_code='ORDER_CANCELLED' and e.user_id=o.buyer_id and e.created_at=o.cancelled_at and e.delta=0");
            rs.next(); assertThat(rs.getInt(1)).isEqualTo(6);
            rs = s.executeQuery("select ref_id,delta,created_at from credit_events where reason_code='CANCELLATION_STREAK' order by created_at");
            assertThat(rs.next()).isTrue(); assertThat(rs.getLong(1)).isEqualTo(4); assertThat(rs.getInt(2)).isEqualTo(-5);
            assertThat(rs.getTimestamp(3).toLocalDateTime()).isEqualTo(java.time.LocalDateTime.of(2025,1,3,12,34,56));
            assertThat(rs.next()).isTrue(); assertThat(rs.getLong(1)).isEqualTo(7); assertThat(rs.getInt(2)).isEqualTo(-5);
            assertThat(rs.getTimestamp(3).toLocalDateTime()).isEqualTo(java.time.LocalDateTime.of(2025,1,7,12,34,56)); assertThat(rs.next()).isFalse();
            rs = s.executeQuery("select count(*) from credit_events where ref_id in (8,9)"); rs.next(); assertThat(rs.getInt(1)).isZero();
            rs = s.executeQuery("select buyer_read_id,seller_read_id,last_message_at from conversations where id=1");
            rs.next(); assertThat(rs.getLong(1)).isEqualTo(1); assertThat(rs.getLong(2)).isZero();
            assertThat(rs.getTimestamp(3).toLocalDateTime()).isEqualTo(java.time.LocalDateTime.of(2025,2,1,10,0));
            rs = s.executeQuery("select content,moderation_status from messages where id=1"); rs.next();
            assertThat(rs.getString(1)).isEqualTo("历史私密文本"); assertThat(rs.getString(2)).isEqualTo("APPROVED");
            rs = s.executeQuery("select encode(image_data,'hex'),image_type,moderation_status from messages where id=2"); rs.next();
            assertThat(rs.getString(1)).isEqualTo("89504e470d0a1a0a"); assertThat(rs.getString(2)).isEqualTo("image/png"); assertThat(rs.getString(3)).isEqualTo("PENDING");
        }
        assertThat(flyway("9").migrate().migrationsExecuted).isZero();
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
