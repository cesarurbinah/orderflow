package io.github.cesarurbinah.orderflow.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.apache.kafka.clients.consumer.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import io.github.cesarurbinah.orderflow.TestcontainersConfiguration;
import io.github.cesarurbinah.orderflow.orders.OrderEvent;
import io.github.cesarurbinah.orderflow.security.AppUser;
import io.github.cesarurbinah.orderflow.security.AppUserRepository;
import io.github.cesarurbinah.orderflow.security.Role;
import io.github.cesarurbinah.orderflow.security.TokenService;

/** Del pedido al correo, pasando por el outbox, Kafka y un servidor SMTP reales. */
@SpringBootTest(properties = "orderflow.notifications.dispatch-interval=PT0.2S")
@Import(TestcontainersConfiguration.class)
@DirtiesContext
class NotificationIntegrationTest {

    @Autowired
    WebApplicationContext context;

    @Autowired
    AppUserRepository users;

    @Autowired
    TokenService tokens;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    NotificationStore store;

    @Autowired
    KafkaTemplate<Object, Object> kafka;

    @Autowired
    ConsumerFactory<Object, Object> consumers;

    @Autowired
    TestcontainersConfiguration.MailpitContainer mailpit;

    MockMvc mockMvc;
    String admin;
    long productId;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        admin = bearer(newUser(Role.ADMIN));
        productId = productWithStock();
    }

    @Test
    void theOwnerGetsAnEmailForEachStateOfTheOrder() throws Exception {
        AppUser customer = newUser(Role.CUSTOMER);
        String order = createOrder(customer);
        await(() -> subjects(customer).stream().anyMatch(subject -> subject.endsWith("recibido")));

        send(post(order + "/confirm"), admin, null);

        await(() -> subjects(customer).stream().anyMatch(subject -> subject.endsWith("confirmado")));
        assertThat(subjects(customer)).hasSize(2);
        // Publicado y completado: el outbox queda vacío.
        await(() -> jdbc.queryForObject("SELECT count(*) FROM event_publication", Integer.class) == 0);
    }

    @Test
    void usersCanTurnTheirEmailsOff() throws Exception {
        AppUser customer = newUser(Role.CUSTOMER);
        assertThat(send(put("/api/v1/notifications/preferences"), bearer(customer),
                "{\"emailEnabled\":false}").getStatus()).isEqualTo(200);

        createOrder(customer);

        await(() -> statuses(customer).equals(List.of("SKIPPED")));
        assertThat(subjects(customer)).isEmpty();
    }

    @Test
    void onlyAdministratorsControlTheGeneralSwitch() throws Exception {
        AppUser customer = newUser(Role.CUSTOMER);
        String off = "{\"emailEnabled\":false}";
        assertThat(send(put("/api/v1/notifications/settings"), bearer(customer), off).getStatus()).isEqualTo(403);
        try {
            assertThat(send(put("/api/v1/notifications/settings"), admin, off).getStatus()).isEqualTo(200);

            createOrder(customer);

            await(() -> statuses(customer).equals(List.of("SKIPPED")));
        } finally {
            store.setEmailEnabled(true);
        }
    }

    @Test
    void aRepeatedEventCreatesOneNotification() {
        AppUser customer = newUser(Role.CUSTOMER);
        OrderEvent event = new OrderEvent(UUID.randomUUID(), OrderEvent.Type.CREATED, 1L, customer.getId(),
                BigDecimal.TEN, "USD", Instant.now());

        store.record(event);
        store.record(event);

        assertThat(statuses(customer)).hasSize(1);
    }

    @Test
    void concurrentDispatchersNeverClaimTheSameNotification() throws Exception {
        AppUser customer = newUser(Role.CUSTOMER);
        Instant future = Instant.now().plus(Duration.ofDays(1));
        for (int i = 0; i < 20; i++) {
            jdbc.update("""
                    INSERT INTO notification (event_id, order_id, user_id, type, total_amount, currency,
                        status, attempts, next_attempt_at, created_at)
                    VALUES (?, 1, ?, 'CREATED', 10, 'USD', 'PENDING', 0, ?, now())
                    """, UUID.randomUUID(), customer.getId(), future.atOffset(ZoneOffset.UTC));
        }
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<List<PendingNotification>>> claims = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                claims.add(pool.submit(() -> store.claimDue(future.plusSeconds(60),
                        future.plus(Duration.ofDays(1)), 5)));
            }
            List<Long> claimed = new ArrayList<>();
            for (Future<List<PendingNotification>> claim : claims) {
                claim.get(30, TimeUnit.SECONDS).stream()
                        .filter(notification -> notification.userId() == customer.getId())
                        .forEach(notification -> claimed.add(notification.id()));
            }
            assertThat(claimed).hasSize(20).doesNotHaveDuplicates();
        } finally {
            pool.shutdownNow();
            jdbc.update("DELETE FROM notification WHERE user_id = ?", customer.getId());
        }
    }

    @Test
    void anUnreadableMessageEndsInTheDeadLetterTopic() {
        kafka.send(OrderEvent.TOPIC, "poison", "not-json".getBytes(StandardCharsets.UTF_8));

        try (Consumer<Object, Object> consumer = consumers.createConsumer("dlt-test-" + System.nanoTime(), "")) {
            consumer.subscribe(List.of(NotificationsConfig.DEAD_LETTER_TOPIC));
            List<Object> keys = new ArrayList<>();
            await(() -> {
                consumer.poll(Duration.ofMillis(500)).forEach(record -> keys.add(record.key()));
                return keys.contains("poison");
            });
        }
    }

    // ---- helpers ----

    private AppUser newUser(Role role) {
        String email = "mail-" + System.nanoTime() + "@test.local";
        AppUser user = new AppUser(email, "not-used-to-log-in", role, Instant.now());
        user.verifyEmail(Instant.now());
        return users.save(user);
    }

    private String bearer(AppUser user) {
        return "Bearer " + tokens.issue(user).accessToken();
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request, String authorization, String json)
            throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, authorization);
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(request).andReturn().getResponse();
    }

    private String createOrder(AppUser customer) throws Exception {
        MockHttpServletResponse response = send(post("/api/v1/orders"), bearer(customer),
                "{\"lines\":[{\"productId\":%d,\"quantity\":1}]}".formatted(productId));
        assertThat(response.getStatus()).isEqualTo(201);
        return response.getHeader(HttpHeaders.LOCATION);
    }

    private long productWithStock() throws Exception {
        long categoryId = idFrom(send(post("/api/v1/categories"), admin,
                "{\"name\":\"Mail-%d\"}".formatted(System.nanoTime())).getHeader(HttpHeaders.LOCATION));
        long id = idFrom(send(post("/api/v1/products"), admin, """
                {"sku":"MAIL-%d","name":"Mail test product",
                 "price":{"amount":10,"currency":"USD"},"categoryId":%d}
                """.formatted(System.nanoTime(), categoryId)).getHeader(HttpHeaders.LOCATION));
        send(post("/api/v1/products/" + id + "/stock/operations"), admin,
                "{\"type\":\"RESTOCK\",\"quantity\":50}");
        return id;
    }

    private static long idFrom(String location) {
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }

    private List<String> statuses(AppUser user) {
        return jdbc.queryForList("SELECT status FROM notification WHERE user_id = ?", String.class, user.getId());
    }

    private List<String> subjects(AppUser user) {
        String query = URLEncoder.encode("to:" + user.getEmail(), StandardCharsets.UTF_8);
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder(URI.create(mailpit.apiUrl() + "/api/v1/search?query=" + query))
                    .build();
            String body = client.send(request, HttpResponse.BodyHandlers.ofString()).body();
            return JsonPath.read(body, "$.messages[*].Subject");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void await(BooleanSupplier condition) {
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("condition not met in time").isLessThan(limit);
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
