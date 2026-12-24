package io.github.cesarurbinah.orderflow.orders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import io.github.cesarurbinah.orderflow.TestAuth;
import io.github.cesarurbinah.orderflow.TestcontainersConfiguration;
import io.github.cesarurbinah.orderflow.security.AppUserRepository;
import io.github.cesarurbinah.orderflow.security.Role;
import io.github.cesarurbinah.orderflow.security.TokenService;

/** La tarea programada corre de verdad, cada 200 ms; el plazo se adelanta en la base de datos. */
@SpringBootTest(properties = "orderflow.orders.expiration-check-interval=PT0.2S")
@Import(TestcontainersConfiguration.class)
@DirtiesContext
class OrderExpirationIntegrationTest {

    @Autowired
    WebApplicationContext context;

    @Autowired
    AppUserRepository users;

    @Autowired
    TokenService tokens;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    OrderExpirationJob job;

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
    void ordersGetADeadlineAndKeepTheirStockUntilThen() throws Exception {
        long product = createProduct("10.00", "USD", 10);
        String location = create(line(product, 4));

        job.expireDueOrders();

        String body = body(location);
        Instant createdAt = Instant.parse(JsonPath.read(body, "$.createdAt"));
        Instant expiresAt = Instant.parse(JsonPath.read(body, "$.expiresAt"));
        assertThat(expiresAt).isEqualTo(createdAt.plus(Duration.ofMinutes(30)));
        assertThat(statusOf(location)).isEqualTo("PENDING");
        assertStock(product, 6, 4);
    }

    @Test
    void theScheduledTaskExpiresDueOrdersAndReleasesTheirStock() throws Exception {
        long product = createProduct("10.00", "USD", 10);
        String location = create(line(product, 4));

        makeDue(location);

        awaitStatus(location, "EXPIRED");
        assertStock(product, 10, 0);
    }

    @Test
    void dueOrdersCannotBeConfirmed() throws Exception {
        long product = createProduct("10.00", "USD", 10);
        String location = create(line(product, 4));
        makeDue(location);

        mockMvc.perform(post(location + "/confirm")).andExpect(status().isConflict());

        awaitStatus(location, "EXPIRED");
        assertStock(product, 10, 0);
    }

    @Test
    void expiringAndCancellingAtTheSameTimeReleasesTheStockOnce() throws Exception {
        long product = createProduct("10.00", "USD", 10);
        String due = create(line(product, 4));
        create(line(product, 3));
        makeDue(due);

        List<Callable<Integer>> tasks = new ArrayList<>();
        tasks.add(() -> mockMvc.perform(post(due + "/cancel")).andReturn().getResponse().getStatus());
        for (int i = 0; i < 4; i++) {
            tasks.add(() -> {
                job.expireDueOrders();
                return 0;
            });
        }
        int cancelStatus = runSimultaneously(tasks).get(0);

        assertThat(cancelStatus).isIn(200, 409);
        assertThat(statusOf(due)).isEqualTo(cancelStatus == 200 ? "CANCELLED" : "EXPIRED");
        assertStock(product, 7, 3);
        List<Object> releases = JsonPath.read(body("/api/v1/products/" + product + "/stock/movements"),
                "$.content[?(@.operation == 'RELEASE')]");
        assertThat(releases).hasSize(1);
    }

    @Test
    void simultaneousConfirmationsReportTheRealState() throws Exception {
        long product = createProduct("10.00", "USD", 10);
        String location = create(line(product, 2));
        Callable<Integer> confirm = () -> {
            var response = mockMvc.perform(post(location + "/confirm")).andReturn().getResponse();
            if (response.getStatus() == 409) {
                assertThat(response.getContentAsString()).contains("is CONFIRMED");
            }
            return response.getStatus();
        };

        List<Integer> statuses = runSimultaneously(List.of(confirm, confirm, confirm, confirm, confirm));

        assertThat(statuses).containsExactlyInAnyOrder(200, 409, 409, 409, 409);
        assertStock(product, 8, 0);
    }

    private void makeDue(String location) {
        jdbc.update("UPDATE purchase_order SET expires_at = now() - INTERVAL '1 minute' WHERE id = ?",
                idFrom(location));
    }

    private void awaitStatus(String location, String expected) throws Exception {
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!statusOf(location).equals(expected) && System.nanoTime() < limit) {
            Thread.sleep(100);
        }
        assertThat(statusOf(location)).isEqualTo(expected);
    }

    private String statusOf(String location) throws Exception {
        return JsonPath.read(body(location), "$.status");
    }

    private String body(String url) throws Exception {
        return mockMvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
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
                        .content("{\"name\":\"Expiry-%d\"}".formatted(System.nanoTime())))
                .andExpect(status().isCreated()).andReturn();
        return idFrom(result.getResponse().getHeader("Location"));
    }

    private long createProduct(String price, String currency, int units) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku":"EXP-%d","name":"Order test product",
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
