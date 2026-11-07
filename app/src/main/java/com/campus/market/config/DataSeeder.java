package com.campus.market.config;

import com.campus.market.domain.*;
import com.campus.market.repository.*;
import com.campus.market.service.*;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** 演示数据：仅当 users 表为空且 app.seed.enabled=true 时写入。口令必须由配置提供（本机演示见 demo 配置），不写死在代码里。 */
@Component
public class DataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final AppProperties props;
    private final UserRepository userRepo;
    private final UserService userService;
    private final CategoryRepository categoryRepo;
    private final ItemRepository itemRepo;
    private final CampusVerifyService campusVerify;
    private final SellerApplicationService sellerApplications;
    private final ImageStorageService storage;
    private final OrderService orderService;
    private final SocialService socialService;
    private final AdminOperationService adminOps;
    private final MeetupPointRepository meetupRepo;
    private final TransactionTemplate tx;

    public DataSeeder(AppProperties props, UserRepository userRepo, UserService userService,
                      CategoryRepository categoryRepo, ItemRepository itemRepo, ImageStorageService storage,
                      CampusVerifyService campusVerify, SellerApplicationService sellerApplications,
                      OrderService orderService, SocialService socialService, AdminOperationService adminOps,
                      MeetupPointRepository meetupRepo, TransactionTemplate tx) {
        this.props = props;
        this.userRepo = userRepo;
        this.userService = userService;
        this.categoryRepo = categoryRepo;
        this.itemRepo = itemRepo;
        this.campusVerify = campusVerify;
        this.sellerApplications = sellerApplications;
        this.storage = storage;
        this.orderService = orderService;
        this.socialService = socialService;
        this.adminOps = adminOps;
        this.meetupRepo = meetupRepo;
        this.tx = tx;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!props.getSeed().isEnabled() || userRepo.count() > 0) {
            return;
        }
        // 开启演示数据却没给口令时直接失败，不能用空口令或代码里的默认值建出可登录的管理员。
        if (props.getSeed().getAdminPassword().isBlank() || props.getSeed().getUserPassword().isBlank()) {
            throw new IllegalStateException("已开启演示数据（SEED_ENABLED），但未配置 SEED_ADMIN_PASSWORD / SEED_USER_PASSWORD");
        }

        User admin = userService.createWithRole("admin", props.getSeed().getAdminPassword(), "系统管理员", null, Role.ADMIN);
        User reviewer = userService.createWithRole("reviewer", props.getSeed().getAdminPassword(), "内容审核员", null, Role.ADMIN);
        User support = userService.createWithRole("support", props.getSeed().getAdminPassword(), "纠纷客服", null, Role.ADMIN);
        userService.setAdminRole(admin.getId(), reviewer.getId(), AdminRole.REVIEWER);
        userService.setAdminRole(admin.getId(), support.getId(), AdminRole.SUPPORT);
        String pw = props.getSeed().getUserPassword();
        User zhang = userService.register("zhangsan", pw, "张三", "微信 zhangsan_wx");
        User li = userService.register("lisi", pw, "李四", "QQ 10001001");
        User wang = userService.register("wangwu", pw, "王五", "手机 138****0001");
        User banned = userService.register("zhaoliu", pw, "赵六", null);

        // 三个卖家走真实的认证与审核流程（外部接口是模拟实现）：库里的状态不是直接 update 出来的。
        for (User u : List.of(zhang, li, wang)) {
            var sent = campusVerify.sendCode(u.getId(), CampusCredential.Kind.EMAIL, u.getUsername() + "@campus.edu.cn");
            campusVerify.verify(u.getId(), CampusCredential.Kind.EMAIL, u.getUsername() + "@campus.edu.cn", sent.code());
            var app = sellerApplications.apply(u.getId(), u.getNickname(), null, "图书馆门口、食堂门口", u.getContact(), true);
            sellerApplications.approve(admin.getId(), app.getId());
        }
        // 赵六故意停在"已认证、未申请卖家"，用来演示发布入口的引导卡片。
        var sentBanned = campusVerify.sendCode(banned.getId(), CampusCredential.Kind.EMAIL, "zhaoliu@campus.edu.cn");
        campusVerify.verify(banned.getId(), CampusCredential.Kind.EMAIL, "zhaoliu@campus.edu.cn", sentBanned.code());

        List<String> catNames = List.of("教材书籍", "数码电子", "生活用品", "运动器材", "服饰鞋包", "其他");
        for (int i = 0; i < catNames.size(); i++) {
            categoryRepo.save(new Category(catNames.get(i), i + 1));
        }
        Category book = byName("教材书籍"), digital = byName("数码电子"), life = byName("生活用品"),
                sport = byName("运动器材"), cloth = byName("服饰鞋包");

        Item i1 = item(zhang, book, "高等数学（同济第七版）上下册", "九成新，有少量铅笔笔记，适合大一大二使用。", "25.00", ItemCondition.LIKE_NEW, "calculus-books.png");
        Item i2 = item(zhang, digital, "罗技 MX Master 3 无线鼠标", "用了一年，功能正常，附带接收器和充电线。", "260.00", ItemCondition.GOOD, "wireless-mouse.png");
        Item i3 = item(li, life, "宿舍小型折叠电风扇", "USB 充电，三档风速，毕业清仓。", "30.00", ItemCondition.GOOD, "folding-fan.png");
        Item i4 = item(li, sport, "李宁羽毛球拍（含两个拍套）", "全碳素，穿线一次，打了半年。", "80.00", ItemCondition.LIKE_NEW, "badminton-racket.png");
        Item i5 = item(wang, digital, "二手 iPad 第九代 64G", "无拆无修，电池健康 91%，送保护壳。", "1500.00", ItemCondition.LIKE_NEW, "tablet.png");
        Item i6 = item(wang, book, "大学英语六级真题试卷合集", "近五年真题，未写答案。", "12.00", ItemCondition.NEW, "english-exam-papers.png");
        Item i7 = item(li, cloth, "冬季加厚羽绒服 L 码", "穿过一个冬天，干洗过。", "120.00", ItemCondition.FAIR, "down-jacket.png");
        Item i8 = item(zhang, life, "台灯（可调光，护眼）", "宿舍书桌用，带 USB 接口。", "35.00", ItemCondition.GOOD, "desk-lamp.png");
        Item i9 = item(wang, sport, "篮球（斯伯丁 7 号）", "室内外通用，磨损较小。", "55.00", ItemCondition.GOOD, "basketball.png");
        Item i10 = item(li, digital, "机械键盘 青轴 87 键", "有轻微使用痕迹，键帽完整。", "90.00", ItemCondition.GOOD, "mechanical-keyboard.png");

        // 审核：i1..i9 通过；i10 保持待审核；另有一件被驳回
        for (Item it : List.of(i1, i2, i3, i4, i5, i6, i7, i8, i9)) {
            adminOps.approveItem(admin.getId(), it.getId());
        }
        Item bad = item(wang, life, "不明来源充电宝", "没有任何标识。", "10.00", ItemCondition.FAIR, "unbranded-power-bank.png");
        adminOps.rejectItem(admin.getId(), bad.getId(), "缺少品牌与规格信息，且图片无法体现商品实物，请补充后重新提交");

        // 订单：覆盖五种状态（均通过真实服务层产生）；面交点用迁移自带的初始地点
        Long meet = meetupRepo.findAllByOrderBySortOrderAscIdAsc().get(0).getId();
        TradeOrder done = orderService.place(li.getId(), i1.getId(), meet, null);       // 李四买 高数 -> 已完成
        orderService.pay(li.getId(), done.getId());
        orderService.confirm(li.getId(), done.getId());
        TradeOrder paid = orderService.place(wang.getId(), i2.getId(), meet, null);     // 王五买 鼠标 -> 已付款
        orderService.pay(wang.getId(), paid.getId());
        orderService.place(zhang.getId(), i5.getId(), meet, null);                      // 张三买 iPad -> 待付款
        TradeOrder cancelled = orderService.place(zhang.getId(), i4.getId(), meet, null); // 张三买 球拍 -> 已取消(商品回到在售)
        orderService.cancel(zhang.getId(), cancelled.getId());
        TradeOrder refunded = orderService.place(li.getId(), i6.getId(), meet, null);   // 李四买 真题 -> 卖家退款 -> 已退款(商品回到在售)
        orderService.pay(li.getId(), refunded.getId());
        orderService.refund(wang.getId(), refunded.getId());

        // 收藏与留言
        socialService.toggleFavorite(zhang.getId(), i3.getId());
        socialService.toggleFavorite(zhang.getId(), i9.getId());
        socialService.toggleFavorite(li.getId(), i8.getId());
        Comment c1 = socialService.addComment(zhang.getId(), i3.getId(), "风扇还能正常用吗？可以当面验货吗？");
        socialService.reply(li.getId(), c1.getId(), "可以的，周末在图书馆门口当面交易。");
        socialService.addComment(wang.getId(), i3.getId(), "能便宜 5 块吗？");
        socialService.addComment(li.getId(), i9.getId(), "篮球气足吗？");

        adminOps.publishAnnouncement(admin.getId(), "平台使用须知", "请在校内当面验货交易；付款功能为模拟支付，仅用于演示，不会产生真实扣款。");
        adminOps.publishAnnouncement(admin.getId(), "期末清仓季开始", "毕业生可发布闲置教材与生活用品，审核通常在一个工作日内完成。");

        adminOps.setUserEnabled(admin.getId(), banned.getId(), false);
        log.info("演示数据已写入");
    }

    private Category byName(String name) {
        return categoryRepo.findAll().stream().filter(c -> c.getName().equals(name)).findFirst().orElseThrow();
    }

    private Item item(User seller, Category cat, String title, String desc, String price, ItemCondition cond, String image)
            throws Exception {
        String file;
        try (InputStream in = new ClassPathResource("demo-images/" + image).getInputStream()) {
            file = storage.storeBytes(in.readAllBytes(), "png");
        }
        return tx.execute(status -> {
            Item it = new Item();
            it.setSeller(seller);
            it.setCategory(cat);
            it.setTitle(title);
            it.setDescription(desc);
            it.setPrice(new BigDecimal(price));
            it.setCondition(cond);
            it.setStatus(ItemStatus.PENDING);
            it.getImages().add(new ItemImage(it, file, 0));
            return itemRepo.save(it);
        });
    }
}
