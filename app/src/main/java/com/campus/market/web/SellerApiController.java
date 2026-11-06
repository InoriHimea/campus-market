package com.campus.market.web;

import com.campus.market.domain.Item;
import com.campus.market.domain.ItemCondition;
import com.campus.market.service.ItemService;
import com.campus.market.web.dto.Dtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** 卖家：发布、编辑、下架、我的发布。需要登录。图片用 multipart 上传，字段用表单参数（不是 JSON）。 */
@RestController
@RequestMapping("/api")
public class SellerApiController {

    /** 商品表单字段，multipart 下按参数名绑定。 */
    public static class ItemForm {
        @NotBlank(message = "请输入标题")
        @Size(max = 80, message = "标题最多 80 个字符")
        private String title;
        @NotBlank(message = "请输入商品描述")
        @Size(max = 2000, message = "描述最多 2000 个字符")
        private String description;
        @NotNull(message = "请输入价格")
        @DecimalMin(value = "0.01", message = "价格至少 0.01 元")
        @DecimalMax(value = "99999999.99", message = "价格过大")
        private BigDecimal price;
        @NotNull(message = "请选择分类")
        private Long categoryId;
        @NotNull(message = "请选择成色")
        private ItemCondition condition;

        public String getTitle() { return title; }
        public void setTitle(String v) { this.title = v; }
        public String getDescription() { return description; }
        public void setDescription(String v) { this.description = v; }
        public BigDecimal getPrice() { return price; }
        public void setPrice(BigDecimal v) { this.price = v; }
        public Long getCategoryId() { return categoryId; }
        public void setCategoryId(Long v) { this.categoryId = v; }
        public ItemCondition getCondition() { return condition; }
        public void setCondition(ItemCondition v) { this.condition = v; }
    }

    private final ItemService itemService;

    public SellerApiController(ItemService itemService) {
        this.itemService = itemService;
    }

    @PostMapping(value = "/items", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Dtos.ItemCard publish(@Valid @ModelAttribute ItemForm f,
                                 @RequestParam(name = "images", required = false) List<MultipartFile> images) {
        Item it = itemService.publish(CurrentUser.idOrNull(), f.getTitle(), f.getDescription(), f.getPrice(),
                f.getCategoryId(), f.getCondition(), images);
        return Dtos.ItemCard.of(it);
    }

    @PutMapping(value = "/items/{id:\\d+}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Dtos.ItemCard edit(@PathVariable Long id, @Valid @ModelAttribute ItemForm f,
                              @RequestParam(name = "images", required = false) List<MultipartFile> images) {
        Item it = itemService.edit(CurrentUser.idOrNull(), id, f.getTitle(), f.getDescription(), f.getPrice(),
                f.getCategoryId(), f.getCondition(), images);
        return Dtos.ItemCard.of(it);
    }

    @PostMapping("/items/{id:\\d+}/off-shelf")
    public void offShelf(@PathVariable Long id) {
        itemService.offShelf(CurrentUser.idOrNull(), id);
    }

    @GetMapping("/my/items")
    public List<Dtos.ItemCard> myItems() {
        return itemService.listBySeller(CurrentUser.idOrNull()).stream().map(Dtos.ItemCard::of).toList();
    }
}
