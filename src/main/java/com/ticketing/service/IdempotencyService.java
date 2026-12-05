package com.ticketing.service;

import com.ticketing.dto.ReservationResponse;
import com.ticketing.entity.IdempotencyKey;
import com.ticketing.entity.IdempotencyStatus;
import com.ticketing.exception.ApiException;
import com.ticketing.exception.ErrorCode;
import com.ticketing.repository.IdempotencyKeyRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Service
public class IdempotencyService {

    public static final String RESERVE_ENDPOINT = "POST /api/events/{id}/reservations";

    private final IdempotencyKeyRepository keys;
    private final JsonMapper jsonMapper;
    private final Duration ttl;

    public IdempotencyService(IdempotencyKeyRepository keys, JsonMapper jsonMapper,
                              @Value("${app.idempotency.ttl}") Duration ttl) {
        this.keys = keys;
        this.jsonMapper = jsonMapper;
        this.ttl = ttl;
    }

    /** The response saved for this key, if the same request was already processed. */
    @Transactional
    public Optional<ReservationResponse> findResponse(UUID userId, String key, String requestHash) {
        IdempotencyKey existing = keys.findByUserIdAndEndpointAndKey(userId, RESERVE_ENDPOINT, key).orElse(null);
        if (existing == null) {
            return Optional.empty();
        }
        if (existing.isExpired()) {
            keys.delete(existing);
            return Optional.empty();
        }
        if (!existing.getRequestHash().equals(requestHash)) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
        }
        return Optional.of(jsonMapper.readValue(existing.getResponseBody(), ReservationResponse.class));
    }

    // start() and complete() are called from ReservationService.reserve and run in its transaction.
    // The insert is flushed right away: if another request with the same key is in flight, the
    // unique constraint (user_id, endpoint, idem_key) makes this one fail before any seat is taken.
    public IdempotencyKey start(UUID userId, String key, String requestHash) {
        return keys.saveAndFlush(new IdempotencyKey(userId, RESERVE_ENDPOINT, key, requestHash, ttl.toSeconds()));
    }

    public void complete(IdempotencyKey key, ReservationResponse response) {
        String body = jsonMapper.writeValueAsString(response);
        key.setResponseBody(body);
        key.setResponseHash(sha256(body));
        key.setStatus(IdempotencyStatus.COMPLETED);
    }

    @Scheduled(fixedDelay = 60 * 60 * 1000, initialDelay = 60 * 60 * 1000)
    @Transactional
    public void deleteExpiredKeys() {
        keys.deleteByCreatedAtBefore(Instant.now().minus(ttl));
    }

    public static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
