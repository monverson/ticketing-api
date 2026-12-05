package com.ticketing.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketing.IntegrationTest;
import com.ticketing.exception.ErrorCode;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@TestPropertySource(properties = {
        "app.rate-limit.enabled=true",
        "app.rate-limit.auth-per-minute=5",
        "app.rate-limit.reservations-per-minute=2"
})
class RateLimitTest extends IntegrationTest {

    @Test
    void loginIsLimitedPerIpAddress() {
        IntStream.range(0, 5).forEachOrdered(i ->
                assertThat(status(failedLogin("10.0.0.7"))).isEqualTo(401));

        MvcTestResult limited = failedLogin("10.0.0.7");

        assertError(limited, ErrorCode.RATE_LIMITED);
        assertThat(Integer.parseInt(limited.getResponse().getHeader(HttpHeaders.RETRY_AFTER))).isBetween(1, 60);
        assertThat(status(failedLogin("10.0.0.8"))).isEqualTo(401);
    }

    @Test
    void reservationsAreLimitedPerUser() {
        UUID eventId = publishedEvent(10);
        String customer1 = tokenFor(CUSTOMER_1);
        String customer2 = tokenFor(CUSTOMER_2);

        assertThat(status(reserve(customer1, eventId, "a", 1))).isEqualTo(201);
        assertThat(status(reserve(customer1, eventId, "b", 1))).isEqualTo(201);
        assertError(reserve(customer1, eventId, "c", 1), ErrorCode.RATE_LIMITED);

        assertThat(status(reserve(customer2, eventId, "a", 1))).isEqualTo(201);
    }

    private MvcTestResult failedLogin(String ip) {
        return mvc.post().uri("/api/auth/login")
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"customer1@ticketing.local\",\"password\":\"wrong\"}")
                .exchange();
    }
}
