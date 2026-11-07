package com.campus.market.service;

import com.campus.market.domain.Notification;
import com.campus.market.domain.SellerApplication;
import com.campus.market.domain.SellerStatus;
import com.campus.market.domain.User;
import com.campus.market.repository.SellerApplicationRepository;
import com.campus.market.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 卖家资格申请与审核。状态机（需求文档 5.3）：
 * NONE → PENDING → APPROVED；PENDING → REJECTED（可重提）；APPROVED → SUSPENDED；REJECTED/PENDING 可撤回。
 *
 * <p>三条不变式，都由数据库约束兜底而非仅靠这里的判断：
 * 同一用户同时最多一条 PENDING（部分唯一索引）；APPROVED 必须有校园认证（CHECK）；
 * 已处理必须有处理人与时间、驳回必须有理由（CHECK）。
 * 这里的显式检查只是为了让错误信息可读，不是唯一防线。
 */
@Service
@Transactional
public class SellerApplicationService {

    public static final int PAGE_SIZE = 20;
    private static final int REAL_NAME_MAX = 30;
    private static final int MEET_PLACES_MAX = 200;

    private final SellerApplicationRepository applications;
    private final UserRepository users;
    private final NotificationService notifications;
    private final ItemService itemService;

    public SellerApplicationService(SellerApplicationRepository applications, UserRepository users,
                                    NotificationService notifications, ItemService itemService) {
        this.applications = applications;
        this.users = users;
        this.notifications = notifications;
        this.itemService = itemService;
    }

    /** 提交申请。必须已通过校园认证；已有待审申请时拒绝（不覆盖，避免审核员看到的内容在审核中途变化）。 */
    public SellerApplication apply(Long userId, String realName, String studentNo, String meetPlaces,
                                   String contact, boolean promise) {
        User u = users.findById(userId).orElseThrow(() -> new BusinessException("用户不存在"));
        if (u.getCampusVerifiedAt() == null) {
            throw new BusinessException("请先完成校园认证");
        }
        if (!promise) {
            throw new BusinessException("请勾选不售卖违禁品的承诺");
        }
        SellerStatus current = u.getSellerStatus();
        if (current == SellerStatus.APPROVED) {
            throw new BusinessException("卖家资格已通过，无需重复申请");
        }
        if (current == SellerStatus.PENDING) {
            throw new BusinessException("已有待审核的申请，请等待结果或先撤回");
        }
        String name = require(realName, "请填写真实姓名", REAL_NAME_MAX);
        String places = require(meetPlaces, "请填写常用面交地点", MEET_PLACES_MAX);

        SellerApplication a = new SellerApplication();
        a.setUserId(userId);
        a.setRealName(name);
        a.setStudentNo(blankToNull(studentNo, 20));
        a.setMeetPlaces(places);
        a.setContact(blankToNull(contact, 50));
        a.setPromise(true);
        a.setStatus(SellerApplication.Status.PENDING);
        a = applications.save(a);

        u.setSellerStatus(SellerStatus.PENDING);
        u.setSellerAppliedAt(a.getCreatedAt());
        u.setSellerReviewedAt(null);
        u.setSellerRejectReason(null);
        return a;
    }

    /** 撤回待审申请，回到 NONE；可再次提交。 */
    public void withdraw(Long userId, Long applicationId) {
        SellerApplication a = applications.findById(applicationId)
                .filter(x -> x.getUserId().equals(userId))
                .orElseThrow(() -> new BusinessException("申请不存在"));
        if (a.getStatus() != SellerApplication.Status.PENDING) {
            throw new BusinessException("只有待审核的申请可以撤回");
        }
        a.setStatus(SellerApplication.Status.WITHDRAWN);
        a.setReviewedAt(LocalDateTime.now());
        User u = requireUser(userId);
        u.setSellerStatus(SellerStatus.NONE);
        u.setSellerAppliedAt(null);
    }

    /** 管理员通过：写入用户状态、给申请人发通知。调用方负责审计。 */
    public SellerApplication approve(Long reviewerId, Long applicationId) {
        SellerApplication a = pendingApplication(applicationId);
        User applicant = requireUser(a.getUserId());
        if (applicant.getCampusVerifiedAt() == null) {
            throw new BusinessException("该用户尚未完成校园认证，不能通过卖家资格");
        }
        a.setStatus(SellerApplication.Status.APPROVED);
        a.setReviewerId(reviewerId);
        a.setReviewedAt(LocalDateTime.now());

        applicant.setSellerStatus(SellerStatus.APPROVED);
        applicant.setSellerReviewedAt(a.getReviewedAt());
        applicant.setSellerRejectReason(null);
        notifications.notify(applicant.getId(), Notification.Type.SELLER_APPROVED, "卖家资格已通过",
                "你已获得发布商品的权限，可以发布第一件商品了。", "/sell");
        return a;
    }

