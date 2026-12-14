package com.obsidiansecureshield.security;

import com.obsidiansecureshield.dto.TokenResponse;
import com.obsidiansecureshield.exception.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.stereotype.Service;

import javax.crypto.spec.SecretKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * Issues short-lived JWT access tokens and refresh tokens (HS256 for the demo;
 * swap NimbusJwtEncoder for a JWK source to use RS256 with Keycloak/Auth0).
 * Revoked token ids live in a {@link SharedStateStore}, so every instance sees
 * a logout. The store is per-process only in the default development setup.
 */
@Service
public class TokenService {

    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final Duration accessTtl;
    private final Duration refreshTtl;
    private final SharedStateStore stateStore;

    public TokenService(String base64Secret, String accessTtl, String refreshTtl) {
        this(base64Secret, accessTtl, refreshTtl, new InMemorySharedStateStore());
    }

    @Autowired
    public TokenService(@Value("${shield.jwt.secret}") String base64Secret,
                        @Value("${shield.jwt.access-ttl}") String accessTtl,
                        @Value("${shield.jwt.refresh-ttl}") String refreshTtl,
                        SharedStateStore stateStore) {
        this.stateStore = stateStore;
        byte[] keyBytes = Base64.getDecoder().decode(base64Secret);
        if (keyBytes.length < 32) {
            throw new IllegalStateException("shield.jwt.secret must be at least 256 bits");
        }
        SecretKeySpec key = new SecretKeySpec(keyBytes, "HmacSHA256");
        this.encoder = new NimbusJwtEncoder(new com.nimbusds.jose.jwk.source.ImmutableSecret<>(key));
        NimbusJwtDecoder nimbusDecoder = NimbusJwtDecoder.withSecretKey(key)
            .macAlgorithm(MacAlgorithm.HS256)
            .build();
        OAuth2TokenValidator<Jwt> defaultValidator = JwtValidators.createDefault();
        OAuth2TokenValidator<Jwt> revocationValidator = jwt -> {
            if (jwt.getId() != null && stateStore.exists(revokedKey(jwt.getId()))) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Token revoked", null));
            }
            return OAuth2TokenValidatorResult.success();
        };
        nimbusDecoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(defaultValidator, revocationValidator));
        this.decoder = nimbusDecoder;
        this.accessTtl = Duration.parse(accessTtl);
        this.refreshTtl = Duration.parse(refreshTtl);
    }

    public TokenResponse issue(String username, List<String> roles) {
        String accessToken = createToken(username, roles, TYPE_ACCESS, accessTtl);
        String refreshToken = createToken(username, roles, TYPE_REFRESH, refreshTtl);
        return new TokenResponse(accessToken, refreshToken, "Bearer", accessTtl.toSeconds());
    }

    public Jwt decodeRefreshToken(String refreshToken) {
        Jwt jwt;
        try {
            jwt = decoder.decode(refreshToken);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid refresh token");
        }
        if (!TYPE_REFRESH.equals(jwt.getClaimAsString("typ"))) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "A refresh token is required");
        }
        return jwt;
    }

    public JwtDecoder decoder() {
        return decoder;
    }

    public void revoke(String tokenId) {
        if (tokenId != null) {
            // Keep the entry longer than any token can live, then let the store drop it.
            stateStore.put(revokedKey(tokenId), "1", refreshTtl.plusDays(1));
        }
    }

    private static String revokedKey(String tokenId) {
        return "jwt:revoked:" + tokenId;
    }

    private String createToken(String username, List<String> roles, String type, Duration ttl) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
            .issuer("obsidian-secure-shield")
            .subject(username)
            .id(UUID.randomUUID().toString())
            .issuedAt(now)
            .expiresAt(now.plus(ttl))
            .claim("typ", type)
            .claim("roles", roles)
            .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
