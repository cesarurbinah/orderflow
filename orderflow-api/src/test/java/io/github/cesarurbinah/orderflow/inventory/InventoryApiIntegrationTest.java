package io.github.cesarurbinah.orderflow.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import io.github.cesarurbinah.orderflow.TestcontainersConfiguration;

/** Recorre el inventario contra PostgreSQL real, incluida una prueba de concurrencia. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class InventoryApiIntegrationTest {

    @Autowired
    WebApplicationContext context;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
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
    void restockReserveAndReleaseUpdateTheCounters() throws Exception {
        long productId = createProduct();

        operate(productId, "RESTOCK", 10).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(10));
        operate(productId, "RESERVE", 4).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(6))
                .andExpect(jsonPath("$.reserved").value(4));
        operate(productId, "RELEASE", 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(7))
                .andExpect(jsonPath("$.reserved").value(3));
        operate(productId, "WRITE_OFF", 2).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(5));

        mockMvc.perform(get(stockUrl(productId)))
                .andExpect(jsonPath("$.available").value(5))
                .andExpect(jsonPath("$.reserved").value(3));
    }

    @Test
    void reservingMoreThanAvailableReturnsConflict() throws Exception {
        long productId = createProduct();
        operate(productId, "RESTOCK", 2).andExpect(status().isOk());

        operate(productId, "RESERVE", 3).andExpect(status().isConflict());

        mockMvc.perform(get(stockUrl(productId)))
                .andExpect(jsonPath("$.available").value(2))
                .andExpect(jsonPath("$.reserved").value(0));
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

        operate(productId, "RESERVE", 1).andExpect(status().isConflict());
        operate(productId, "RESTOCK", 1).andExpect(status().isOk());
    }

    @Test
    void movementsAreRecordedNewestFirst() throws Exception {
        long productId = createProduct();
        operate(productId, "RESTOCK", 10).andExpect(status().isOk());
        operate(productId, "RESERVE", 3).andExpect(status().isOk());
        operate(productId, "RESERVE", 99).andExpect(status().isConflict()); // fallida: no se registra

        mockMvc.perform(get(stockUrl(productId) + "/movements"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].operation").value("RESERVE"))
                .andExpect(jsonPath("$.content[0].quantity").value(3))
                .andExpect(jsonPath("$.content[1].operation").value("RESTOCK"));
    }

    /**
     * 20 clientes intentan reservar 1 unidad a la vez de un producto con solo 5.
     * Sin control de concurrencia se vendería más de lo que hay; con bloqueo optimista
     * exactamente 5 tienen éxito y el stock nunca queda negativo.
     */
    @Test
    void concurrentReservationsNeverOversell() throws Exception {
        long productId = createProduct();
        operate(productId, "RESTOCK", 5).andExpect(status().isOk());

        int clients = 20;
        ExecutorService pool = Executors.newFixedThreadPool(clients);
        CountDownLatch ready = new CountDownLatch(clients);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> responses = new ArrayList<>();
        for (int i = 0; i < clients; i++) {
            Callable<Integer> reserveOne = () -> {
                ready.countDown();
                start.await();
                return operate(productId, "RESERVE", 1).andReturn().getResponse().getStatus();
            };
            responses.add(pool.submit(reserveOne));
        }
        ready.await();
        start.countDown();

        int succeeded = 0;
        int conflicts = 0;
        for (Future<Integer> response : responses) {
            int httpStatus = response.get(60, TimeUnit.SECONDS);
            if (httpStatus == 200) {
                succeeded++;
            } else if (httpStatus == 409) {
                conflicts++;
            }
        }
        pool.shutdown();

        assertThat(succeeded).isEqualTo(5);
        assertThat(conflicts).isEqualTo(clients - 5);
        mockMvc.perform(get(stockUrl(productId)))
                .andExpect(jsonPath("$.available").value(0))
                .andExpect(jsonPath("$.reserved").value(5));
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
