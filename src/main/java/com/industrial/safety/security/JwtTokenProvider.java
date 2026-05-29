package com.industrial.safety.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.util.Date;
import java.util.Map;

/**
 * Utility service for JWT creation, parsing, and validation.
 *
 * <p>Uses JJWT 0.12.x API (builder-based, fluent DSL). The signing key
 * is derived from the Base64-encoded secret in {@code app.security.jwt.secret}.
 *
 * <p>In production, rotate this key regularly and consider using RS256 (RSA)
 * or ES256 (ECDSA) asymmetric algorithms so that token verification can
 * be performed without sharing the signing key.
 */
@Slf4j
@Component
public class JwtTokenProvider {

    private final SecretKey secretKey;
    private final long      expirationMs;
    private final String    issuer;

    public JwtTokenProvider(
        @Value("${app.security.jwt.secret}") String base64Secret,
        @Value("${app.security.jwt.expiration-ms:3600000}") long expirationMs,
        @Value("${app.security.jwt.issuer:industrial-safety-ecosystem}") String issuer
    ) {
        byte[] keyBytes = Decoders.BASE64.decode(base64Secret);
        this.secretKey  = Keys.hmacShaKeyFor(keyBytes);
        this.expirationMs = expirationMs;
        this.issuer     = issuer;
    }

    // ── Token Generation ───────────────────────────────────────────────────────

    /**
     * Generates a signed JWT access token with standard and custom claims.
     *
     * @param subject    the principal identifier (user ID or operator ID)
     * @param extraClaims additional custom claims (e.g., {@code zone}, {@code role})
     * @return compact, URL-safe JWT string
     */
    public String generateToken(String subject, Map<String, Object> extraClaims) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
            .issuer(issuer)
            .subject(subject)
            .claims(extraClaims)
            .issuedAt(new Date(now))
            .expiration(new Date(now + expirationMs))
            .signWith(secretKey)
            .compact();
    }

    // ── Token Validation ───────────────────────────────────────────────────────

    /**
     * Validates the JWT signature and expiry.
     *
     * @param token compact JWT string
     * @return true if the token is valid and not expired
     */
    public boolean isValid(String token) {
        try {
            parseAllClaims(token);
            return true;
        } catch (JwtException | IllegalArgumentException ex) {
            log.warn("Invalid JWT: {}", ex.getMessage());
            return false;
        }
    }

    /**
     * Extracts the {@code sub} (subject) claim from a validated token.
     *
     * @param token compact JWT string
     * @return the subject claim value
     */
    public String extractSubject(String token) {
        return parseAllClaims(token).getSubject();
    }

    // ── Private ────────────────────────────────────────────────────────────────

    private Claims parseAllClaims(String token) {
        return Jwts.parser()
            .verifyWith(secretKey)
            .build()
            .parseSignedClaims(token)
            .getPayload();
    }
}
