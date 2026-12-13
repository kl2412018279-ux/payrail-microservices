package com.payrail.gateway;

import java.util.UUID;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.http.server.reactive.ServerHttpRequest;
import reactor.core.publisher.Mono;

@SpringBootApplication
public class ApiGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApiGatewayApplication.class, args);
    }

    @Bean
    public KeyResolver clientKeyResolver() {
        return exchange -> {
            String clientId = exchange.getRequest().getHeaders().getFirst("X-Client-Id");
            if (clientId != null && !clientId.isBlank()) {
                return Mono.just(clientId);
            }
            var remote = exchange.getRequest().getRemoteAddress();
            return Mono.just(remote != null ? remote.getAddress().getHostAddress() : "anonymous");
        };
    }

    @Bean
    public GlobalFilter correlationIdFilter() {
        return (exchange, chain) -> {
            String incoming = exchange.getRequest().getHeaders().getFirst("X-Correlation-Id");
            String correlationId = (incoming != null && !incoming.isBlank()) ? incoming : UUID.randomUUID().toString();
            ServerHttpRequest mutated = exchange.getRequest().mutate()
                    .header("X-Correlation-Id", correlationId)
                    .build();
            exchange.getResponse().getHeaders().add("X-Correlation-Id", correlationId);
            return chain.filter(exchange.mutate().request(mutated).build());
        };
    }
}