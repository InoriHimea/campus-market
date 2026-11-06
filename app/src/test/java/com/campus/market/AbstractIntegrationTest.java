package com.campus.market;

import com.campus.market.domain.*;
import com.campus.market.repository.*;
import com.campus.market.service.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** 所有集成测试连接真实 PostgreSQL（不是 H2），每个用例前清空全部业务表。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
abstract class AbstractIntegrationTest {

    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected UserService userService;
    @Autowired protected ItemService itemService;
    @Autowired protected OrderService orderService;
    @Autowired protected SocialService socialService;
    @Autowired protected CategoryService categoryService;
    @Autowired protected AdminService adminService;
    @Autowired protected AdminOperationService adminOps;
    @Autowired protected com.campus.market.payment.PaymentService paymentService;
    @Autowired protected com.campus.market.payment.PaymentRepository paymentRepo;
    @Autowired protected com.campus.market.ledger.LedgerService ledger;
    @Autowired protected MeetupService meetupService;
    @Autowired protected com.campus.market.repository.MeetupPointRepository meetupRepo;
    @Autowired protected OrderExpiryService expiryService;
    @Autowired protected LoginThrottleService throttleService;
    @Autowired protected UserRepository userRepo;
    @Autowired protected ItemRepository itemRepo;
    @Autowired protected OrderRepository orderRepo;
    @Autowired protected CategoryRepository categoryRepo;

    @BeforeEach
    void cleanDatabase() {
        // 账本表带"只追加"的行级触发器，TRUNCATE 不触发行级触发器，测试清库借此重置；生产代码没有这条路径。
        // ledger_accounts 通过外键引用 users，TRUNCATE users CASCADE 会把它整张清空，连迁移预置的 CHANNEL/ESCROW 一起，
        // 所以清完后要把两个系统账户补回来。面交点是迁移预置数据，不清，只把启用状态还原。
        jdbc.execute("TRUNCATE TABLE ledger_entries, ledger_txns, payments, audit_logs, login_attempts, announcements, comments, favorites, orders, item_images, items, categories, users RESTART IDENTITY CASCADE");
        jdbc.update("insert into ledger_accounts (code, kind) values ('CHANNEL', 'CHANNEL'), ('ESCROW', 'ESCROW') on conflict (code) do nothing");
        jdbc.update("update meetup_points set enabled = true");
    }

    /** 测试默认的下单：选第一个启用的面交点。需要指定面交点的用例直接调用 orderService.place(buyer, item, point)。 */
    protected TradeOrder place(Long buyerId, Long itemId) {
        Long point = meetupService.listEnabled().get(0).getId();
        return orderService.place(buyerId, itemId, point);
    }

    protected User newUser(String username) {
        return userService.register(username, "Passw0rd!" + username, "昵称" + username, null);
    }

    protected User newAdmin(String username) {
        return userService.createWithRole(username, "Adm1n!" + username, "管理员", null, Role.ADMIN);
    }

    protected Category newCategory(String name) {
        return categoryService.create(name, 1);
    }

    /** 直接建一个在售商品（绕过上传，状态走真实的审核通过迁移）。 */
    protected Item onSaleItem(User seller, Category cat, String title, String price) {
        Item it = new Item();
        it.setSeller(seller);
        it.setCategory(cat);
        it.setTitle(title);
        it.setDescription("测试商品 " + title);
        it.setPrice(new BigDecimal(price));
        it.setCondition(ItemCondition.GOOD);
        it = itemRepo.save(it);
        itemService.approve(it.getId());
        return itemRepo.findById(it.getId()).orElseThrow();
    }

    protected ItemStatus statusOf(Long itemId) {
        return itemRepo.findById(itemId).orElseThrow().getStatus();
    }
}
