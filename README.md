# PayRail — Idempotent Payment & Double-Entry Ledger Microservices

A distributed **Java 21 + Spring Boot 3.4** financial payment platform engineered around **database-per-service isolation**, **Redis-backed idempotency**, **Saga compensation**, the **Transactional Outbox** pattern, and **immutable double-entry bookkeeping** over **Apache Kafka (KRaft)**.

## System Architecture

```mermaid
flowchart LR
    Client([Client / Mobile App]) -->|X-Idempotency-Key| GW[API Gateway :8080<br/>Spring Cloud Gateway + Redis Rate Limiter]
    GW -->|/api/v1/wallets/**| WS[Wallet Service :8081<br/>JPA @Version Optimistic Locking]
    GW -->|/api/v1/payments/**| PO[Payment Orchestrator :8082<br/>Idempotency + Saga + Outbox]
    GW -->|/api/v1/ledger/**| LA[Ledger Audit Service :8083<br/>Double-Entry Bookkeeping + AML Flagging]

    WS --> PG1[(PostgreSQL: wallet_db)]
    PO --> RD[(Redis 7: Idempotency Cache & Locks)]
    PO --> PG2[(PostgreSQL: payment_db + outbox_events)]
    PO -->|Outbox Poller| KF[[Apache Kafka: payrail.payments.settled]]
    KF --> LA
    LA --> PG3[(PostgreSQL: ledger_db)]

