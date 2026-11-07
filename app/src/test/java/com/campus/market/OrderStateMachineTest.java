package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campus.market.domain.*;
import com.campus.market.service.AdminService;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OrderStateMachineTest extends AbstractIntegrationTest {

    private OrderStatus orderStatus(Long id) {
        return orderRepo.findById(id).orElseThrow().getStatus();
    }

    @Test
    @DisplayName("完整流程：下单(待付款,商品交易中)→模拟支付(已付款)→确认收货(已完成,商品已售出)，时间戳与金额快照正确")
    void happyPath() {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Item item = onSaleItem(seller, newCategory("杂项"), "台灯", "35.00");

        TradeOrder o = place(buyer.getId(), item.getId());
        assertThat(orderStatus(o.getId())).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.LOCKED);
        assertThat(o.getAmount()).isEqualByComparingTo("35.00");

        orderService.pay(buyer.getId(), o.getId());
        assertThat(orderStatus(o.getId())).isEqualTo(OrderStatus.PAID);
        assertThat(orderRepo.findById(o.getId()).orElseThrow().getPaidAt()).isNotNull();

        orderService.confirm(buyer.getId(), o.getId());
        TradeOrder done = orderRepo.findById(o.getId()).orElseThrow();
        assertThat(done.getStatus()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(done.getCompletedAt()).isNotNull();
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.SOLD);
        assertThat(itemService.search(null, null, null, null, null, 0).getContent()).isEmpty();
    }

    @Test
    @DisplayName("禁用卖家：商品从列表隐藏且不能下单；待付款订单不能付款、买家可取消；已付款订单仍可确认收货；重新启用后恢复")
    void disabledSellerCannotTrade() {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Category cat = newCategory("杂项");
        Item reserved = onSaleItem(seller, cat, "台灯", "35.00");
        Item listed = onSaleItem(seller, cat, "耳机", "50.00");
        Item paidItem = onSaleItem(seller, cat, "水杯", "20.00");
        TradeOrder pending = place(buyer.getId(), reserved.getId());
        TradeOrder paid = place(buyer.getId(), paidItem.getId());
        orderService.pay(buyer.getId(), paid.getId());

        userService.setEnabled(seller.getId(), false);

        assertThat(itemService.search(null, null, null, null, null, 0).getContent()).isEmpty();
        assertThatThrownBy(() -> place(buyer.getId(), listed.getId())).hasMessageContaining("卖家账号已停用");
        assertThat(statusOf(listed.getId())).isEqualTo(ItemStatus.ON_SALE);
        long paymentsBefore = paymentRepo.count();
        assertThatThrownBy(() -> orderService.pay(buyer.getId(), pending.getId())).hasMessageContaining("卖家账号已停用");
        assertThat(orderStatus(pending.getId())).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(paymentRepo.count()).isEqualTo(paymentsBefore);

        orderService.cancel(buyer.getId(), pending.getId());
        assertThat(statusOf(reserved.getId())).isEqualTo(ItemStatus.ON_SALE);
        assertThat(itemService.search(null, null, null, null, null, 0).getContent()).isEmpty();

        // 已付款订单不被禁用打断：买家确认收货照常放款
        orderService.confirm(buyer.getId(), paid.getId());
        assertThat(orderStatus(paid.getId())).isEqualTo(OrderStatus.COMPLETED);
        assertThat(statusOf(paidItem.getId())).isEqualTo(ItemStatus.SOLD);

        userService.setEnabled(seller.getId(), true);
        assertThat(itemService.search(null, null, null, null, null, 0).getContent())
                .extracting(Item::getId).containsExactlyInAnyOrder(reserved.getId(), listed.getId());
        assertThat(orderService.place(buyer.getId(), listed.getId(), meetupService.listEnabled().get(0).getId(), null)
                .getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
    }

    @Test
    @DisplayName("待付款订单取消后：订单为已取消，商品恢复在售并可被他人再次购买")
    void cancelRestoresStock() {
        User seller = newUser("seller");
        User buyer1 = newUser("buyer1");
        User buyer2 = newUser("buyer2");
        Item item = onSaleItem(seller, newCategory("杂项"), "耳机", "50");

        TradeOrder o1 = place(buyer1.getId(), item.getId());
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.LOCKED);
        // 锁定期间他人不能购买
        assertThatThrownBy(() -> place(buyer2.getId(), item.getId())).hasMessageContaining("已被他人下单");

        orderService.cancel(buyer1.getId(), o1.getId());
        assertThat(orderStatus(o1.getId())).isEqualTo(OrderStatus.CANCELLED);
        assertThat(orderRepo.findById(o1.getId()).orElseThrow().getCancelledAt()).isNotNull();
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.ON_SALE);
        assertThat(itemService.search(null, null, null, null, null, 0).getContent()).hasSize(1);

        TradeOrder o2 = place(buyer2.getId(), item.getId());
        assertThat(orderStatus(o2.getId())).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(orderRepo.countByItemId(item.getId())).isEqualTo(2);
    }

    @Test
    @DisplayName("非法迁移被拒绝：已付款不能取消、待付款不能确认收货、已完成不能再付款/取消、已取消不能付款")
    void illegalTransitionsRejected() {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Item item = onSaleItem(seller, newCategory("杂项"), "书", "20");
        TradeOrder o = place(buyer.getId(), item.getId());

        assertThatThrownBy(() -> orderService.confirm(buyer.getId(), o.getId())).isInstanceOf(com.campus.market.service.BusinessException.class);
        orderService.pay(buyer.getId(), o.getId());
        assertThatThrownBy(() -> orderService.pay(buyer.getId(), o.getId())).isInstanceOf(com.campus.market.service.BusinessException.class);
        assertThatThrownBy(() -> orderService.cancel(buyer.getId(), o.getId())).hasMessageContaining("已付款订单不可取消");
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.LOCKED);

        orderService.confirm(buyer.getId(), o.getId());
        assertThatThrownBy(() -> orderService.cancel(buyer.getId(), o.getId())).isInstanceOf(com.campus.market.service.BusinessException.class);
        assertThatThrownBy(() -> orderService.pay(buyer.getId(), o.getId())).isInstanceOf(com.campus.market.service.BusinessException.class);
        assertThatThrownBy(() -> orderService.confirm(buyer.getId(), o.getId())).isInstanceOf(com.campus.market.service.BusinessException.class);
        assertThat(orderStatus(o.getId())).isEqualTo(OrderStatus.COMPLETED);

        Item item2 = onSaleItem(seller, newCategory("杂项2"), "笔", "5");
        TradeOrder o2 = place(buyer.getId(), item2.getId());
        orderService.cancel(buyer.getId(), o2.getId());
        assertThatThrownBy(() -> orderService.pay(buyer.getId(), o2.getId())).isInstanceOf(com.campus.market.service.BusinessException.class);
        assertThatThrownBy(() -> orderService.cancel(buyer.getId(), o2.getId())).isInstanceOf(com.campus.market.service.BusinessException.class);
        assertThat(orderStatus(o2.getId())).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    @DisplayName("订单只能由买家本人操作：卖家/第三人付款、取消、确认收货均被拒绝")
    void onlyBuyerCanOperate() {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        User stranger = newUser("stranger");
        Item item = onSaleItem(seller, newCategory("杂项"), "书", "20");
        TradeOrder o = place(buyer.getId(), item.getId());

        for (User u : new User[]{seller, stranger}) {
            assertThatThrownBy(() -> orderService.pay(u.getId(), o.getId())).isInstanceOf(com.campus.market.service.BusinessException.class);
            assertThatThrownBy(() -> orderService.cancel(u.getId(), o.getId())).isInstanceOf(com.campus.market.service.BusinessException.class);
        }
        orderService.pay(buyer.getId(), o.getId());
        assertThatThrownBy(() -> orderService.confirm(seller.getId(), o.getId())).isInstanceOf(com.campus.market.service.BusinessException.class);
        assertThat(orderStatus(o.getId())).isEqualTo(OrderStatus.PAID);
    }

    @Test
    @DisplayName("买家不能购买自己发布的商品，且商品状态与订单表均不变")
    void cannotBuyOwnItem() {
        User seller = newUser("seller");
        Item item = onSaleItem(seller, newCategory("杂项"), "自己的商品", "10");

        assertThatThrownBy(() -> place(seller.getId(), item.getId())).hasMessageContaining("不能购买自己");
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.ON_SALE);
        assertThat(orderRepo.count()).isZero();
    }

    @Test
    @DisplayName("非在售商品(待审核/已下架)不能下单")
    void cannotBuyNonOnSaleItem() {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Category cat = newCategory("杂项");
        Item pending = new Item();
        pending.setSeller(seller); pending.setCategory(cat); pending.setTitle("待审"); pending.setDescription("d");
        pending.setPrice(new BigDecimal("9")); pending.setCondition(ItemCondition.GOOD);
        Item saved = itemRepo.save(pending);
        assertThatThrownBy(() -> place(buyer.getId(), saved.getId())).hasMessageContaining("已被他人下单或已下架");

        Item off = onSaleItem(seller, cat, "下架品", "9");
        itemService.offShelf(seller.getId(), off.getId());
        assertThatThrownBy(() -> place(buyer.getId(), off.getId())).hasMessageContaining("已被他人下单或已下架");
        assertThat(orderRepo.count()).isZero();
    }

    @Test
    @DisplayName("交易中的商品不能被卖家下架或编辑")
    void lockedItemCannotBeOffShelved() {
        User seller = approvedSeller("seller", newAdmin("boss"));
        User buyer = newUser("buyer");
        Category cat = newCategory("杂项");
        Item item = onSaleItem(seller, cat, "商品", "10");
        place(buyer.getId(), item.getId());

        assertThatThrownBy(() -> itemService.offShelf(seller.getId(), item.getId())).hasMessageContaining("不能下架");
        assertThatThrownBy(() -> itemService.edit(seller.getId(), item.getId(), "x", "y", new BigDecimal("1"), cat.getId(),
                ItemCondition.GOOD, java.util.List.of(), false, false)).hasMessageContaining("不能编辑");
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.LOCKED);
    }

    @Test
    @DisplayName("统计口径：用户数、在售商品数、订单数、成交额(仅已完成订单)")
    void adminStats() {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Category cat = newCategory("杂项");
        Item a = onSaleItem(seller, cat, "A", "100.00");
        Item b = onSaleItem(seller, cat, "B", "40.50");
        onSaleItem(seller, cat, "C", "1.00");

        TradeOrder oa = place(buyer.getId(), a.getId());
        orderService.pay(buyer.getId(), oa.getId());
        orderService.confirm(buyer.getId(), oa.getId());
        place(buyer.getId(), b.getId()); // 待付款，不计入成交额

        AdminService.Stats s = adminService.stats();
        assertThat(s.userCount()).isEqualTo(2);
        assertThat(s.onSaleCount()).isEqualTo(1);       // 只剩 C 在售
        assertThat(s.orderCount()).isEqualTo(2);
        assertThat(s.completedOrderCount()).isEqualTo(1);
        assertThat(s.turnover()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("收藏切换、不能收藏自己的商品；留言后仅卖家可回复且只能回复一次")
    void favoritesAndComments() {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Item item = onSaleItem(seller, newCategory("杂项"), "商品", "10");

        assertThat(socialService.toggleFavorite(buyer.getId(), item.getId())).isTrue();
        assertThat(socialService.isFavorite(buyer.getId(), item.getId())).isTrue();
        assertThat(socialService.listFavorites(buyer.getId())).hasSize(1);
        assertThat(socialService.toggleFavorite(buyer.getId(), item.getId())).isFalse();
        assertThat(socialService.listFavorites(buyer.getId())).isEmpty();
        assertThatThrownBy(() -> socialService.toggleFavorite(seller.getId(), item.getId())).hasMessageContaining("不能收藏自己");

        Comment c = socialService.addComment(buyer.getId(), item.getId(), "还在吗？");
        assertThatThrownBy(() -> socialService.reply(buyer.getId(), c.getId(), "自问自答")).hasMessageContaining("只有该商品的卖家");
        socialService.reply(seller.getId(), c.getId(), "在的");
        assertThatThrownBy(() -> socialService.reply(seller.getId(), c.getId(), "再回复")).hasMessageContaining("已回复");
        assertThat(socialService.listComments(item.getId(), buyer.getId())).singleElement()
                .satisfies(x -> assertThat(x.getReply()).isEqualTo("在的"));
        assertThatThrownBy(() -> socialService.addComment(buyer.getId(), item.getId(), "   ")).hasMessageContaining("1-500");
    }
}
