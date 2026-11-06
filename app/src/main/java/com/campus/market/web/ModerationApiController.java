package com.campus.market.web;

import com.campus.market.domain.SensitiveWord;
import com.campus.market.service.ModerationService;
import com.campus.market.web.dto.Dtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Admin-only moderation writes and their audit records share one service transaction. */
@RestController
@RequestMapping("/api/admin/moderation")
public class ModerationApiController {
    private final ModerationService moderation;
    public ModerationApiController(ModerationService moderation) { this.moderation = moderation; }
    public record WordRequest(@NotBlank @Size(max=100) String word, @Pattern(regexp="BLOCK|REVIEW") @NotNull String strategy, Boolean enabled) {}
    public record RejectRequest(@NotBlank @Size(max=200) String reason) {}

    @GetMapping("/words")
    public List<SensitiveWord> words() { return moderation.words(); }
    @PostMapping("/words")
    @ResponseStatus(HttpStatus.CREATED)
    public SensitiveWord create(@Valid @RequestBody WordRequest r) {
        return moderation.saveWord(CurrentUser.idOrNull(), null, r.word(), r.strategy(), true);
    }
    @PutMapping("/words/{id}")
    public SensitiveWord update(@PathVariable Long id, @Valid @RequestBody WordRequest r) {
        return moderation.saveWord(CurrentUser.idOrNull(), id, r.word(), r.strategy(), r.enabled());
    }
    @DeleteMapping("/words/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) { moderation.deleteWord(CurrentUser.idOrNull(), id); }
    @GetMapping("/queue")
    public Dtos.PageDto<ModerationService.ReviewRow> queue(@RequestParam(defaultValue="0") int page,
                                                       @RequestParam(defaultValue="PENDING") String status) {
        return Dtos.PageDto.of(moderation.page(page, status));
    }
    @GetMapping("/queue/{id}/image")
    public org.springframework.http.ResponseEntity<byte[]> image(@PathVariable Long id) {
        return ChatApiController.privateImage(moderation.queuedImage(CurrentUser.idOrNull(), id));
    }
    @PostMapping("/queue/{id}/approve")
    public void approve(@PathVariable Long id) { moderation.decide(CurrentUser.idOrNull(), id, true, null); }
    @PostMapping("/queue/{id}/reject")
    public void reject(@PathVariable Long id, @Valid @RequestBody RejectRequest r) {
        moderation.decide(CurrentUser.idOrNull(), id, false, r.reason());
    }
}
