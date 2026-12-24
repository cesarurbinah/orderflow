package io.github.cesarurbinah.orderflow;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import io.github.cesarurbinah.orderflow.security.AppUserRepository;
import io.github.cesarurbinah.orderflow.security.Role;
import io.github.cesarurbinah.orderflow.security.TokenService;

/** En las pruebas Spring Boot apaga la exportación de métricas, así que aquí se enciende. */
@SpringBootTest(properties = {
        "management.prometheus.metrics.export.enabled=true",
        "orderflow.metrics.scrape-password=test-scrape" })
@Import(TestcontainersConfiguration.class)
class ObservabilityIntegrationTest {

    private static final String URL = "/actuator/prometheus";

    @Autowired
    WebApplicationContext context;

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
    void prometheusCanReadTheBusinessMetrics() throws Exception {
        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, basic("test-scrape")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("orderflow_orders_total"),
                        org.hamcrest.Matchers.containsString("orderflow_notifications_total"),
                        org.hamcrest.Matchers.containsString("orderflow_notifications_pending"),
                        org.hamcrest.Matchers.containsString("orderflow_outbox_pending"),
                        org.hamcrest.Matchers.containsString("jvm_memory_used_bytes"))));
    }

    @Test
    void metricsAreNotPublic() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, basic("wrong")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION,
                        TestAuth.bearer(users, tokens, Role.CUSTOMER)))
                .andExpect(status().isForbidden());
    }

    @Test
    void administratorsCanStillReadThem() throws Exception {
        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, TestAuth.bearer(users, tokens, Role.ADMIN)))
                .andExpect(status().isOk());
    }

    private static String basic(String password) {
        return "Basic " + Base64.getEncoder()
                .encodeToString(("prometheus:" + password).getBytes(StandardCharsets.UTF_8));
    }
}