    /** 管理员驳回：必须有理由；申请人可修改后重提。 */
    public SellerApplication reject(Long reviewerId, Long applicationId, String reason) {
        String why = require(reason, "驳回必须填写理由", 200);
        SellerApplication a = pendingApplication(applicationId);
        User applicant = requireUser(a.getUserId());
        a.setStatus(SellerApplication.Status.REJECTED);
        a.setRejectReason(why);
        a.setReviewerId(reviewerId);
        a.setReviewedAt(LocalDateTime.now());

        applicant.setSellerStatus(SellerStatus.REJECTED);
        applicant.setSellerReviewedAt(a.getReviewedAt());
        applicant.setSellerRejectReason(why);
        notifications.notify(applicant.getId(), Notification.Type.SELLER_REJECTED, "卖家资格被驳回",
                "理由：" + why + "。可修改资料后重新提交。", "/seller/apply");
        return a;
    }

    /** 撤销已通过的卖家资格（违规），同时撤下其在售与待审核商品。 */
    public void suspend(Long reviewerId, Long userId, String reason) {
        String why = require(reason, "取消资格必须填写理由", 200);
        // 先锁用户行再逐件锁商品（与下单的 用户 → 商品 顺序一致）。与审核通过并发时：审核先提交，
        // 撤下逐件加锁后读到的是已上架的新状态，照样撤下；撤下先提交，审核读到已下架而失败。
        User u = users.lockById(userId).orElseThrow(() -> new BusinessException("用户不存在"));
        if (u.getSellerStatus() != SellerStatus.APPROVED) {
            throw new BusinessException("该用户当前不是已通过的卖家");
        }
        u.setSellerStatus(SellerStatus.SUSPENDED);
        u.setSellerReviewedAt(LocalDateTime.now());
        u.setSellerRejectReason(why);
        // 需求文档 3.4 第 6 条：被取消资格时在售商品自动下架；待审核商品同样撤回，否则审核通过后会重新上架。
        // LOCKED 有进行中的订单、SOLD 已成交，强行改状态会破坏订单的状态机，按交易规则结束。
        int withdrawn = itemService.withdrawAll(userId, "SELLER_SUSPENDED");
        notifications.notify(userId, Notification.Type.SYSTEM, "卖家资格已被取消",
                "理由：" + why + "。" + (withdrawn > 0 ? withdrawn + " 件在售或待审核商品已下架。" : "")
                        + "可联系管理员申诉。", "/my/items");
    }

    @Transactional(readOnly = true)
    public List<SellerApplication> mine(Long userId) {
        return applications.findByUserIdOrderByCreatedAtDesc(userId);
    }

    @Transactional(readOnly = true)
    public java.util.Optional<SellerApplication> latestPending(Long userId) {
        return applications.findFirstByUserIdAndStatus(userId, SellerApplication.Status.PENDING);
    }

    @Transactional(readOnly = true)
    public Page<SellerApplication> pendingPage(int page) {
        return applications.findByStatusOrderByCreatedAtAsc(SellerApplication.Status.PENDING,
                PageRequest.of(Math.max(page, 0), PAGE_SIZE));
    }

    @Transactional(readOnly = true)
    public long pendingCount() {
        return applications.countByStatus(SellerApplication.Status.PENDING);
    }

    private SellerApplication pendingApplication(Long applicationId) {
        SellerApplication a = applications.findById(applicationId)
                .orElseThrow(() -> new BusinessException("申请不存在"));
        if (a.getStatus() != SellerApplication.Status.PENDING) {
            throw new BusinessException("该申请已处理");
        }
        return a;
    }

    private User requireUser(Long id) {
        return users.findById(id).orElseThrow(() -> new BusinessException("用户不存在"));
    }

    private static String require(String v, String message, int max) {
        if (v == null || v.isBlank()) {
            throw new BusinessException(message);
        }
        String t = v.trim();
        if (t.length() > max) {
            throw new BusinessException(message.replace("请填写", "").replace("必须填写", "") + "最多 " + max + " 个字符");
        }
        return t;
    }

    private static String blankToNull(String v, int max) {
        if (v == null || v.isBlank()) return null;
        String t = v.trim();
        if (t.length() > max) throw new BusinessException("内容最多 " + max + " 个字符");
        return t;
    }
}
