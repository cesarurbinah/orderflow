package io.github.cesarurbinah.orderflow.security;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;
import io.github.cesarurbinah.orderflow.TestAuth;
import io.github.cesarurbinah.orderflow.TestcontainersConfiguration;

/** Quién puede hacer qué, comprobado con la cadena de seguridad real. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SecurityApiIntegrationTest {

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
    void registeringAlwaysCreatesACustomer() throws Exception {
        String email = uniqueEmail();

        postJson("/api/v1/auth/register", null,
                "{\"email\":\"%s\",\"password\":\"secret-123\",\"role\":\"ADMIN\"}".formatted(email))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
    }

    @Test
    void aRegisteredUserCanLogInAndUseTheToken() throws Exception {
        String email = uniqueEmail();
        register(email, "secret-123").andExpect(status().isCreated());

        String body = login(email.toUpperCase(), "secret-123")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andReturn().getResponse().getContentAsString();
        String token = "Bearer " + JsonPath.<String>read(body, "$.accessToken");

        mockMvc.perform(get("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk());
    }

    @Test
    void emailsCannotBeRegisteredTwice() throws Exception {
        String email = uniqueEmail();
        register(email, "secret-123").andExpect(status().isCreated());

        register(email.toUpperCase(), "another-456").andExpect(status().isConflict());
    }

    @Test
    void wrongCredentialsAreRejected() throws Exception {
        String email = uniqueEmail();
        register(email, "secret-123").andExpect(status().isCreated());

        login(email, "wrong-password").andExpect(status().isUnauthorized());
        login(uniqueEmail(), "secret-123").andExpect(status().isUnauthorized());
    }

    @Test
    void weakPasswordsAreRejected() throws Exception {
        register(uniqueEmail(), "short").andExpect(status().isBadRequest());
    }

    @Test
    void protectedEndpointsRequireAValidToken() throws Exception {
        mockMvc.perform(get("/api/v1/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        String tampered = customer() + "x";
        mockMvc.perform(get("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, tampered))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void theCatalogIsPublicToReadButNotToChange() throws Exception {
        mockMvc.perform(get("/api/v1/products")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/categories")).andExpect(status().isOk());

        postJson("/api/v1/categories", null, "{\"name\":\"Anonymous\"}")
                .andExpect(status().isUnauthorized());
    }

    @Test
    void customersCannotManageCatalogStockOrConfirmations() throws Exception {
        String customer = customer();

        postJson("/api/v1/categories", customer, "{\"name\":\"Nope\"}").andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/products/1/stock").header(HttpHeaders.AUTHORIZATION, customer))
                .andExpect(status().isForbidden());
        postJson("/api/v1/products/1/stock/operations", customer, "{\"type\":\"RESTOCK\",\"quantity\":1}")
                .andExpect(status().isForbidden());
        postJson("/api/v1/orders/1/confirm", customer, "").andExpect(status().isForbidden());
    }

    @Test
    void customersOnlySeeAndCancelTheirOwnOrders() throws Exception {
        String admin = TestAuth.bearer(users, tokens, Role.ADMIN);
        String alice = customer();
        String bob = customer();
        long productId = productWithStock(admin, 5);

        String order = postJson("/api/v1/orders", alice,
                "{\"lines\":[{\"productId\":%d,\"quantity\":1}]}".formatted(productId))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader("Location");

        mockMvc.perform(get(order).header(HttpHeaders.AUTHORIZATION, bob)).andExpect(status().isNotFound());
        postJson(order + "/cancel", bob, "").andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, bob))
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, alice))
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get(order).header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isOk());
        postJson(order + "/cancel", alice, "").andExpect(status().isOk());
    }

    // ---- helpers ----

    private String customer() {
        return TestAuth.bearer(users, tokens, Role.CUSTOMER);
    }

    private ResultActions register(String email, String password) throws Exception {
        return postJson("/api/v1/auth/register", null, credentials(email, password));
    }

    private ResultActions login(String email, String password) throws Exception {
        return postJson("/api/v1/auth/login", null, credentials(email, password));
    }

    private ResultActions postJson(String url, String authorization, String json) throws Exception {
        var request = post(url).contentType(MediaType.APPLICATION_JSON).content(json);
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return mockMvc.perform(request);
    }

    private long productWithStock(String admin, int units) throws Exception {
        long categoryId = idFrom(postJson("/api/v1/categories", admin,
                "{\"name\":\"Security-%d\"}".formatted(System.nanoTime()))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location"));
        long productId = idFrom(postJson("/api/v1/products", admin, """
                {"sku":"SEC-%d","name":"Security test product",
                 "price":{"amount":10,"currency":"USD"},"categoryId":%d}
                """.formatted(System.nanoTime(), categoryId))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location"));
        postJson("/api/v1/products/" + productId + "/stock/operations", admin,
                "{\"type\":\"RESTOCK\",\"quantity\":%d}".formatted(units))
                .andExpect(status().isOk());
        return productId;
    }

    private static String credentials(String email, String password) {
        return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }

    private static String uniqueEmail() {
        return "user-" + System.nanoTime() + "@test.local";
    }

    private static long idFrom(String location) {
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }
}
