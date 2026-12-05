package com.ticketing.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketing.IntegrationTest;
import com.ticketing.entity.AuditLog;
import com.ticketing.repository.AuditLogRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

class SecurityRulesTest extends IntegrationTest {

    private static final String SOME_ID = "8c2f1a52-5b0e-4a6e-9a55-0d3f6c1f2b11";

    @Autowired
    private AuditLogRepository auditLogs;

    @ParameterizedTest(name = "{0} {1} as {2} -> {3}")
    @CsvSource({
            "GET,  /api/events/public,                  anonymous,  200",
            "GET,  /actuator/health,                    anonymous,  200",
            "GET,  /v3/api-docs,                        anonymous,  200",
            "GET,  /api/events,                         anonymous,  401",
            "POST, /api/events,                         anonymous,  401",
            "GET,  /api/audit-logs,                     anonymous,  401",

            "POST, /api/events,                         customer1,  403",
            "PUT,  /api/events/" + SOME_ID + ",         customer1,  403",
            "POST, /api/events/" + SOME_ID + "/publish, customer1,  403",
            "POST, /api/events/" + SOME_ID + "/reservations, organizer1, 403",

            "GET,  /api/audit-logs,                     customer1,  403",
            "GET,  /api/audit-logs,                     organizer1, 403",
            "GET,  /api/audit-logs,                     admin,      200",
            "GET,  /actuator/metrics,                   customer1,  403",
            "GET,  /actuator/metrics,                   admin,      200",

            "GET,  /api/does-not-exist,                 customer1,  404",
            "DELETE, /api/events/" + SOME_ID + ",       admin,      405",
    })
    void accessRule(String method, String path, String who, int expectedStatus) {
        String token = who.equals("anonymous") ? null : tokenFor(who + "@ticketing.local");
        String body = method.equals("GET") || method.equals("DELETE") ? null : "{}";

        MvcTestResult result = send(HttpMethod.valueOf(method), path, token, body);

        assertThat(status(result)).isEqualTo(expectedStatus);
        if (expectedStatus >= 400) {
            assertThat(body(result).get("code").asString()).isNotBlank();
        }
    }

    @Test
    void theRoleIsCheckedBeforeTheBodyIsValidated() {
        assertThat(status(post("/api/events", tokenFor(ORGANIZER_1), "{}"))).isEqualTo(400);
        assertThat(status(post("/api/events", tokenFor(CUSTOMER_1), "{}"))).isEqualTo(403);
    }

    @Test
    void failedLoginsAndDeniedRequestsEndUpInTheAuditLog() {
        long before = auditLogs.count();

        post("/api/auth/login", null, "{\"email\":\"%s\",\"password\":\"wrong\"}".formatted(CUSTOMER_1));
        post("/api/events", tokenFor(CUSTOMER_1), eventJson("Not allowed", 10));

        assertThat(auditLogs.findAll().stream().filter(log -> log.getId() > before).map(AuditLog::getAction))
                .contains("LOGIN_FAILED", "LOGIN_SUCCEEDED", "ACCESS_DENIED");
    }
}
