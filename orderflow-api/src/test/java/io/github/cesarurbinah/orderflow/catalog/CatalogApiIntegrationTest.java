package io.github.cesarurbinah.orderflow.catalog;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import io.github.cesarurbinah.orderflow.TestAuth;
import io.github.cesarurbinah.orderflow.TestcontainersConfiguration;
import io.github.cesarurbinah.orderflow.security.AppUserRepository;
import io.github.cesarurbinah.orderflow.security.Role;
import io.github.cesarurbinah.orderflow.security.TokenService;

/** Recorre la API completa contra un PostgreSQL real (migraciones Flyway incluidas). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class CatalogApiIntegrationTest {

    @Autowired
    WebApplicationContext context;

    @Autowired
    AppUserRepository users;

    @Autowired
    TokenService tokens;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION, TestAuth.bearer(users, tokens, Role.ADMIN)))
                .build();
    }

    @Test
    void createdCategoryCanBeFetchedFromItsLocation() throws Exception {
        String name = unique("Category");
        String location = createCategory(name);

        mockMvc.perform(get(location))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(name));
    }

    @Test
    void duplicateCategoryNameReturnsConflictAsProblemDetail() throws Exception {
        String name = unique("Category");
        createCategory(name);

        mockMvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content(categoryJson(name)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void blankCategoryNameReturnsFieldErrors() throws Exception {
        mockMvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content(categoryJson("  ")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").exists());
    }

    @Test
    void missingCategoryReturnsNotFound() throws Exception {
        mockMvc.perform(get("/api/v1/categories/999999"))
                .andExpect(status().isNotFound());
    }

    @Test
    void createdProductAppearsInItsCategoryListing() throws Exception {
        long categoryId = idFrom(createCategory(unique("Category")));
        String sku = unique("SKU");
        String location = createProduct(sku, categoryId, "1200", "USD");

        mockMvc.perform(get(location))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value(sku))
                .andExpect(jsonPath("$.price.currency").value("USD"))
                .andExpect(jsonPath("$.active").value(true));

        mockMvc.perform(get("/api/v1/products").param("categoryId", String.valueOf(categoryId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].sku").value(sku));
    }

    @Test
    void duplicateSkuReturnsConflict() throws Exception {
        long categoryId = idFrom(createCategory(unique("Category")));
        String sku = unique("SKU");
        createProduct(sku, categoryId, "10", "USD");

        mockMvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(sku, categoryId, "10", "USD")))
                .andExpect(status().isConflict());
    }

    @Test
    void productWithUnknownCategoryIsRejected() throws Exception {
        mockMvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(unique("SKU"), 999999L, "10", "USD")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void priceWithTooManyDecimalsIsRejected() throws Exception {
        long categoryId = idFrom(createCategory(unique("Category")));

        mockMvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(unique("SKU"), categoryId, "10.505", "USD")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deletedProductDisappearsFromListingsButCanStillBeFetched() throws Exception {
        long categoryId = idFrom(createCategory(unique("Category")));
        String location = createProduct(unique("SKU"), categoryId, "10", "USD");

        mockMvc.perform(delete(location)).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/products").param("categoryId", String.valueOf(categoryId)))
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get(location))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void categoryWithProductsCannotBeDeleted() throws Exception {
        String categoryLocation = createCategory(unique("Category"));
        createProduct(unique("SKU"), idFrom(categoryLocation), "10", "USD");

        mockMvc.perform(delete(categoryLocation)).andExpect(status().isConflict());
    }

    @Test
    void sortingByUnknownPropertyReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/api/v1/products").param("sort", "doesNotExist"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void malformedIdentifierReturnsProblemDetail() throws Exception {
        mockMvc.perform(get("/api/v1/products/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void unsupportedMethodAndContentTypeReturnProblemDetail() throws Exception {
        mockMvc.perform(delete("/api/v1/categories"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        mockMvc.perform(post("/api/v1/categories").contentType(MediaType.TEXT_PLAIN).content("Books"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    // ---- helpers ----

    private String createCategory(String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON).content(categoryJson(name)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andReturn();
        return result.getResponse().getHeader("Location");
    }

    private String createProduct(String sku, long categoryId, String amount, String currency) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(sku, categoryId, amount, currency)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andReturn();
        return result.getResponse().getHeader("Location");
    }

    private static String categoryJson(String name) {
        return "{\"name\":\"%s\"}".formatted(name);
    }

    private static String productJson(String sku, long categoryId, String amount, String currency) {
        return """
                {"sku":"%s","name":"Test product","description":"A product used in tests",
                 "price":{"amount":%s,"currency":"%s"},"categoryId":%d}
                """.formatted(sku, amount, currency, categoryId);
    }

    private static long idFrom(String location) {
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }

    private static String unique(String prefix) {
        return prefix + "-" + System.nanoTime();
    }
}
