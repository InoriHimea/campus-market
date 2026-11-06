package com.campus.market.web;

import com.campus.market.domain.Item;
import com.campus.market.service.AdminService;
import com.campus.market.service.CategoryService;
import com.campus.market.service.ItemService;
import com.campus.market.service.MeetupService;
import com.campus.market.service.SocialService;
import com.campus.market.web.dto.Dtos;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.web.bind.annotation.*;

/** 公开目录：未登录也能看。首页搜索、商品详情、分类、公告、面交点。 */
@RestController
@RequestMapping("/api")
public class CatalogApiController {

    private final ItemService itemService;
    private final CategoryService categoryService;
    private final AdminService adminService;
    private final SocialService socialService;
    private final MeetupService meetupService;

    public CatalogApiController(ItemService itemService, CategoryService categoryService, AdminService adminService,
                                SocialService socialService, MeetupService meetupService) {
        this.itemService = itemService;
        this.categoryService = categoryService;
        this.adminService = adminService;
        this.socialService = socialService;
        this.meetupService = meetupService;
    }

    @GetMapping("/items")
    public Dtos.PageDto<Dtos.ItemCard> search(@RequestParam(required = false) Long category,
                                              @RequestParam(required = false) String q,
                                              @RequestParam(required = false) BigDecimal min,
                                              @RequestParam(required = false) BigDecimal max,
                                              @RequestParam(required = false) String sort,
                                              @RequestParam(defaultValue = "0") int page) {
        return Dtos.PageDto.of(itemService.search(category, q, min, max, sort, page).map(Dtos.ItemCard::of));
    }

    @GetMapping("/items/{id:\\d+}")
    public Dtos.ItemDetail detail(@PathVariable Long id) {
        Long uid = CurrentUser.idOrNull();
        Item item = itemService.getVisible(id, uid);
        boolean owner = uid != null && uid.equals(item.getSeller().getId());
        return Dtos.ItemDetail.of(item, owner, socialService.isFavorite(uid, id));
    }

    @GetMapping("/items/{id:\\d+}/comments")
    public List<Dtos.CommentDto> comments(@PathVariable Long id) {
        Long viewerId = CurrentUser.idOrNull();
        itemService.getVisible(id, viewerId); // 不可见的商品也不暴露其留言
        return socialService.listComments(id, viewerId).stream().map(c -> Dtos.CommentDto.of(c, viewerId)).toList();
    }

    @GetMapping("/categories")
    public List<Dtos.CategoryDto> categories() {
        return categoryService.listAll().stream().map(Dtos.CategoryDto::of).toList();
    }

    @GetMapping("/announcements")
    public List<Dtos.AnnouncementDto> announcements() {
        return adminService.latestAnnouncements().stream().map(Dtos.AnnouncementDto::of).toList();
    }

    @GetMapping("/meetup-points")
    public List<Dtos.MeetupDto> meetupPoints() {
        return meetupService.listEnabled().stream().map(Dtos.MeetupDto::of).toList();
    }
}
