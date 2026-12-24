package io.github.cesarurbinah.orderflow.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import io.github.cesarurbinah.orderflow.TestcontainersConfiguration;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RefreshTokenIntegrationTest {

    @Autowired
    WebApplicationContext context;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    SessionService sessions;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void refreshingReturnsAWorkingAccessTokenAndANewRefreshToken() throws Exception {
        String first = newSession();

        MockHttpServletResponse response = refresh(first);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(field(response, "$.refreshToken")).isNotEqualTo(first);
        mockMvc.perform(get("/api/v1/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + field(response, "$.accessToken")))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isEqualTo(200));
    }

    @Test
    void reusingATokenClosesTheSessionButNotTheOthers() throws Exception {
        String email = registeredEmail();
        String first = loginRefreshToken(email);
        String otherDevice = loginRefreshToken(email);
        String second = field(refresh(first), "$.refreshToken");

        assertThat(refresh(first).getStatus()).isEqualTo(401);

        assertThat(refresh(second).getStatus()).isEqualTo(401);
        assertThat(refresh(otherDevice).getStatus()).isEqualTo(200);
    }

    @Test
    void logoutClosesTheSessionAndCanBeRepeated() throws Exception {
        String token = newSession();

        assertThat(logout(token).getStatus()).isEqualTo(204);
        assertThat(logout(token).getStatus()).isEqualTo(204);

        assertThat(refresh(token).getStatus()).isEqualTo(401);
    }

    @Test
    void anInvalidAccessTokenDoesNotBlockRenewal() throws Exception {
        String token = newSession();

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer expired-or-garbage")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"%s\"}".formatted(token)))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isEqualTo(200));
    }

    @Test
    void unknownOrBlankTokensAreRejected() throws Exception {
        assertThat(refresh("does-not-exist").getStatus()).isEqualTo(401);
        assertThat(refresh("").getStatus()).isEqualTo(400);
    }

    @Test
    void rotationDoesNotExtendTheSessionAndExpiredSessionsArePurged() throws Exception {
        String email = registeredEmail();
        String token = loginRefreshToken(email);
        Long userId = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", Long.class, email);
        jdbc.update("UPDATE auth_session SET expires_at = now() + INTERVAL '100 seconds' WHERE user_id = ?", userId);

        MockHttpServletResponse rotated = refresh(token);
        assertThat(JsonPath.<Integer>read(rotated.getContentAsString(), "$.refreshExpiresIn")).isBetween(1, 200);

        jdbc.update("UPDATE auth_session SET expires_at = now() - INTERVAL '1 minute' WHERE user_id = ?", userId);
        assertThat(refresh(field(rotated, "$.refreshToken")).getStatus()).isEqualTo(401);

        sessions.purgeExpired();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_session WHERE user_id = ?",
                Integer.class, userId)).isZero();
    }

    @Test
    void theDatabaseNeverStoresTheTokenItself() throws Exception {
        String token = newSession();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_token WHERE token_hash = ?",
                Integer.class, token)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_token WHERE token_hash = ?",
                Integer.class, Sha256.hex(token))).isOne();
    }

    @Test
    void simultaneousRefreshesUseTheTokenOnlyOnce() throws Exception {
        String token = newSession();
        int requests = 10;
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < requests; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return refresh(token);
                }));
            }
            start.countDown();

            List<MockHttpServletResponse> responses = new ArrayList<>();
            for (Future<MockHttpServletResponse> future : futures) {
                responses.add(future.get(30, TimeUnit.SECONDS));
            }
            List<MockHttpServletResponse> winners = responses.stream()
                    .filter(response -> response.getStatus() == 200)
                    .toList();
            assertThat(winners).hasSize(1);
            assertThat(responses).filteredOn(response -> response.getStatus() == 401).hasSize(requests - 1);
            // Las demás peticiones fueron reutilizaciones: la sesión queda cerrada.
            assertThat(refresh(field(winners.get(0), "$.refreshToken")).getStatus()).isEqualTo(401);
        } finally {
            pool.shutdownNow();
        }
    }

    // ---- helpers ----

    private String newSession() throws Exception {
        return loginRefreshToken(registeredEmail());
    }

    private String registeredEmail() throws Exception {
        String email = "refresh-" + System.nanoTime() + "@test.local";
        assertThat(send("/api/v1/auth/register", credentials(email)).getStatus()).isEqualTo(201);
        return email;
    }

    private String loginRefreshToken(String email) throws Exception {
        MockHttpServletResponse response = send("/api/v1/auth/login", credentials(email));
        assertThat(response.getStatus()).isEqualTo(200);
        return field(response, "$.refreshToken");
    }

    private MockHttpServletResponse refresh(String token) throws Exception {
        return send("/api/v1/auth/refresh", "{\"refreshToken\":\"%s\"}".formatted(token));
    }

    private MockHttpServletResponse logout(String token) throws Exception {
        return send("/api/v1/auth/logout", "{\"refreshToken\":\"%s\"}".formatted(token));
    }

    private MockHttpServletResponse send(String url, String json) throws Exception {
        return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json))
                .andReturn().getResponse();
    }

    private static String credentials(String email) {
        return "{\"email\":\"%s\",\"password\":\"secret-123\"}".formatted(email);
    }

    private static String field(MockHttpServletResponse response, String path) throws Exception {
        return JsonPath.read(response.getContentAsString(), path);
    }
}
