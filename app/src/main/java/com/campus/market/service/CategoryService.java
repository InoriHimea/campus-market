package com.campus.market.service;

import com.campus.market.domain.Category;
import com.campus.market.repository.CategoryRepository;
import com.campus.market.repository.ItemRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class CategoryService {

    private final CategoryRepository categories;
    private final ItemRepository items;

    public CategoryService(CategoryRepository categories, ItemRepository items) {
        this.categories = categories;
        this.items = items;
    }

    @Transactional(readOnly = true)
    public List<Category> listAll() {
        return categories.findAllByOrderBySortOrderAscIdAsc();
    }

    public Category create(String name, int sortOrder) {
        String n = name.trim();
        if (categories.existsByName(n)) {
            throw new BusinessException("分类名称已存在");
        }
        return categories.save(new Category(n, sortOrder));
    }

    public void update(Long id, String name, int sortOrder) {
        Category c = categories.findById(id).orElseThrow(() -> new BusinessException("分类不存在"));
        String n = name.trim();
        if (!c.getName().equals(n) && categories.existsByName(n)) {
            throw new BusinessException("分类名称已存在");
        }
        c.setName(n);
        c.setSortOrder(sortOrder);
    }

    public void delete(Long id) {
        if (items.countByCategoryId(id) > 0) {
            throw new BusinessException("该分类下仍有商品，不能删除");
        }
        categories.deleteById(id);
    }
}
