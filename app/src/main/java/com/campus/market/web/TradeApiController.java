package com.campus.market.web;

import com.campus.market.config.AppProperties;
import com.campus.market.domain.TradeOrder;
import com.campus.market.payment.PaymentResult;
import com.campus.market.service.OrderService;
import com.campus.market.service.SocialService;
import com.campus.market.web.dto.Dtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** 买家/卖家的订单动作，以及收藏与留言。全部需要登录；成功返回 JSON，失败走 ApiExceptionHandler。 */
@RestController
@RequestMapping("/api")
public class TradeApiController {

    public record PlaceRequest(@NotNull(message = "请选择面交点") Long meetupPointId) {}

    public record VerifyRequest(@NotBlank(message = "请输入核销码") String code) {}

    public record TextRequest(
            @NotBlank(message = "内容不能为空") @Size(max = 500, message = "内容最多 500 个字符") String content) {}

    public record PayResult(boolean succeeded, boolean replayed, String paymentNo, String failureReason) {
        static PayResult of(PaymentResult r) {
            return new PayResult(r.succeeded(), r.replayed(), r.paymentNo(), r.failureReason());
        }
    }

    public record VerifyResult(boolean verified, int remainingAttempts, boolean locked) {}

    private final OrderService orderService;
    private final SocialService socialService;
    private final AppProperties props;

    public TradeApiController(OrderService orderService, SocialService socialService, AppProperties props) {
        this.orderService = orderService;
        this.socialService = socialService;
        this.props = props;
    }

    @PostMapping("/items/{id:\\d+}/orders")
    @ResponseStatus(HttpStatus.CREATED)
    public Dtos.OrderDto place(@PathVariable Long id, @Valid @RequestBody PlaceRequest r) {
        TradeOrder o = orderService.place(CurrentUser.idOrNull(), id, r.meetupPointId(), null);
        return Dtos.OrderDto.of(o, true);
    }

    /** 买家买到的（buy）或卖家卖出的（sell）。 */
    @GetMapping("/my/orders")
    public Map<String, Object> myOrders(@RequestParam(defaultValue = "buy") String tab) {
        Long uid = CurrentUser.idOrNull();
        boolean sell = "sell".equals(tab);
        List<Dtos.OrderDto> list = (sell ? orderService.listSold(uid) : orderService.listBought(uid)).stream()
                .map(o -> Dtos.OrderDto.of(o, !sell)).toList();
        return Map.of("tab", sell ? "sell" : "buy", "orders", list,
                "paymentTimeoutMinutes", props.getOrder().getPaymentTimeout().toMinutes());
    }

    @PostMapping("/orders/{id:\\d+}/pay")
    public PayResult pay(@PathVariable Long id) {
        return PayResult.of(orderService.pay(CurrentUser.idOrNull(), id));
    }

    @PostMapping("/orders/{id:\\d+}/cancel")
    public void cancel(@PathVariable Long id) {
        orderService.cancel(CurrentUser.idOrNull(), id);
    }

    @PostMapping("/orders/{id:\\d+}/confirm")
    public void confirm(@PathVariable Long id) {
        orderService.confirm(CurrentUser.idOrNull(), id);
    }

    /** 买家生成核销码。明文只在这一次响应里出现，之后任何接口都取不回来。 */
    @PostMapping("/orders/{id:\\d+}/verify-code")
    public Map<String, String> issueVerifyCode(@PathVariable Long id) {
        return Map.of("code", orderService.issueVerifyCode(CurrentUser.idOrNull(), id));
    }

    /** 卖家核销。码错误不是 HTTP 错误：计数必须随事务提交，所以 200 + verified=false。 */
    @PostMapping("/orders/{id:\\d+}/verify")
    public VerifyResult verify(@PathVariable Long id, @Valid @RequestBody VerifyRequest r) {
        OrderService.VerifyOutcome o = orderService.verify(CurrentUser.idOrNull(), id, r.code());
        return new VerifyResult(o.verified(), o.remainingAttempts(), o.locked());
    }

    @PostMapping("/orders/{id:\\d+}/refund")
    public void refund(@PathVariable Long id) {
        orderService.refund(CurrentUser.idOrNull(), id);
    }

    // ---- 收藏与留言 ----

    @PostMapping("/items/{id:\\d+}/favorite")
    public Map<String, Boolean> toggleFavorite(@PathVariable Long id) {
        return Map.of("favorited", socialService.toggleFavorite(CurrentUser.idOrNull(), id));
    }

    @GetMapping("/my/favorites")
    public List<Dtos.ItemCard> favorites() {
        return socialService.listFavorites(CurrentUser.idOrNull()).stream()
                .map(f -> Dtos.ItemCard.of(f.getItem())).toList();
    }

    @PostMapping("/items/{id:\\d+}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public Dtos.CommentDto comment(@PathVariable Long id, @Valid @RequestBody TextRequest r) {
        Long viewerId = CurrentUser.idOrNull();
        return Dtos.CommentDto.of(socialService.addComment(viewerId, id, r.content()), viewerId);
    }

    @PostMapping("/comments/{id:\\d+}/reply")
    public Dtos.CommentDto reply(@PathVariable Long id, @Valid @RequestBody TextRequest r) {
        Long viewerId = CurrentUser.idOrNull();
        return Dtos.CommentDto.of(socialService.reply(viewerId, id, r.content()), viewerId);
    }
}
