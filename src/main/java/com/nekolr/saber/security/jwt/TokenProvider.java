package com.nekolr.saber.security.jwt;

import io.jsonwebtoken.*;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.SecretKey;
import java.time.Duration;
import java.util.Date;
import java.util.UUID;

@Slf4j
@Component
public class TokenProvider {

    private final Duration period;
    private final SecretKey secretKey;

    public TokenProvider(
            @Value("${jwt.period}") Duration period,
            @Value("${jwt.secret:}") String base64Secret) {
        this.period = period;
        if (StringUtils.hasText(base64Secret)) {
            byte[] keyBytes = Decoders.BASE64.decode(base64Secret.trim());
            this.secretKey = Keys.hmacShaKeyFor(keyBytes);
        } else {
            this.secretKey = Jwts.SIG.HS256.key().build();
            log.warn("No jwt.secret configured; generated an ephemeral signing key. All active tokens will be invalidated on restart.");
        }
    }

    public String createToken(String username) {
        long now = System.currentTimeMillis();
        Date issuedAt = new Date(now);
        Date expireDate = new Date(now + period.toMillis());

        return Jwts.builder()
                .subject(username)
                .issuedAt(issuedAt)
                .signWith(secretKey, Jwts.SIG.HS256)
                .id(UUID.randomUUID().toString().replace("-", ""))
                .expiration(expireDate)
                .compact();
    }

    public Claims getClaims(String token) {
        try {
            return Jwts.parser()
                    .verifyWith(secretKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
        } catch (ExpiredJwtException e) {
            log.debug("Token has expired: {}", e.getMessage());
        } catch (UnsupportedJwtException e) {
            log.debug("Token format unsupported: {}", e.getMessage());
        } catch (MalformedJwtException e) {
            log.debug("Token malformed: {}", e.getMessage());
        } catch (SignatureException e) {
            log.warn("Token signature verification failed: {}", e.getMessage());
        } catch (IllegalArgumentException e) {
            log.debug("Illegal token argument: {}", e.getMessage());
        } catch (JwtException e) {
            log.warn("JWT validation failed: {}", e.getMessage());
        }
        return null;
    }
}
