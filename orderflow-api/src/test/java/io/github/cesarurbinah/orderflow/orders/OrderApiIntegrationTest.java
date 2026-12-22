package io.github.cesarurbinah.orderflow.orders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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

/** El flujo completo de un pedido contra PostgreSQL real. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class OrderApiIntegrationTest {

    @Autowired
    WebApplicationContext context;

    @Autowired
    AppUserRepository users;

    @Autowired
    TokenService tokens;

    MockMvc mockMvc;

    long categoryId;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION, TestAuth.bearer(users, tokens, Role.ADMIN)))
                .build();
        categoryId = createCategory();
    }

    @Test
    void creatingAnOrderReservesStockAndComputesTheTotal() throws Exception {
        long a = createProduct("10.00", "USD", 10);
        long b = createProduct("2.50", "USD", 10);

        String location = create(line(a, 3), line(b, 2));

        mockMvc.perform(get(location))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.lines.length()").value(2))
                .andExpect(jsonPath("$.total.amount").value(35.0))
                .andExpect(jsonPath("$.total.currency").value("USD"));
        assertStock(a, 7, 3);
        assertStock(b, 8, 2);
    }

    @Test
    void confirmingAnOrderConsumesTheReservedStock() throws Exception {
        long a = createProduct("10.00", "USD", 10);
        String location = create(line(a, 4));

        mockMvc.perform(post(location + "/confirm"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        assertStock(a, 6, 0);
    }

    @Test
    void cancellingAnOrderReturnsTheStock() throws Exception {
        long a = createProduct("10.00", "USD", 10);
        String location = create(line(a, 4));

        mockMvc.perform(post(location + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertStock(a, 10, 0);
    }

    @Test
    void finishedOrdersCannotChangeAgain() throws Exception {
        long a = createProduct("10.00", "USD", 10);
        String location = create(line(a, 1));
        mockMvc.perform(post(location + "/confirm")).andExpect(status().isOk());

        mockMvc.perform(post(location + "/confirm")).andExpect(status().isConflict());
        mockMvc.perform(post(location + "/cancel")).andExpect(status().isConflict());

        assertStock(a, 9, 0);
    }

    @Test
    void anOrderIsAllOrNothing() throws Exception {
        long plenty = createProduct("10.00", "USD", 10);
        long scarce = createProduct("10.00", "USD", 1);

        submit(line(plenty, 5), line(scarce, 2)).andExpect(status().isConflict());

        assertStock(plenty, 10, 0);
        assertStock(scarce, 1, 0);
    }

    @Test
    void invalidOrdersAreRejected() throws Exception {
        long usd = createProduct("10.00", "USD", 10);
        long eur = createProduct("10.00", "EUR", 10);

        submit().andExpect(status().isBadRequest());
        submit(line(usd, 0)).andExpect(status().isBadRequest());
        submit(line(999999L, 1)).andExpect(status().isBadRequest());
        submit(line(usd, 1), line(usd, 2)).andExpect(status().isBadRequest());
        submit(line(usd, 1), line(eur, 1)).andExpect(status().isBadRequest());

        assertStock(usd, 10, 0);
        assertStock(eur, 10, 0);
    }

    @Test
    void unknownOrderReturnsNotFound() throws Exception {
        mockMvc.perform(get("/api/v1/orders/999999")).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/orders/999999/confirm")).andExpect(status().isNotFound());
    }

    @Test
    void laterPriceChangesDoNotAlterExistingOrders() throws Exception {
        long a = createProduct("10.00", "USD", 10);
        String location = create(line(a, 2));

        mockMvc.perform(put("/api/v1/products/" + a).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Renamed","price":{"amount":99,"currency":"USD"},"categoryId":%d}
                                """.formatted(categoryId)))
                .andExpect(status().isOk());

        mockMvc.perform(get(location))
                .andExpect(jsonPath("$.total.amount").value(20.0))
                .andExpect(jsonPath("$.lines[0].unitPrice.amount").value(10.0));
    }

    @Test
    void ordersCanBeListedByStatus() throws Exception {
        long a = createProduct("10.00", "USD", 10);
        String location = create(line(a, 1));
        mockMvc.perform(post(location + "/cancel")).andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/orders").param("status", "CANCELLED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("CANCELLED"));
    }

    /**
     * 20 clientes piden a la vez 1 unidad de un producto con solo 5: se crean exactamente
     * 5 pedidos y nunca se vende de más.
     */
    @Test
    void concurrentOrdersNeverOversell() throws Exception {
        long a = createProduct("10.00", "USD", 5);
        List<Callable<Integer>> clients = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            clients.add(() -> submit(line(a, 1)).andReturn().getResponse().getStatus());
        }

        List<Integer> statuses = runSimultaneously(clients);

        assertThat(statuses).filteredOn(s -> s == 201).hasSize(5);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(15);
        assertStock(a, 0, 5);
    }

    @Test
    void confirmingAndCancellingAtTheSameTimeOnlyLetsOneWin() throws Exception {
        long a = createProduct("10.00", "USD", 5);
        String location = create(line(a, 2));

        List<Integer> statuses = runSimultaneously(List.of(
                () -> mockMvc.perform(post(location + "/confirm")).andReturn().getResponse().getStatus(),
                () -> mockMvc.perform(post(location + "/cancel")).andReturn().getResponse().getStatus()));

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        boolean confirmed = statuses.get(0) == 200;
        assertStock(a, confirmed ? 3 : 5, 0);
    }

    // ---- helpers ----

    /** Devuelve los resultados en el mismo orden en que se pasaron las tareas. */
    private static List<Integer> runSimultaneously(List<Callable<Integer>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        try {
            CountDownLatch ready = new CountDownLatch(tasks.size());
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return task.call();
                }));
            }
            ready.await();
            start.countDown();
            List<Integer> results = new ArrayList<>();
            for (Future<Integer> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdown();
        }
    }

    private static String line(long productId, int quantity) {
        return "{\"productId\":%d,\"quantity\":%d}".formatted(productId, quantity);
    }

    private ResultActions submit(String... lines) throws Exception {
        return mockMvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                .content("{\"lines\":[" + String.join(",", lines) + "]}"));
    }

    private String create(String... lines) throws Exception {
        MvcResult result = submit(lines)
                .andExpect(status().isCreated()).andExpect(header().exists("Location")).andReturn();
        return result.getResponse().getHeader("Location");
    }

    private void assertStock(long productId, int available, int reserved) throws Exception {
        mockMvc.perform(get("/api/v1/products/" + productId + "/stock"))
                .andExpect(jsonPath("$.available").value(available))
                .andExpect(jsonPath("$.reserved").value(reserved));
    }

    private long createCategory() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Orders-%d\"}".formatted(System.nanoTime())))
                .andExpect(status().isCreated()).andReturn();
        return idFrom(result.getResponse().getHeader("Location"));
    }

    private long createProduct(String price, String currency, int units) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku":"ORD-%d","name":"Order test product",
                                 "price":{"amount":%s,"currency":"%s"},"categoryId":%d}
                                """.formatted(System.nanoTime(), price, currency, categoryId)))
                .andExpect(status().isCreated()).andReturn();
        long productId = idFrom(result.getResponse().getHeader("Location"));
        mockMvc.perform(post("/api/v1/products/" + productId + "/stock/operations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"RESTOCK\",\"quantity\":%d}".formatted(units)))
                .andExpect(status().isOk());
        return productId;
    }

    private static long idFrom(String location) {
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }
}
