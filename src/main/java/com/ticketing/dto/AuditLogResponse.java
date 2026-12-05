package com.ticketing.dto;

import com.ticketing.entity.AuditLog;
import java.time.Instant;
import java.util.UUID;

public record AuditLogResponse(Long id, UUID actorId, String action, String resourceType, String resourceId,
                               String ip, String userAgent, Instant createdAt) {

    public static AuditLogResponse from(AuditLog log) {
        return new AuditLogResponse(log.getId(), log.getActorId(), log.getAction(), log.getResourceType(),
                log.getResourceId(), log.getIp(), log.getUserAgent(), log.getCreatedAt());
    }
}
