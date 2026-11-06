package com.campus.market.web;

import com.campus.market.service.CreditService;
import com.campus.market.service.ReviewService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class ReviewCreditApiController {
    public record ReviewRequest(@NotNull @Min(1) @Max(5) Integer rating,
                                @NotNull List<@NotNull String> tags,
                                @NotNull @Size(max = 2000) String content) {}
    private final ReviewService reviews;
    private final CreditService credit;

    public ReviewCreditApiController(ReviewService reviews, CreditService credit) {
        this.reviews = reviews; this.credit = credit;
    }

    @PostMapping("/orders/{id:\\d+}/reviews")
    @ResponseStatus(HttpStatus.CREATED)
    public ReviewService.ReviewDto submit(@PathVariable Long id, @Valid @RequestBody ReviewRequest request) {
        return reviews.submit(CurrentUser.idOrNull(), id, request.rating(), request.tags(), request.content());
    }

    @GetMapping("/orders/{id:\\d+}/reviews")
    public List<ReviewService.ReviewDto> orderReviews(@PathVariable Long id) {
        return reviews.forOrder(CurrentUser.idOrNull(), id);
    }

    @GetMapping("/users/{id:\\d+}/reviews")
    public List<ReviewService.ReviewDto> userReviews(@PathVariable Long id) {
        return reviews.forUser(id);
    }

    @GetMapping("/users/{id:\\d+}/credit")
    public CreditService.CreditDto credit(@PathVariable Long id) {
        return credit.score(id);
    }
}
