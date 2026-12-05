package com.ticketing.repository;

import com.ticketing.entity.IdempotencyKey;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, Long> {

    Optional<IdempotencyKey> findByUserIdAndEndpointAndKey(UUID userId, String endpoint, String key);

    long deleteByCreatedAtBefore(Instant cutoff);
}
