package com.payrail.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payrail.ledger.consumer.PaymentSettledListener.PaymentSettledEvent;
import com.payrail.ledger.domain.LedgerEntry;
import com.payrail.ledger.repository.LedgerEntryRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest
@Testcontainers
class LedgerAuditIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("ledger_test_db")
            .withUsername("payrail")
            .withPassword("payrail_secret");

    @Container
    static KafkaContainer kafka = new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.1"));

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void shouldRecordBalancedDoubleEntryJournalOnceAndFlagHighValueTransfers() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        PaymentSettledEvent event = new PaymentSettledEvent(
                eventId,
                transferId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                new BigDecimal("15000.00"),
                "MYR",
                "High-Value Settlement",
                Instant.now());

        String payload = objectMapper.writeValueAsString(event);

        // Publish duplicate event twice to simulate at-least-once Kafka redelivery
        kafkaTemplate.send("payrail.payments.settled", transferId.toString(), payload).get();
        kafkaTemplate.send("payrail.payments.settled", transferId.toString(), payload).get();

        Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            List<LedgerEntry> entries = ledgerEntryRepository.findByTransferIdOrderByEntryTypeAsc(transferId);
            assertThat(entries).hasSize(2);
            assertThat(entries.get(0).getEntryType()).isEqualTo("CREDIT");
            assertThat(entries.get(1).getEntryType()).isEqualTo("DEBIT");
            assertThat(entries).allSatisfy(entry -> {
                assertThat(entry.getAmount()).isEqualByComparingTo("15000.0000");
                assertThat(entry.isRiskFlagged()).isTrue();
                assertThat(entry.getRiskReason()).isEqualTo("HIGH_VALUE_THRESHOLD_MYR_10000");
            });
        });
    }
}