package io.github.cesarurbinah.orderflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import io.github.cesarurbinah.orderflow.common.Money;
import io.github.cesarurbinah.orderflow.common.error.ConflictException;
import io.github.cesarurbinah.orderflow.common.error.InvalidRequestException;
import io.github.cesarurbinah.orderflow.common.error.ResourceNotFoundException;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    static final Instant NOW = Instant.parse("2026-01-15T10:00:00Z");

    @Mock
    ProductRepository products;

    @Mock
    CategoryRepository categories;

    ProductService service;
    Category electronics = new Category("Electronics");

    @BeforeEach
    void setUp() {
        service = new ProductService(products, categories, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private ProductRequest request(String sku, String amount, String currency) {
        return new ProductRequest(sku, "Laptop", "  14 inch ",
                new PriceRequest(new BigDecimal(amount), currency), 1L);
    }

    @Test
    void createNormalizesTheSkuAndStampsTheClockTime() {
        when(products.existsBySku("LAP-001")).thenReturn(false);
        when(categories.findById(1L)).thenReturn(Optional.of(electronics));
        when(products.save(any(Product.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ProductResponse response = service.create(request(" lap-001 ", "1200", "usd"));

        assertThat(response.sku()).isEqualTo("LAP-001");
        assertThat(response.description()).isEqualTo("14 inch");
        assertThat(response.price().amount()).isEqualByComparingTo("1200.00");
        assertThat(response.price().currency()).isEqualTo("USD");
        assertThat(response.categoryName()).isEqualTo("Electronics");
        assertThat(response.active()).isTrue();
        assertThat(response.createdAt()).isEqualTo(NOW);
        assertThat(response.updatedAt()).isEqualTo(NOW);
    }

    @Test
    void createRejectsDuplicateSkus() {
        when(products.existsBySku("LAP-001")).thenReturn(true);

        assertThatThrownBy(() -> service.create(request("LAP-001", "1200", "USD")))
                .isInstanceOf(ConflictException.class);
        verify(products, never()).save(any());
    }

    @Test
    void createRejectsUnknownCategories() {
        when(products.existsBySku("LAP-001")).thenReturn(false);
        when(categories.findById(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(request("LAP-001", "1200", "USD")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Category 1");
    }

    @Test
    void createRejectsPricesWithTooManyDecimals() {
        when(products.existsBySku("LAP-001")).thenReturn(false);
        when(categories.findById(1L)).thenReturn(Optional.of(electronics));

        assertThatThrownBy(() -> service.create(request("LAP-001", "10.505", "USD")))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void createRejectsUnknownCurrencies() {
        when(products.existsBySku("LAP-001")).thenReturn(false);
        when(categories.findById(1L)).thenReturn(Optional.of(electronics));

        assertThatThrownBy(() -> service.create(request("LAP-001", "10", "ZZZ")))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void deleteDeactivatesTheProductInsteadOfRemovingIt() {
        Product product = new Product("LAP-001", "Laptop", null, Money.of("1.00", "USD"),
                electronics, NOW.minusSeconds(60));
        when(products.findById(5L)).thenReturn(Optional.of(product));

        service.delete(5L);

        assertThat(product.isActive()).isFalse();
        assertThat(product.getUpdatedAt()).isEqualTo(NOW);
        verify(products, never()).delete(any());
    }

    @Test
    void getFailsWhenTheProductDoesNotExist() {
        when(products.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void listRejectsUnsupportedSortProperties() {
        assertThatThrownBy(() -> service.list(null, PageRequest.of(0, 10, Sort.by("doesNotExist"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("doesNotExist");
        verify(products, never()).findByActiveTrue(any());
    }
}
