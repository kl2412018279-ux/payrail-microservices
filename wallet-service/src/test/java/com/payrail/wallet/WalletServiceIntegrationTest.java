package com.payrail.wallet;

import static org.assertj.core.api.Assertions.assertThat;

import com.payrail.wallet.service.WalletService;
import com.payrail.wallet.web.WalletController.BalanceAdjustmentRequest;
import com.payrail.wallet.web.WalletController.CreateWalletRequest;
import com.payrail.wallet.web.WalletController.WalletResponse;
import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class WalletServiceIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("wallet_test_db")
            .withUsername("payrail")
            .withPassword("payrail_secret");

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private WalletService walletService;

    @Test
    void shouldDebitWalletAndIncrementOptimisticLockVersion() {
        ResponseEntity<WalletResponse> created = restTemplate.postForEntity(
                "/api/v1/wallets",
                new CreateWalletRequest("Nurul Aina", "MYR", new BigDecimal("1000.00")),
                WalletResponse.class);

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        UUID walletId = created.getBody().id();
        assertThat(created.getBody().version()).isEqualTo(0L);

        ResponseEntity<WalletResponse> debited = restTemplate.postForEntity(
                "/api/v1/wallets/" + walletId + "/debit",
                new BalanceAdjustmentRequest(new BigDecimal("275.50")),
                WalletResponse.class);

        assertThat(debited.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(debited.getBody().balance()).isEqualByComparingTo("724.5000");
        assertThat(debited.getBody().version()).isEqualTo(1L);
    }

    @Test
    void shouldRejectInsufficientFundsWithRfc7807ProblemDetail() {
        ResponseEntity<WalletResponse> created = restTemplate.postForEntity(
                "/api/v1/wallets",
                new CreateWalletRequest("Hafiz Zulkifli", "MYR", new BigDecimal("100.00")),
                WalletResponse.class);
        UUID walletId = created.getBody().id();

        ResponseEntity<ProblemDetail> error = restTemplate.postForEntity(
                "/api/v1/wallets/" + walletId + "/debit",
                new BalanceAdjustmentRequest(new BigDecimal("500.00")),
                ProblemDetail.class);

        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(error.getBody().getDetail()).contains("insufficient balance");
    }

    @Test
    void shouldPreventLostUpdatesUnderConcurrentDebits() throws Exception {
        UUID walletId = walletService.createWallet("Concurrent Tester", "MYR", new BigDecimal("1000.00")).getId();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger(0);

        Future<?> f1 = pool.submit(() -> {
            ready.countDown();
            start.await();
            walletService.debit(walletId, new BigDecimal("100.00"));
            successes.incrementAndGet();
            return null;
        });
        Future<?> f2 = pool.submit(() -> {
            ready.countDown();
            start.await();
            walletService.debit(walletId, new BigDecimal("100.00"));
            successes.incrementAndGet();
            return null;
        });

        ready.await();
        start.countDown();

        for (Future<?> f : new Future<?>[]{f1, f2}) {
            try {
                f.get();
            } catch (Exception ignored) {
                // Optimistic lock conflict expected on simultaneous update
            }
        }
        pool.shutdown();

        BigDecimal expectedBalance = new BigDecimal("1000.00")
                .subtract(new BigDecimal("100.00").multiply(BigDecimal.valueOf(successes.get())));
        assertThat(successes.get()).isBetween(1, 2);
        assertThat(walletService.getWallet(walletId).getBalance()).isEqualByComparingTo(expectedBalance);
    }
}