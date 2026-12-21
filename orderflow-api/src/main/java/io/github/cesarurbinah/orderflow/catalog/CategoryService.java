package io.github.cesarurbinah.orderflow.catalog;

import java.util.List;

import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.cesarurbinah.orderflow.common.error.ConflictException;
import io.github.cesarurbinah.orderflow.common.error.ResourceNotFoundException;

@Service
@Transactional
public class CategoryService {

    private final CategoryRepository categories;
    private final ProductRepository products;

    public CategoryService(CategoryRepository categories, ProductRepository products) {
        this.categories = categories;
        this.products = products;
    }

    public CategoryResponse create(CategoryRequest request) {
        String name = request.name().strip();
        if (categories.existsByName(name)) {
            throw new ConflictException("Category already exists: " + name);
        }
        return CategoryResponse.from(categories.save(new Category(name)));
    }

    @Transactional(readOnly = true)
    public List<CategoryResponse> list() {
        return categories.findAll(Sort.by("name")).stream().map(CategoryResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public CategoryResponse get(Long id) {
        return CategoryResponse.from(find(id));
    }

    public CategoryResponse update(Long id, CategoryRequest request) {
        Category category = find(id);
        String name = request.name().strip();
        if (!name.equals(category.getName()) && categories.existsByName(name)) {
            throw new ConflictException("Category already exists: " + name);
        }
        category.rename(name);
        return CategoryResponse.from(category);
    }

    public void delete(Long id) {
        Category category = find(id);
        if (products.existsByCategoryId(id)) {
            throw new ConflictException("Category " + id + " still has products and cannot be deleted");
        }
        categories.delete(category);
    }

    private Category find(Long id) {
        return categories.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found: " + id));
    }
}
