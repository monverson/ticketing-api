package com.ticketing.service;

import com.ticketing.entity.AuditLog;
import com.ticketing.repository.AuditLogRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.UUID;

@Service
public class AuditService {

    private final AuditLogRepository auditLogs;

    public AuditService(AuditLogRepository auditLogs) {
        this.auditLogs = auditLogs;
    }

    @Transactional
    public void log(UUID actorId, String action, String resourceType, Object resourceId) {
        String ip = null;
        String userAgent = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            ip = request.getRemoteAddr();
            userAgent = truncate(request.getHeader("User-Agent"));
        }
        String id = resourceId == null ? null : truncate(resourceId.toString());
        auditLogs.save(new AuditLog(actorId, action, resourceType, id, ip, userAgent));
    }

    private String truncate(String value) {
        return value != null && value.length() > 255 ? value.substring(0, 255) : value;
    }

    public List<AuditLog> latest(int size) {
        return auditLogs.findAll(PageRequest.of(0, size, Sort.by(Sort.Direction.DESC, "id"))).getContent();
    }
}
