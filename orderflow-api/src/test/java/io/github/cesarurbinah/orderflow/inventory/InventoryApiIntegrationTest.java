package io.github.cesarurbinah.orderflow.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import io.github.cesarurbinah.orderflow.TestAuth;
import io.github.cesarurbinah.orderflow.TestcontainersConfiguration;
import io.github.cesarurbinah.orderflow.security.AppUserRepository;
import io.github.cesarurbinah.orderflow.security.Role;
import io.github.cesarurbinah.orderflow.security.TokenService;
import io.github.cesarurbinah.orderflow.common.error.ConflictException;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Reserve;

/** Recorre el inventario contra PostgreSQL real. La concurrencia se prueba a través de los pedidos. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class InventoryApiIntegrationTest {

    @Autowired
    WebApplicationContext context;

    @Autowired
    InventoryService inventoryService;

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
    void productWithoutMovementsReportsZeroStock() throws Exception {
        long productId = createProduct();

        mockMvc.perform(get(stockUrl(productId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(0))
                .andExpect(jsonPath("$.reserved").value(0));
    }

    @Test
    void restockAndWriteOffUpdateTheAvailableUnits() throws Exception {
        long productId = createProduct();

        operate(productId, "RESTOCK", 10).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(10));
        operate(productId, "WRITE_OFF", 2).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(8));
        operate(productId, "WRITE_OFF", 9).andExpect(status().isConflict());

        mockMvc.perform(get(stockUrl(productId)))
                .andExpect(jsonPath("$.available").value(8));
    }

    @Test
    void reservationOperationsAreNotExposedToClients() throws Exception {
        long productId = createProduct();
        operate(productId, "RESTOCK", 5).andExpect(status().isOk());

        operate(productId, "RESERVE", 1).andExpect(status().isBadRequest());
        operate(productId, "RELEASE", 1).andExpect(status().isBadRequest());
        operate(productId, "DISPATCH", 1).andExpect(status().isBadRequest());
    }

    @Test
    void unknownProductReturnsNotFound() throws Exception {
        operate(999999L, "RESTOCK", 1).andExpect(status().isNotFound());
        mockMvc.perform(get(stockUrl(999999L))).andExpect(status().isNotFound());
    }

    @Test
    void invalidOperationsAreRejected() throws Exception {
        long productId = createProduct();

        operate(productId, "RESTOCK", 0).andExpect(status().isBadRequest());
        rawOperation(productId, "{\"type\":\"STEAL\",\"quantity\":1}").andExpect(status().isBadRequest());
        rawOperation(productId, "{\"quantity\":1}").andExpect(status().isBadRequest());
    }

    @Test
    void inactiveProductsCannotBeReserved() throws Exception {
        long productId = createProduct();
        operate(productId, "RESTOCK", 5).andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/products/" + productId)).andExpect(status().isNoContent());

        assertThatThrownBy(() -> inventoryService.apply(productId, new Reserve(1)))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void movementsAreRecordedNewestFirst() throws Exception {
        long productId = createProduct();
        operate(productId, "RESTOCK", 10).andExpect(status().isOk());
        inventoryService.apply(productId, new Reserve(3));
        operate(productId, "WRITE_OFF", 99).andExpect(status().isConflict()); // fallida: no se registra

        mockMvc.perform(get(stockUrl(productId) + "/movements"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].operation").value("RESERVE"))
                .andExpect(jsonPath("$.content[0].quantity").value(3))
                .andExpect(jsonPath("$.content[1].operation").value("RESTOCK"));
    }

    /** Regresión: el primer movimiento simultáneo de un producto no debe devolver 409 a nadie. */
    @Test
    void concurrentFirstRestocksAllSucceed() throws Exception {
        long productId = createProduct();
        int clients = 8;
        ExecutorService pool = Executors.newFixedThreadPool(clients);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> statuses = new ArrayList<>();
            for (int i = 0; i < clients; i++) {
                statuses.add(pool.submit(() -> {
                    start.await();
                    return operate(productId, "RESTOCK", 1).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> response : statuses) {
                assertThat(response.get(60, TimeUnit.SECONDS)).isEqualTo(200);
            }
        } finally {
            pool.shutdown();
        }

        mockMvc.perform(get(stockUrl(productId)))
                .andExpect(jsonPath("$.available").value(clients));
    }

    // ---- helpers ----

    private static String stockUrl(long productId) {
        return "/api/v1/products/" + productId + "/stock";
    }

    private ResultActions operate(long productId, String type, int quantity) throws Exception {
        return rawOperation(productId, "{\"type\":\"%s\",\"quantity\":%d}".formatted(type, quantity));
    }

    private ResultActions rawOperation(long productId, String json) throws Exception {
        return mockMvc.perform(post(stockUrl(productId) + "/operations")
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private long createProduct() throws Exception {
        String suffix = Long.toString(System.nanoTime());
        MvcResult category = mockMvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Inventory-%s\"}".formatted(suffix)))
                .andExpect(status().isCreated()).andExpect(header().exists("Location")).andReturn();
        long categoryId = idFrom(category.getResponse().getHeader("Location"));

        MvcResult product = mockMvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku":"INV-%s","name":"Inventory test product",
                                 "price":{"amount":10,"currency":"USD"},"categoryId":%d}
                                """.formatted(suffix, categoryId)))
                .andExpect(status().isCreated()).andExpect(header().exists("Location")).andReturn();
        return idFrom(product.getResponse().getHeader("Location"));
    }

    private static long idFrom(String location) {
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }
}
