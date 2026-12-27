package io.github.cesarurbinah.orderflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import com.jayway.jsonpath.JsonPath;

/** Los ajustes del servidor público, contra un Tomcat real: proxy delante y sin correo real. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.forward-headers-strategy=native",
        "orderflow.verification.required=false",
        "orderflow.rate-limit.login-per-account.attempts=3" })
@Import(TestcontainersConfiguration.class)
class DeploymentSettingsIntegrationTest {

    @Value("${local.server.port}")
    int port;

    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void accountsAreBornVerifiedWhenThereIsNoRealEmail() throws Exception {
        String email = "public-" + System.nanoTime() + "@test.local";
        assertThat(post("/api/v1/auth/register", credentials(email, "secret-123"), "203.0.113.1").statusCode())
                .isEqualTo(201);
        String token = JsonPath.read(
                post("/api/v1/auth/login", credentials(email, "secret-123"), "203.0.113.1").body(), "$.accessToken");

        HttpRequest account = HttpRequest.newBuilder(uri("/api/v1/account"))
                .header("Authorization", "Bearer " + token)
                .build();
        String body = client.send(account, HttpResponse.BodyHandlers.ofString()).body();

        assertThat(JsonPath.<Boolean>read(body, "$.emailVerified")).isTrue();
    }

    @Test
    void eachClientBehindTheProxyHasItsOwnLimit() throws Exception {
        String body = credentials("proxy-" + System.nanoTime() + "@test.local", "wrong-password");
        for (int i = 0; i < 3; i++) {
            assertThat(post("/api/v1/auth/login", body, "203.0.113.10").statusCode()).isEqualTo(401);
        }

        assertThat(post("/api/v1/auth/login", body, "203.0.113.10").statusCode()).isEqualTo(429);
        assertThat(post("/api/v1/auth/login", body, "203.0.113.11").statusCode()).isEqualTo(401);
    }

    private HttpResponse<String> post(String path, String json, String clientIp) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .header("X-Forwarded-For", clientIp)
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static String credentials(String email, String password) {
        return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }
}
