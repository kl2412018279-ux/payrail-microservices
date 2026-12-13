package com.payrail.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.payrail.payment.repository.OutboxEventRepository;
import com.payrail.payment.service.OutboxPublisher;
import com.payrail.payment.service.PaymentOrchestrationService.TransferResult;
import com.payrail.payment.web.PaymentController.CreateTransferRequest;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class PaymentOrchestratorIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("payment_test_db")
            .withUsername("payrail")
            .withPassword("payrail_secret");

    @Container
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @Container
    static KafkaContainer kafka = new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.1"));

    private static HttpServer stubWalletServer;
    private static final AtomicInteger debitCalls = new AtomicInteger(0);
    private static final AtomicInteger creditCalls = new AtomicInteger(0);
    private static final AtomicBoolean failCredit = new AtomicBoolean(false);

    @BeforeAll
    static void startStubWalletService() throws IOException {
        stubWalletServer = HttpServer.create(new InetSocketAddress(0), 0);
        stubWalletServer.createContext("/api/v1/wallets/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.endsWith("/debit")) {
                debitCalls.incrementAndGet();
                byte[] resp = "{\"status\":\"OK\"}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, resp.length);
                exchange.getResponseBody().write(resp);
            } else if (path.endsWith("/credit")) {
                if (failCredit.getAndSet(false)) {
                    byte[] resp = "{\"detail\":\"Destination frozen\"}".getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(422, resp.length);
                    exchange.getResponseBody().write(resp);
                } else {
                    creditCalls.incrementAndGet();
                    byte[] resp = "{\"status\":\"OK\"}".getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, resp.length);
                    exchange.getResponseBody().write(resp);
                }
            } else {
                exchange.sendResponseHeaders(404, -1);
            }
            exchange.close();
        });
        stubWalletServer.start();
    }

    @AfterAll
    static void stopStubWalletService() {
        if (stubWalletServer != null) {
            stubWalletServer.stop(0);
        }
    }

    @BeforeEach
    void resetCounters() {
        debitCalls.set(0);
        creditCalls.set(0);
        failCredit.set(false);
    }

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
        registry.add("payrail.wallet-service.url",
                () -> "http://localhost:" + stubWalletServer.getAddress().getPort());
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private OutboxPublisher outboxPublisher;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Test
    void shouldDeduplicateIdempotentTransferAndPublishOutboxEventToKafka() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Idempotency-Key", "idem-test-001");

        CreateTransferRequest body = new CreateTransferRequest(
                UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("420.00"), "MYR", "Test DuitNow");

        ResponseEntity<TransferResult> first = restTemplate.postForEntity(
                "/api/v1/payments/transfer", new HttpEntity<>(body, headers), TransferResult.class);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(first.getBody().replayedFromIdempotencyCache()).isFalse();

        // Replay exact same key
        ResponseEntity<TransferResult> second = restTemplate.postForEntity(
                "/api/v1/payments/transfer", new HttpEntity<>(body, headers), TransferResult.class);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getBody().replayedFromIdempotencyCache()).isTrue();
        assertThat(second.getBody().transferId()).isEqualTo(first.getBody().transferId());

        // Downstream wallet service must only have been charged once
        assertThat(debitCalls.get()).isEqualTo(1);
        assertThat(creditCalls.get()).isEqualTo(1);

        // Flush outbox and verify message reaches real Kafka broker
        outboxPublisher.publishPendingEvents();
        assertThat(outboxEventRepository.findTop50ByPublishedFalseOrderByCreatedAtAsc()).isEmpty();

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "verify-outbox-group",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(Collections.singletonList("payrail.payments.settled"));
            ConsumerRecords<String, String> records = consumer.poll(Duration.ofSeconds(10));
            assertThat(records.count()).isGreaterThanOrEqualTo(1);
            assertThat(records.iterator().next().value()).contains(first.getBody().transferId().toString());
        }
    }

    @Test
    void shouldCompensateSourceWalletWhenDestinationCreditFails() {
        failCredit.set(true);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Idempotency-Key", "idem-comp-001");

        CreateTransferRequest body = new CreateTransferRequest(
                UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("150.00"), "MYR", "Saga Compensation Test");

        ResponseEntity<ProblemDetail> response = restTemplate.postForEntity(
                "/api/v1/payments/transfer", new HttpEntity<>(body, headers), ProblemDetail.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(debitCalls.get()).isEqualTo(1);
        // Compensating refund credit call must have executed
        assertThat(creditCalls.get()).isEqualTo(1);
    }
}