package io.github.cesarurbinah.orderflow.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import io.github.cesarurbinah.orderflow.TestAuth;
import io.github.cesarurbinah.orderflow.TestcontainersConfiguration;
import io.github.cesarurbinah.orderflow.security.AppUserRepository;
import io.github.cesarurbinah.orderflow.security.Role;
import io.github.cesarurbinah.orderflow.security.TokenService;

/** Claves personales, herramientas MCP e Idempotency-Key, de extremo a extremo. */
@SpringBootTest(properties = "orderflow.orders.max-pending-per-user=3")
@Import(TestcontainersConfiguration.class)
class McpIntegrationTest {

    @Autowired
    WebApplicationContext context;

    @Autowired
    AppUserRepository users;

    @Autowired
    TokenService tokens;

    @Autowired
    JdbcTemplate jdbc;

    MockMvc mockMvc;
    String admin;
    long productId;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        admin = TestAuth.bearer(users, tokens, Role.ADMIN);
        productId = productWithStock(20);
    }

    @Test
    void anAgentCanListTheTools() throws Exception {
        String key = apiKey(customer());

        MockHttpServletResponse response = mcp(key, "tools/list", "{}");

        assertThat(response.getStatus()).isEqualTo(200);
        List<String> names = JsonPath.read(response.getContentAsString(), "$.result.tools[*].name");
        assertThat(names).containsExactlyInAnyOrder(
                "search_products", "create_order", "list_my_orders", "get_order", "cancel_order");
    }

    @Test
    void retryingACreationThroughMcpDoesNotDuplicateTheOrder() throws Exception {
        String key = apiKey(customer());
        String arguments = orderArguments(2, "agent-" + System.nanoTime());

        String first = call(key, "create_order", arguments);
        String second = call(key, "create_order", arguments);

        assertThat(JsonPath.<Boolean>read(second, "$.replayed")).isTrue();
        assertThat(JsonPath.<Integer>read(second, "$.order.id"))
                .isEqualTo(JsonPath.<Integer>read(first, "$.order.id"));
        assertStock(18, 2);
    }

    @Test
    void anAgentOnlySeesTheOrdersOfItsOwner() throws Exception {
        String owner = apiKey(customer());
        String intruder = apiKey(TestAuth.bearer(users, tokens, Role.ADMIN));
        Integer orderId = JsonPath.read(
                call(owner, "create_order", orderArguments(1, "own-" + System.nanoTime())), "$.order.id");

        String attempt = mcp(intruder, "tools/call",
                "{\"name\":\"get_order\",\"arguments\":{\"orderId\":%d}}".formatted(orderId))
                .getContentAsString();

        // Aun con clave de administrador, el agente actúa como cliente.
        assertThat(attempt).contains("\"isError\":true", "Order not found");
    }

    @Test
    void invalidArgumentsAreRejected() throws Exception {
        String key = apiKey(customer());

        String response = mcp(key, "tools/call",
                "{\"name\":\"create_order\",\"arguments\":%s}".formatted(orderArguments(0, "bad")))
                .getContentAsString();

        assertThat(response).contains("\"isError\":true");
        assertStock(20, 0);
    }

    @Test
    void keysAndAccessTokensAreNotInterchangeable() throws Exception {
        String jwt = customer();
        String key = apiKey(jwt);

        assertThat(mcp(jwt, "tools/list", "{}").getStatus()).isEqualTo(401);
        assertThat(send(get("/api/v1/orders"), key).getStatus()).isEqualTo(401);
    }

    @Test
    void revokedAndExpiredKeysStopWorking() throws Exception {
        String jwt = customer();
        String body = createKey(jwt).getContentAsString();
        String revoked = "Bearer " + JsonPath.<String>read(body, "$.key");
        Integer id = JsonPath.read(body, "$.id");
        assertThat(send(delete("/api/v1/account/api-keys/" + id), jwt).getStatus()).isEqualTo(204);
        String expired = apiKey(jwt);
        jdbc.update("UPDATE api_key SET expires_at = now() - INTERVAL '1 minute' WHERE revoked_at IS NULL");

        assertThat(mcp(revoked, "tools/list", "{}").getStatus()).isEqualTo(401);
        assertThat(mcp(expired, "tools/list", "{}").getStatus()).isEqualTo(401);
    }

    @Test
    void aUserCannotHaveMoreThanFiveActiveKeys() throws Exception {
        String jwt = customer();
        for (int i = 0; i < 5; i++) {
            assertThat(createKey(jwt).getStatus()).isEqualTo(201);
        }

        assertThat(createKey(jwt).getStatus()).isEqualTo(409);
    }

    @Test
    void theRestApiHonoursTheIdempotencyKey() throws Exception {
        String jwt = customer();
        String idempotencyKey = "rest-" + System.nanoTime();

        MockHttpServletResponse first = order(jwt, idempotencyKey, 3);
        MockHttpServletResponse repeated = order(jwt, idempotencyKey, 3);

        assertThat(repeated.getStatus()).isEqualTo(201);
        assertThat(repeated.getHeader(HttpHeaders.LOCATION)).isEqualTo(first.getHeader(HttpHeaders.LOCATION));
        assertThat(repeated.getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(order(jwt, idempotencyKey, 4).getStatus()).isEqualTo(409);
        // La misma clave de otro usuario es independiente.
        assertThat(order(customer(), idempotencyKey, 1).getHeader("Idempotent-Replayed")).isNull();
        assertStock(16, 4);
    }

    @Test
    void aFailedOrderDoesNotConsumeTheKey() throws Exception {
        String jwt = customer();
        String idempotencyKey = "retry-" + System.nanoTime();

        assertThat(order(jwt, idempotencyKey, 21).getStatus()).isEqualTo(409);

        assertThat(order(jwt, idempotencyKey, 1).getStatus()).isEqualTo(201);
    }

    @Test
    void simultaneousRequestsWithTheSameKeyCreateOneOrder() throws Exception {
        String jwt = customer();
        String idempotencyKey = "burst-" + System.nanoTime();
        int requests = 8;
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return order(jwt, idempotencyKey, 2);
                }));
            }
            start.countDown();

            List<String> locations = new ArrayList<>();
            for (Future<MockHttpServletResponse> future : futures) {
                MockHttpServletResponse response = future.get(30, TimeUnit.SECONDS);
                assertThat(response.getStatus()).isEqualTo(201);
                locations.add(response.getHeader(HttpHeaders.LOCATION));
            }
            assertThat(locations).containsOnly(locations.get(0));
            assertStock(18, 2);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void pendingOrdersAreCappedPerCustomer() throws Exception {
        String jwt = customer();
        String firstKey = "cap-" + System.nanoTime();
        String firstOrder = order(jwt, firstKey, 1).getHeader(HttpHeaders.LOCATION);
        assertThat(order(jwt, "cap-b-" + System.nanoTime(), 1).getStatus()).isEqualTo(201);
        assertThat(order(jwt, "cap-c-" + System.nanoTime(), 1).getStatus()).isEqualTo(201);

        assertThat(order(jwt, "cap-d-" + System.nanoTime(), 1).getStatus()).isEqualTo(409);
        // Repetir un pedido que ya existe no cuenta como uno nuevo.
        assertThat(order(jwt, firstKey, 1).getStatus()).isEqualTo(201);

        String id = firstOrder.substring(firstOrder.lastIndexOf('/') + 1);
        assertThat(send(post("/api/v1/orders/" + id + "/cancel"), jwt).getStatus()).isEqualTo(200);
        assertThat(order(jwt, "cap-e-" + System.nanoTime(), 1).getStatus()).isEqualTo(201);
    }

    @Test
    void simultaneousOrdersCannotExceedTheCap() throws Exception {
        String jwt = customer();
        int requests = 8;
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                String idempotencyKey = "cap-burst-" + i + "-" + System.nanoTime();
                futures.add(pool.submit(() -> {
                    start.await();
                    return order(jwt, idempotencyKey, 1).getStatus();
                }));
            }
            start.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(30, TimeUnit.SECONDS));
            }
            assertThat(statuses).filteredOn(status -> status == 201).hasSize(3);
            assertThat(statuses).filteredOn(status -> status == 409).hasSize(requests - 3);
            assertStock(17, 3);
        } finally {
            pool.shutdownNow();
        }
    }

    // ---- helpers ----

    private String customer() {
        return TestAuth.bearer(users, tokens, Role.CUSTOMER);
    }

    private MockHttpServletResponse createKey(String jwt) throws Exception {
        return send(json(post("/api/v1/account/api-keys"), "{\"name\":\"test\"}"), jwt);
    }

    /** Devuelve la cabecera Authorization con una clave nueva. */
    private String apiKey(String jwt) throws Exception {
        MockHttpServletResponse response = createKey(jwt);
        assertThat(response.getStatus()).isEqualTo(201);
        return "Bearer " + JsonPath.<String>read(response.getContentAsString(), "$.key");
    }

    private MockHttpServletResponse mcp(String authorization, String method, String params) throws Exception {
        return send(json(post("/mcp"),
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"%s\",\"params\":%s}".formatted(method, params))
                .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM), authorization);
    }

    /** Llama a una herramienta que debe funcionar y devuelve su texto. */
    private String call(String key, String tool, String arguments) throws Exception {
        String body = mcp(key, "tools/call", "{\"name\":\"%s\",\"arguments\":%s}".formatted(tool, arguments))
                .getContentAsString();
        assertThat(body).doesNotContain("\"isError\":true");
        return JsonPath.read(body, "$.result.content[0].text");
    }

    private String orderArguments(int quantity, String idempotencyKey) {
        return "{\"lines\":[{\"productId\":%d,\"quantity\":%d}],\"idempotencyKey\":\"%s\"}"
                .formatted(productId, quantity, idempotencyKey);
    }

    private MockHttpServletResponse order(String jwt, String idempotencyKey, int quantity) throws Exception {
        return send(json(post("/api/v1/orders"),
                "{\"lines\":[{\"productId\":%d,\"quantity\":%d}]}".formatted(productId, quantity))
                .header("Idempotency-Key", idempotencyKey), jwt);
    }

    private void assertStock(int available, int reserved) throws Exception {
        String body = send(get("/api/v1/products/" + productId + "/stock"), admin).getContentAsString();
        assertThat(JsonPath.<Integer>read(body, "$.available")).isEqualTo(available);
        assertThat(JsonPath.<Integer>read(body, "$.reserved")).isEqualTo(reserved);
    }

    private long productWithStock(int units) throws Exception {
        long categoryId = created("/api/v1/categories", "{\"name\":\"Mcp-%d\"}".formatted(System.nanoTime()));
        long id = created("/api/v1/products", """
                {"sku":"MCP-%d","name":"Agent test product",
                 "price":{"amount":10,"currency":"USD"},"categoryId":%d}
                """.formatted(System.nanoTime(), categoryId));
        assertThat(send(json(post("/api/v1/products/" + id + "/stock/operations"),
                "{\"type\":\"RESTOCK\",\"quantity\":%d}".formatted(units)), admin).getStatus()).isEqualTo(200);
        return id;
    }

    private long created(String url, String body) throws Exception {
        String location = send(json(post(url), body), admin).getHeader(HttpHeaders.LOCATION);
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request, String authorization)
            throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, authorization)).andReturn().getResponse();
    }
}
