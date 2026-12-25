package io.github.cesarurbinah.orderflow.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import io.github.cesarurbinah.orderflow.TestAuth;
import io.github.cesarurbinah.orderflow.TestcontainersConfiguration;

@SpringBootTest(properties = "orderflow.rate-limit.verification-per-user.attempts=2")
@Import(TestcontainersConfiguration.class)
@DirtiesContext
class EmailVerificationIntegrationTest {

    private static final String VERIFY = "/api/v1/auth/verify-email";
    private static final Pattern LINK_TOKEN = Pattern.compile("token=([A-Za-z0-9_-]+)");

    @Autowired
    WebApplicationContext context;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    AppUserRepository users;

    @Autowired
    TokenService tokens;

    @Autowired
    TestcontainersConfiguration.MailpitContainer mailpit;

    MockMvc mockMvc;
    long productId;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        productId = productWithStock();
    }

    @Test
    void ordersAreBlockedUntilTheEmailIsVerified() throws Exception {
        String email = register();
        String authorization = login(email);
        assertThat(order(authorization).getStatus()).isEqualTo(403);

        assertThat(verifyJson(tokenSentTo(email, 1)).getStatus()).isEqualTo(204);

        assertThat(order(authorization).getStatus()).isEqualTo(201);
        MockHttpServletResponse account = send(get("/api/v1/account"), authorization);
        assertThat(JsonPath.<Boolean>read(account.getContentAsString(), "$.emailVerified")).isTrue();
    }

    @Test
    void openingTheLinkDoesNotVerifyButTheButtonDoes() throws Exception {
        String email = register();
        String authorization = login(email);
        String token = tokenSentTo(email, 1);

        MockHttpServletResponse page = send(get(VERIFY).param("token", token), null);

        assertThat(page.getStatus()).isEqualTo(200);
        assertThat(page.getContentAsString()).contains("<form", token);
        assertThat(order(authorization).getStatus()).isEqualTo(403);

        MockHttpServletResponse confirmed = send(post(VERIFY)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("token", token), null);
        assertThat(confirmed.getStatus()).isEqualTo(200);
        assertThat(order(authorization).getStatus()).isEqualTo(201);
    }

    @Test
    void aMaliciousTokenIsNotReflectedInThePage() throws Exception {
        MockHttpServletResponse page = send(get(VERIFY).param("token", "\"><script>"), null);

        assertThat(page.getStatus()).isEqualTo(400);
        assertThat(page.getContentAsString()).doesNotContain("<script>");
    }

    @Test
    void expiredLinksAreRejected() throws Exception {
        String email = register();
        String token = tokenSentTo(email, 1);
        jdbc.update("""
                UPDATE email_verification SET expires_at = now() - INTERVAL '1 minute'
                WHERE user_id = (SELECT id FROM app_user WHERE email = ?)
                """, email);

        assertThat(verifyJson(token).getStatus()).isEqualTo(400);
    }

    @Test
    void resendingReplacesTheLinkAndIsRateLimited() throws Exception {
        String email = register();
        String authorization = login(email);
        String first = tokenSentTo(email, 1);

        assertThat(resend(authorization).getStatus()).isEqualTo(202);
        String second = tokenSentTo(email, 2);

        assertThat(verifyJson(first).getStatus()).isEqualTo(400);
        assertThat(resend(authorization).getStatus()).isEqualTo(202);
        assertThat(resend(authorization).getStatus()).isEqualTo(429);
        assertThat(second).isNotEqualTo(first);
    }

    @Test
    void aLinkWorksOnlyOnceEvenWithSimultaneousRequests() throws Exception {
        String email = register();
        String token = tokenSentTo(email, 1);
        int requests = 8;
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return verifyJson(token).getStatus();
                }));
            }
            start.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(30, TimeUnit.SECONDS));
            }
            assertThat(statuses).filteredOn(status -> status == 204).hasSize(1);
            assertThat(statuses).filteredOn(status -> status == 400).hasSize(requests - 1);
        } finally {
            pool.shutdownNow();
        }
    }

    // ---- helpers ----

    private String register() throws Exception {
        String email = "verify-" + System.nanoTime() + "@test.local";
        assertThat(send(json(post("/api/v1/auth/register"), credentials(email)), null).getStatus()).isEqualTo(201);
        return email;
    }

    private String login(String email) throws Exception {
        MockHttpServletResponse response = send(json(post("/api/v1/auth/login"), credentials(email)), null);
        return "Bearer " + JsonPath.<String>read(response.getContentAsString(), "$.accessToken");
    }

    private MockHttpServletResponse order(String authorization) throws Exception {
        return send(json(post("/api/v1/orders"),
                "{\"lines\":[{\"productId\":%d,\"quantity\":1}]}".formatted(productId)), authorization);
    }

    private long productWithStock() throws Exception {
        String admin = TestAuth.bearer(users, tokens, Role.ADMIN);
        long categoryId = created("/api/v1/categories",
                "{\"name\":\"Verify-%d\"}".formatted(System.nanoTime()), admin);
        long id = created("/api/v1/products", """
                {"sku":"VER-%d","name":"Verification test product",
                 "price":{"amount":10,"currency":"USD"},"categoryId":%d}
                """.formatted(System.nanoTime(), categoryId), admin);
        assertThat(send(json(post("/api/v1/products/" + id + "/stock/operations"),
                "{\"type\":\"RESTOCK\",\"quantity\":5}"), admin).getStatus()).isEqualTo(200);
        return id;
    }

    private long created(String url, String body, String authorization) throws Exception {
        MockHttpServletResponse response = send(json(post(url), body), authorization);
        assertThat(response.getStatus()).isEqualTo(201);
        String location = response.getHeader(HttpHeaders.LOCATION);
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }

    private MockHttpServletResponse resend(String authorization) throws Exception {
        return send(post("/api/v1/account/verification-email"), authorization);
    }

    private MockHttpServletResponse verifyJson(String token) throws Exception {
        return send(json(post(VERIFY), "{\"token\":\"%s\"}".formatted(token)), null);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request, String authorization)
            throws Exception {
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return mockMvc.perform(request).andReturn().getResponse();
    }

    private static String credentials(String email) {
        return "{\"email\":\"%s\",\"password\":\"secret-123\"}".formatted(email);
    }

    /** Espera a que lleguen {@code count} correos y lee el token del más reciente. */
    private String tokenSentTo(String email, int count) throws Exception {
        String query = URLEncoder.encode("to:" + email, StandardCharsets.UTF_8);
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        try (HttpClient client = HttpClient.newHttpClient()) {
            List<String> ids = List.of();
            while (ids.size() < count) {
                assertThat(System.nanoTime()).as("email not received in time").isLessThan(limit);
                Thread.sleep(100);
                ids = JsonPath.read(mailpitGet(client, "/api/v1/search?query=" + query), "$.messages[*].ID");
            }
            String text = JsonPath.read(mailpitGet(client, "/api/v1/message/" + ids.get(0)), "$.Text");
            Matcher matcher = LINK_TOKEN.matcher(text);
            assertThat(matcher.find()).isTrue();
            return matcher.group(1);
        }
    }

    private String mailpitGet(HttpClient client, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(mailpit.apiUrl() + path)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString()).body();
    }
}
