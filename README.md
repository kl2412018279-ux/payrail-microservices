# PayRail — Idempotent Payment & Double-Entry Ledger Microservices

[![PayRail CI](https://github.com/kl2412018279-ux/payrail-microservices/actions/workflows/ci.yml/badge.svg)](https://github.com/kl2412018279-ux/payrail-microservices/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-orange?logo=openjdk)
![Spring Boot 3.4](https://img.shields.io/badge/Spring%20Boot-3.4.3-brightgreen?logo=springboot)
![Apache Kafka](https://img.shields.io/badge/Apache%20Kafka-3.9%20KRaft-black?logo=apachekafka)
![Docker Compose](https://img.shields.io/badge/Docker-Compose%20Ready-2496ED?logo=docker)

A distributed **Java 21 + Spring Boot 3.4** financial payment platform engineered around **reactive JWT/RBAC edge security**, **database-per-service isolation**, **Redis-backed idempotency**, **Saga compensation**, the **Transactional Outbox** pattern, and **immutable double-entry bookkeeping** over **Apache Kafka (KRaft)**.

## System Architecture

```mermaid
flowchart LR
    Client([Client / Mobile App]) -->|Bearer JWT + X-Idempotency-Key| GW[API Gateway :8080<br/>WebFlux JWT RBAC + Redis Rate Limiter]
    GW -->|/api/v1/wallets/**<br/>ROLE_USER / ROLE_AUDITOR| WS[Wallet Service :8081<br/>JPA @Version Optimistic Locking]
    GW -->|/api/v1/payments/**<br/>ROLE_USER / ROLE_AUDITOR| PO[Payment Orchestrator :8082<br/>Idempotency + Saga + Outbox]
    GW -->|/api/v1/ledger/**<br/>ROLE_AUDITOR| LA[Ledger Audit Service :8083<br/>Double-Entry Bookkeeping + AML Flagging]

    WS --> PG1[(PostgreSQL: wallet_db)]
    PO --> RD[(Redis 7: Idempotency Cache & Locks)]
    PO --> PG2[(PostgreSQL: payment_db + outbox_events)]
    PO -->|Outbox Poller| KF[[Apache Kafka: payrail.payments.settled]]
    KF --> LA
    LA --> PG3[(PostgreSQL: ledger_db)]