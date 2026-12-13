package com.payrail.gateway.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final JwtTokenService jwtTokenService;

    public AuthController(JwtTokenService jwtTokenService) {
        this.jwtTokenService = jwtTokenService;
    }

    @PostMapping("/token")
    public Mono<ResponseEntity<JwtTokenService.TokenResult>> issueToken(@Valid @RequestBody TokenRequest request) {
        String normalizedRole = (request.role() == null || request.role().isBlank())
                ? "USER"
                : request.role().toUpperCase();

        JwtTokenService.TokenResult token = jwtTokenService.generateToken(
                request.username().trim(),
                List.of(normalizedRole)
        );
        return Mono.just(ResponseEntity.ok(token));
    }

    public record TokenRequest(
            @NotBlank(message = "username is required")
            String username,

            @Pattern(regexp = "(?i)USER|AUDITOR", message = "role must be USER or AUDITOR")
            String role
    ) {}
}