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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import io.github.cesarurbinah.orderflow.TestcontainersConfiguration;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PasswordIntegrationTest {

    private static final String OLD = "secret-123";
    private static final String NEW = "another-secret-456";
    private static final String RESET = "/api/v1/auth/reset-password";
    private static final Pattern LINK = Pattern.compile("reset-password\\?token=([A-Za-z0-9_-]+)");

    @Autowired
    WebApplicationContext context;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TestcontainersConfiguration.MailpitContainer mailpit;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void resettingThePasswordClosesSessionsAndRevokesKeys() throws Exception {
        String email = register();
        jdbc.update("UPDATE app_user SET email_verified_at = now() WHERE email = ?", email);
        String session = login(email, OLD).getContentAsString();
        String accessToken = "Bearer " + JsonPath.<String>read(session, "$.accessToken");
        String refreshToken = JsonPath.read(session, "$.refreshToken");
        String keyBody = send(json("/api/v1/account/api-keys", "{\"name\":\"old\"}"), accessToken)
                .getContentAsString();
        String apiKey = "Bearer " + JsonPath.<String>read(keyBody, "$.key");

        assertThat(forgot(email).getStatus()).isEqualTo(202);
        assertThat(reset(tokenSentTo(email), NEW).getStatus()).isEqualTo(204);

        assertThat(login(email, OLD).getStatus()).isEqualTo(401);
        assertThat(login(email, NEW).getStatus()).isEqualTo(200);
        assertThat(send(json("/api/v1/auth/refresh", "{\"refreshToken\":\"%s\"}".formatted(refreshToken)), null)
                .getStatus()).isEqualTo(401);
        assertThat(send(json("/mcp", "{}"), apiKey).getStatus()).isEqualTo(401);
    }

    @Test
    void openingTheLinkChangesNothingAndTheFormWorks() throws Exception {
        String email = register();
        forgot(email);
        String token = tokenSentTo(email);

        MockHttpServletResponse page = send(get(RESET).param("token", token), null);

        assertThat(page.getContentAsString()).contains("<form", token);
        assertThat(login(email, OLD).getStatus()).isEqualTo(200);
        MockHttpServletResponse changed = send(post(RESET)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("token", token)
                .param("newPassword", NEW), null);
        assertThat(changed.getStatus()).isEqualTo(200);
        assertThat(login(email, NEW).getStatus()).isEqualTo(200);
        // Recibir el enlace demuestra que el correo es suyo.
        assertThat(jdbc.queryForObject("SELECT email_verified_at IS NOT NULL FROM app_user WHERE email = ?",
                Boolean.class, email)).isTrue();
    }

    @Test
    void expiredLinksAreRejected() throws Exception {
        String email = register();
        forgot(email);
        String token = tokenSentTo(email);
        jdbc.update("""
                UPDATE password_reset SET expires_at = now() - INTERVAL '1 minute'
                WHERE user_id = (SELECT id FROM app_user WHERE email = ?)
                """, email);

        assertThat(reset(token, NEW).getStatus()).isEqualTo(400);
    }

    @Test
    void unknownEmailsGetTheSameAnswerAndRequestsAreLimited() throws Exception {
        String email = "nobody-" + System.nanoTime() + "@test.local";
        for (int i = 0; i < 3; i++) {
            assertThat(forgot(email).getStatus()).isEqualTo(202);
        }

        assertThat(forgot(email).getStatus()).isEqualTo(429);
    }

    @Test
    void aResetLinkWorksOnlyOnceEvenWithSimultaneousRequests() throws Exception {
        String email = register();
        forgot(email);
        String token = tokenSentTo(email);
        int requests = 8;
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return reset(token, NEW).getStatus();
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

    @Test
    void changingThePasswordRequiresTheCurrentOne() throws Exception {
        String email = register();
        String accessToken = "Bearer " + JsonPath.<String>read(login(email, OLD).getContentAsString(), "$.accessToken");

        assertThat(change(accessToken, "wrong-password").getStatus()).isEqualTo(400);
        assertThat(change(accessToken, OLD).getStatus()).isEqualTo(204);

        assertThat(login(email, OLD).getStatus()).isEqualTo(401);
        assertThat(login(email, NEW).getStatus()).isEqualTo(200);
    }

    // ---- helpers ----

    private String register() throws Exception {
        String email = "password-" + System.nanoTime() + "@test.local";
        assertThat(send(json("/api/v1/auth/register", credentials(email, OLD)), null).getStatus()).isEqualTo(201);
        return email;
    }

    private MockHttpServletResponse login(String email, String password) throws Exception {
        return send(json("/api/v1/auth/login", credentials(email, password)), null);
    }

    private MockHttpServletResponse forgot(String email) throws Exception {
        return send(json("/api/v1/auth/forgot-password", "{\"email\":\"%s\"}".formatted(email)), null);
    }

    private MockHttpServletResponse reset(String token, String password) throws Exception {
        return send(json(RESET, "{\"token\":\"%s\",\"newPassword\":\"%s\"}".formatted(token, password)), null);
    }

    private MockHttpServletResponse change(String accessToken, String current) throws Exception {
        return send(json("/api/v1/account/password",
                "{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(current, NEW)), accessToken);
    }

    private static String credentials(String email, String password) {
        return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }

    private static MockHttpServletRequestBuilder json(String url, String body) {
        return post(url)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
                .content(body);
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request, String authorization)
            throws Exception {
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return mockMvc.perform(request).andReturn().getResponse();
    }

    /** Al usuario también le llega el correo de verificación: se busca el de recuperación. */
    private String tokenSentTo(String email) throws Exception {
        String query = URLEncoder.encode("to:" + email, StandardCharsets.UTF_8);
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        try (HttpClient client = HttpClient.newHttpClient()) {
            while (System.nanoTime() < limit) {
                List<String> ids = JsonPath.read(mailpitGet(client, "/api/v1/search?query=" + query),
                        "$.messages[*].ID");
                for (String id : ids) {
                    String text = JsonPath.read(mailpitGet(client, "/api/v1/message/" + id), "$.Text");
                    Matcher matcher = LINK.matcher(text);
                    if (matcher.find()) {
                        return matcher.group(1);
                    }
                }
                Thread.sleep(100);
            }
        }
        throw new AssertionError("Reset email not received in time");
    }

    private String mailpitGet(HttpClient client, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(mailpit.apiUrl() + path)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString()).body();
    }
}
