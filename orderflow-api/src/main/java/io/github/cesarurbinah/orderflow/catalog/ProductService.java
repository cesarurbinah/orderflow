package io.github.cesarurbinah.orderflow.catalog;

import java.time.Clock;
import java.util.Currency;
import java.util.Locale;
import java.util.Set;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.cesarurbinah.orderflow.common.Money;
import io.github.cesarurbinah.orderflow.common.PageResponse;
import io.github.cesarurbinah.orderflow.common.error.ConflictException;
import io.github.cesarurbinah.orderflow.common.error.InvalidRequestException;
import io.github.cesarurbinah.orderflow.common.error.ResourceNotFoundException;

@Service
@Transactional
public class ProductService {

    private static final Set<String> SORTABLE_PROPERTIES = Set.of("id", "sku", "name", "priceAmount", "createdAt");

    private final ProductRepository products;
    private final CategoryRepository categories;
    private final Clock clock;

    public ProductService(ProductRepository products, CategoryRepository categories, Clock clock) {
        this.products = products;
        this.categories = categories;
        this.clock = clock;
    }

    public ProductResponse create(ProductRequest request) {
        String sku = request.sku().strip().toUpperCase(Locale.ROOT);
        if (products.existsBySku(sku)) {
            throw new ConflictException("A product with SKU " + sku + " already exists");
        }
        Category category = findCategory(request.categoryId());
        Money price = toMoney(request.price());
        Product product = new Product(sku, request.name().strip(), clean(request.description()),
                price, category, clock.instant());
        return ProductResponse.from(products.save(product));
    }

    @Transactional(readOnly = true)
    public ProductResponse get(Long id) {
        return ProductResponse.from(find(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<ProductResponse> search(String name, Pageable pageable) {
        Page<Product> page = name == null || name.isBlank()
                ? products.findByActiveTrue(pageable)
                : products.findByActiveTrueAndNameContainingIgnoreCase(name.strip(), pageable);
        return PageResponse.from(page.map(ProductResponse::from));
    }

    @Transactional(readOnly = true)
    public PageResponse<ProductResponse> list(Long categoryId, Pageable pageable) {
        pageable.getSort().forEach(order -> {
            if (!SORTABLE_PROPERTIES.contains(order.getProperty())) {
                throw new InvalidRequestException("Unsupported sort property: " + order.getProperty()
                        + ". Allowed: " + SORTABLE_PROPERTIES);
            }
        });
        Page<Product> page = categoryId == null
                ? products.findByActiveTrue(pageable)
                : products.findByActiveTrueAndCategoryId(categoryId, pageable);
        return PageResponse.from(page.map(ProductResponse::from));
    }

    public ProductResponse update(Long id, ProductUpdateRequest request) {
        Product product = find(id);
        Category category = findCategory(request.categoryId());
        Money price = toMoney(request.price());
        product.update(request.name().strip(), clean(request.description()), price, category, clock.instant());
        return ProductResponse.from(product);
    }

    /** Baja lógica: el producto deja de listarse, pero los pedidos futuros podrán seguir referenciándolo. */
    public void delete(Long id) {
        find(id).deactivate(clock.instant());
    }

    private Product find(Long id) {
        return products.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + id));
    }

    private Category findCategory(Long categoryId) {
        return categories.findById(categoryId)
                .orElseThrow(() -> new InvalidRequestException("Category " + categoryId + " does not exist"));
    }

    private static Money toMoney(PriceRequest price) {
        try {
            return new Money(price.amount(), Currency.getInstance(price.currency().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException(e.getMessage());
        }
    }

    private static String clean(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
