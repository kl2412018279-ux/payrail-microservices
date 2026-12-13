package com.payrail.gateway.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;

@Service
public class JwtTokenService {

    private final SecretKey secretKey;
    private final String issuer;
    private final long expirationSeconds;

    public JwtTokenService(
            SecretKey secretKey,
            @Value("${payrail.security.jwt.issuer}") String issuer,
            @Value("${payrail.security.jwt.expiration-seconds}") long expirationSeconds) {
        this.secretKey = secretKey;
        this.issuer = issuer;
        this.expirationSeconds = expirationSeconds;
    }

    public TokenResult generateToken(String subject, List<String> roles) {
        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(expirationSeconds);

        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(subject)
                .issuer(issuer)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(expiresAt))
                .claim("roles", roles)
                .build();

        try {
            SignedJWT signedJWT = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            signedJWT.sign(new MACSigner(secretKey));
            return new TokenResult(signedJWT.serialize(), "Bearer", expirationSeconds, subject, roles);
        } catch (JOSEException e) {
            throw new IllegalStateException("Failed to sign JWT token", e);
        }
    }

    public record TokenResult(
            String accessToken,
            String tokenType,
            long expiresIn,
            String subject,
            List<String> roles
    ) {}
}