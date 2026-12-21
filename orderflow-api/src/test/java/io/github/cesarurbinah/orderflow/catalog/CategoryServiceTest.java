package io.github.cesarurbinah.orderflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.cesarurbinah.orderflow.common.error.ConflictException;
import io.github.cesarurbinah.orderflow.common.error.ResourceNotFoundException;

@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {

    @Mock
    CategoryRepository categories;

    @Mock
    ProductRepository products;

    CategoryService service;

    @BeforeEach
    void setUp() {
        service = new CategoryService(categories, products);
    }

    @Test
    void createStripsTheName() {
        when(categories.existsByName("Books")).thenReturn(false);
        when(categories.save(any(Category.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CategoryResponse response = service.create(new CategoryRequest("  Books "));

        assertThat(response.name()).isEqualTo("Books");
    }

    @Test
    void createRejectsDuplicateNames() {
        when(categories.existsByName("Books")).thenReturn(true);

        assertThatThrownBy(() -> service.create(new CategoryRequest("Books")))
                .isInstanceOf(ConflictException.class);
        verify(categories, never()).save(any());
    }

    @Test
    void getFailsWhenTheCategoryDoesNotExist() {
        when(categories.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void deleteRejectsCategoriesThatStillHaveProducts() {
        Category category = new Category("Books");
        when(categories.findById(1L)).thenReturn(Optional.of(category));
        when(products.existsByCategoryId(1L)).thenReturn(true);

        assertThatThrownBy(() -> service.delete(1L))
                .isInstanceOf(ConflictException.class);
        verify(categories, never()).delete(any());
    }

    @Test
    void deleteRemovesEmptyCategories() {
        Category category = new Category("Books");
        when(categories.findById(1L)).thenReturn(Optional.of(category));
        when(products.existsByCategoryId(1L)).thenReturn(false);

        service.delete(1L);

        verify(categories).delete(category);
    }
}
