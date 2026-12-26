package io.github.cesarurbinah.orderflow.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Duration;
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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import io.github.cesarurbinah.orderflow.TestAuth;
import io.github.cesarurbinah.orderflow.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;

/** Cada prueba usa su propia IP para no compartir contadores con las demás. */
@SpringBootTest(properties = {
        "orderflow.rate-limit.login-per-account.attempts=5",
        "orderflow.rate-limit.login-per-ip.attempts=10",
        "orderflow.rate-limit.register-per-ip.attempts=3",
        "orderflow.rate-limit.mcp-per-user.attempts=3" })
@Import(TestcontainersConfiguration.class)
class AuthRateLimitIntegrationTest {

    private static final String PASSWORD = "secret-123";

    @Autowired
    WebApplicationContext context;

    @Autowired
    RateLimiter limiter;

    @Autowired
    AppUserRepository users;

    @Autowired
    TokenService tokens;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void repeatedFailuresBlockThatAccountOnlyFromThatAddress() throws Exception {
        String email = registered("10.0.1.1");
        for (int i = 0; i < 5; i++) {
            assertThat(login("10.0.1.2", email, "wrong-password").getStatus()).isEqualTo(401);
        }

        MockHttpServletResponse blocked = login("10.0.1.2", email, PASSWORD);

        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(Long.parseLong(blocked.getHeader(HttpHeaders.RETRY_AFTER))).isBetween(1L, 900L);
        assertThat(login("10.0.1.3", email, PASSWORD).getStatus()).isEqualTo(200);
    }

    @Test
    void aSuccessfulLoginResetsTheAccountCounter() throws Exception {
        String email = registered("10.0.2.1");
        for (int i = 0; i < 4; i++) {
            login("10.0.2.2", email, "wrong-password");
        }
        assertThat(login("10.0.2.2", email, PASSWORD).getStatus()).isEqualTo(200);

        for (int i = 0; i < 5; i++) {
            assertThat(login("10.0.2.2", email, "wrong-password").getStatus()).isEqualTo(401);
        }
    }

    @Test
    void oneAddressCannotKeepTryingDifferentAccounts() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertThat(login("10.0.3.1", "nobody-" + i + "@test.local", PASSWORD).getStatus()).isEqualTo(401);
        }

        assertThat(login("10.0.3.1", "nobody-10@test.local", PASSWORD).getStatus()).isEqualTo(429);
    }

    @Test
    void theForwardedForHeaderDoesNotEvadeTheLimit() throws Exception {
        String body = credentials("spoof@test.local", "wrong-password");
        for (int i = 0; i < 5; i++) {
            send("/api/v1/auth/login", "10.0.4.1", body, "198.51.100." + i);
        }

        assertThat(send("/api/v1/auth/login", "10.0.4.1", body, "198.51.100.99").getStatus()).isEqualTo(429);
    }

    @Test
    void registrationsAreLimitedPerAddress() throws Exception {
        for (int i = 0; i < 3; i++) {
            registered("10.0.5.1");
        }

        assertThat(register("10.0.5.1", uniqueEmail()).getStatus()).isEqualTo(429);
    }

    @Test
    void simultaneousAttemptsCannotExceedTheLimit() throws Exception {
        int requests = 20;
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (int i = 0; i < requests; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return login("10.0.6.1", "burst@test.local", "wrong-password").getStatus();
                }));
            }
            start.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get(30, TimeUnit.SECONDS));
            }
            assertThat(statuses).filteredOn(status -> status == 401).hasSize(5);
            assertThat(statuses).filteredOn(status -> status == 429).hasSize(15);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void theCounterExpiresWithItsWindow() throws Exception {
        var rule = new RateLimitProperties.Rule(1, Duration.ofMillis(500));
        String key = "test:window:" + System.nanoTime();

        assertThat(limiter.tryAcquire(key, rule)).isEmpty();
        assertThat(limiter.tryAcquire(key, rule)).isPresent();
        Thread.sleep(700);

        assertThat(limiter.tryAcquire(key, rule)).isEmpty();
    }

    @Test
    void mcpRequestsAreLimitedPerUserAcrossKeys() throws Exception {
        String jwt = TestAuth.bearer(users, tokens, Role.CUSTOMER);
        String first = apiKey(jwt);
        String second = apiKey(jwt);
        for (int i = 0; i < 3; i++) {
            assertThat(listTools(first).getStatus()).isEqualTo(200);
        }

        MockHttpServletResponse blocked = listTools(second);

        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getHeader(HttpHeaders.RETRY_AFTER)).isNotNull();
    }

    // ---- helpers ----

    private String apiKey(String jwt) throws Exception {
        String body = mockMvc.perform(post("/api/v1/account/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"limit\"}"))
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.<String>read(body, "$.key");
    }

    private MockHttpServletResponse listTools(String key) throws Exception {
        return mockMvc.perform(post("/mcp")
                        .header(HttpHeaders.AUTHORIZATION, key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
                        .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\",\"params\":{}}"))
                .andReturn().getResponse();
    }

    private String registered(String ip) throws Exception {
        String email = uniqueEmail();
        assertThat(register(ip, email).getStatus()).isEqualTo(201);
        return email;
    }

    private MockHttpServletResponse register(String ip, String email) throws Exception {
        return send("/api/v1/auth/register", ip, credentials(email, PASSWORD), null);
    }

    private MockHttpServletResponse login(String ip, String email, String password) throws Exception {
        return send("/api/v1/auth/login", ip, credentials(email, password), null);
    }

    private MockHttpServletResponse send(String url, String ip, String json, String forwardedFor) throws Exception {
        var request = post(url).contentType(MediaType.APPLICATION_JSON).content(json)
                .with(servletRequest -> {
                    servletRequest.setRemoteAddr(ip);
                    return servletRequest;
                });
        if (forwardedFor != null) {
            request.header("X-Forwarded-For", forwardedFor);
        }
        return mockMvc.perform(request).andReturn().getResponse();
    }

    private static String credentials(String email, String password) {
        return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }

    private static String uniqueEmail() {
        return "limit-" + System.nanoTime() + "@test.local";
    }
}
