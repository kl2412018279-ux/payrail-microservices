package com.payrail.gateway;

import com.payrail.gateway.security.AuthController;
import com.payrail.gateway.security.JwtTokenService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class GatewaySecurityIntegrationTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    private static HttpServer downstreamMockServer;
    private static final AtomicReference<String> lastForwardedUser = new AtomicReference<>();
    private static final AtomicReference<String> lastForwardedRoles = new AtomicReference<>();

    @Autowired
    private WebTestClient webTestClient;

    @BeforeAll
    static void startMockDownstream() throws IOException {
        downstreamMockServer = HttpServer.create(new InetSocketAddress(0), 0);
        downstreamMockServer.createContext("/", exchange -> {
            lastForwardedUser.set(exchange.getRequestHeaders().getFirst("X-Authenticated-User"));
            lastForwardedRoles.set(exchange.getRequestHeaders().getFirst("X-Authenticated-Roles"));

            byte[] response = "{\"status\":\"ok\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(response);
            }
        });
        downstreamMockServer.start();
    }

    @AfterAll
    static void stopMockDownstream() {
        if (downstreamMockServer != null) {
            downstreamMockServer.stop(0);
        }
    }

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        String downstreamUrl = "http://localhost:" + downstreamMockServer.getAddress().getPort();
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("WALLET_SERVICE_URL", () -> downstreamUrl);
        registry.add("PAYMENT_ORCHESTRATOR_URL", () -> downstreamUrl);
        registry.add("LEDGER_AUDIT_SERVICE_URL", () -> downstreamUrl);
    }

    @Test
    void unauthenticatedRequestToProtectedRouteReturns401() {
        webTestClient.get()
                .uri("/api/v1/wallets/w-100")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void userRoleCanAccessWalletsAndPropagatesAuthenticatedIdentityWithoutSpoofing() {
        JwtTokenService.TokenResult token = fetchToken("alice", "USER");
        lastForwardedUser.set(null);
        lastForwardedRoles.set(null);

        webTestClient.get()
                .uri("/api/v1/wallets/w-100")
                .headers(headers -> {
                    headers.setBearerAuth(token.accessToken());
                    headers.set("X-Authenticated-User", "spoofed-admin");
                })
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("ok");

        assertThat(lastForwardedUser.get()).isEqualTo("alice");
        assertThat(lastForwardedRoles.get()).isEqualTo("ROLE_USER");
    }

    @Test
    void userRoleIsForbiddenFromLedgerAuditEndpoints() {
        JwtTokenService.TokenResult token = fetchToken("alice", "USER");

        webTestClient.get()
                .uri("/api/v1/ledger/entries")
                .headers(headers -> headers.setBearerAuth(token.accessToken()))
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void auditorRoleCanAccessLedgerAuditEndpoints() {
        JwtTokenService.TokenResult token = fetchToken("compliance-bot", "AUDITOR");
        lastForwardedUser.set(null);
        lastForwardedRoles.set(null);

        webTestClient.get()
                .uri("/api/v1/ledger/entries")
                .headers(headers -> headers.setBearerAuth(token.accessToken()))
                .exchange()
                .expectStatus().isOk();

        assertThat(lastForwardedUser.get()).isEqualTo("compliance-bot");
        assertThat(lastForwardedRoles.get()).isEqualTo("ROLE_AUDITOR");
    }

    private JwtTokenService.TokenResult fetchToken(String username, String role) {
        return webTestClient.post()
                .uri("/api/v1/auth/token")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new AuthController.TokenRequest(username, role))
                .exchange()
                .expectStatus().isOk()
                .expectBody(JwtTokenService.TokenResult.class)
                .returnResult()
                .getResponseBody();
    }
}