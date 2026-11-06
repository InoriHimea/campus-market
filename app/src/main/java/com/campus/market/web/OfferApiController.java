package com.campus.market.web;

import com.campus.market.domain.PriceOffer;
import com.campus.market.service.OfferService;
import com.campus.market.web.dto.Dtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class OfferApiController {
    public record OfferRequest(
            @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 8, fraction = 2) BigDecimal amount,
            @NotNull(message = "请选择面交点") Long meetupPointId) {}

    public record OfferDto(Long id, Long itemId, Long buyerId, String buyerNickname, BigDecimal amount,
                           String status, LocalDateTime expiresAt, Long orderId, Long meetupPointId) {
        static OfferDto of(PriceOffer o) {
            return new OfferDto(o.getId(), o.getItem().getId(), o.getBuyer().getId(), o.getBuyer().getNickname(),
                    o.getAmount(), o.getStatus().name(), o.getExpiresAt(),
                    o.getOrder() == null ? null : o.getOrder().getId(), o.getMeetupPoint().getId());
        }
    }

    private final OfferService offers;
    public OfferApiController(OfferService offers) { this.offers = offers; }

    @GetMapping("/items/{id:\\d+}/offers")
    public List<OfferDto> forItem(@PathVariable Long id) {
        return offers.forItem(CurrentUser.idOrNull(), id).stream().map(OfferDto::of).toList();
    }

    @PostMapping("/items/{id:\\d+}/offers")
    @ResponseStatus(HttpStatus.CREATED)
    public OfferDto create(@PathVariable Long id, @Valid @RequestBody OfferRequest request) {
        return OfferDto.of(offers.create(CurrentUser.idOrNull(), id, request.amount(), request.meetupPointId()));
    }

    @GetMapping("/my/offers")
    public List<OfferDto> mine(@RequestParam(defaultValue = "buy") String tab) {
        return offers.mine(CurrentUser.idOrNull(), tab).stream().map(OfferDto::of).toList();
    }

    @PostMapping("/offers/{id:\\d+}/accept")
    public Dtos.OrderDto accept(@PathVariable Long id) {
        return Dtos.OrderDto.of(offers.accept(CurrentUser.idOrNull(), id), false);
    }

    @PostMapping("/offers/{id:\\d+}/reject")
    public void reject(@PathVariable Long id) { offers.reject(CurrentUser.idOrNull(), id); }
}
