# Stage 1: Build executable Spring Boot fat JAR with shared Maven cache
FROM maven:3.9.9-eclipse-temurin-21-alpine AS build
WORKDIR /workspace

ARG MAVEN_OPTS=""
ENV MAVEN_OPTS=${MAVEN_OPTS}

COPY pom.xml .
COPY api-gateway/pom.xml api-gateway/pom.xml
COPY wallet-service/pom.xml wallet-service/pom.xml
COPY payment-orchestrator/pom.xml payment-orchestrator/pom.xml
COPY ledger-audit-service/pom.xml ledger-audit-service/pom.xml

COPY ledger-audit-service/src ledger-audit-service/src
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -pl ledger-audit-service package spring-boot:repackage -Dmaven.test.skip=true

# Stage 2: Minimal non-root JRE runtime
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN addgroup -S payrail && adduser -S payrail -G payrail
COPY --from=build /workspace/ledger-audit-service/target/*.jar app.jar
RUN chown payrail:payrail app.jar

USER payrail
EXPOSE 8083

ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]