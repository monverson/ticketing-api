package com.ticketing.service;

import com.ticketing.entity.Role;
import com.ticketing.entity.User;
import com.ticketing.exception.ApiException;
import com.ticketing.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class JwtService {

    public static final String TYPE_CLAIM = "token_type";
    public static final String ACCESS = "access";
    public static final String REFRESH = "refresh";

    private final JwtEncoder encoder;
    private final JwtDecoder refreshDecoder;
    private final Duration accessTtl;
    private final Duration refreshTtl;

    public JwtService(JwtEncoder encoder, SecretKey jwtKey,
                      @Value("${app.jwt.access-ttl}") Duration accessTtl,
                      @Value("${app.jwt.refresh-ttl}") Duration refreshTtl) {
        this.encoder = encoder;
        // the decoder bean in SecurityConfig only accepts access tokens, so refresh tokens get their own
        this.refreshDecoder = NimbusJwtDecoder.withSecretKey(jwtKey).macAlgorithm(MacAlgorithm.HS256).build();
        this.accessTtl = accessTtl;
        this.refreshTtl = refreshTtl;
    }

    public String createAccessToken(User user) {
        List<String> roles = user.getRoles().stream().map(Role::name).sorted().toList();
        JwtClaimsSet claims = claims(user, accessTtl)
                .claim(TYPE_CLAIM, ACCESS)
                .claim("roles", roles)
                .claim("email", user.getEmail())
                .build();
        return encode(claims);
    }

    public String createRefreshToken(User user) {
        return encode(claims(user, refreshTtl).claim(TYPE_CLAIM, REFRESH).build());
    }

    /** Returns the user id the refresh token belongs to. */
    public UUID parseRefreshToken(String token) {
        try {
            Jwt jwt = refreshDecoder.decode(token);
            if (REFRESH.equals(jwt.getClaimAsString(TYPE_CLAIM))) {
                return UUID.fromString(jwt.getSubject());
            }
        } catch (JwtException | IllegalArgumentException e) {
            // expired, bad signature, not a JWT at all... the answer is the same
        }
        throw new ApiException(ErrorCode.INVALID_REFRESH_TOKEN);
    }

    public long getAccessTtlSeconds() {
        return accessTtl.toSeconds();
    }

    private JwtClaimsSet.Builder claims(User user, Duration ttl) {
        Instant now = Instant.now();
        return JwtClaimsSet.builder()
                .issuer("ticketing-api")
                .subject(user.getId().toString())
                .id(UUID.randomUUID().toString())
                .issuedAt(now)
                .expiresAt(now.plus(ttl));
    }

    private String encode(JwtClaimsSet claims) {
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
