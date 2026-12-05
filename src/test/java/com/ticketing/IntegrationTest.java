package com.ticketing;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketing.exception.ErrorCode;
import java.io.UnsupportedEncodingException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTest {

    protected static final String ADMIN = "admin@ticketing.local";
    protected static final String ORGANIZER_1 = "organizer1@ticketing.local";
    protected static final String ORGANIZER_2 = "organizer2@ticketing.local";
    protected static final String CUSTOMER_1 = "customer1@ticketing.local";
    protected static final String CUSTOMER_2 = "customer2@ticketing.local";

    @Autowired
    protected MockMvcTester mvc;

    @Autowired
    protected JsonMapper json;

    protected String tokenFor(String email) {
        String password = "Customer123!";
        if (email.startsWith("admin")) {
            password = "Admin123!";
        } else if (email.startsWith("organizer")) {
            password = "Organizer123!";
        }
        return login(email, password).get("accessToken").asString();
    }

    protected JsonNode login(String email, String password) {
        MvcTestResult result = post("/api/auth/login", null,
                "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password));
        assertThat(status(result)).isEqualTo(200);
        return body(result);
    }

    protected MvcTestResult send(HttpMethod method, String uri, String token, String jsonBody) {
        var request = mvc.method(method).uri(uri);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (jsonBody != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(jsonBody);
        }
        return request.exchange();
    }

    protected MvcTestResult get(String uri, String token) {
        return send(HttpMethod.GET, uri, token, null);
    }

    protected MvcTestResult post(String uri, String token, String jsonBody) {
        return send(HttpMethod.POST, uri, token, jsonBody);
    }

    protected MvcTestResult reserve(String token, UUID eventId, String idempotencyKey, int seats) {
        return mvc.post().uri("/api/events/{id}/reservations", eventId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"seats\":" + seats + "}")
                .exchange();
    }

    protected UUID publishedEvent(int capacity) {
        String organizer = tokenFor(ORGANIZER_1);
        UUID eventId = draftEvent(organizer, "Concert " + UUID.randomUUID(), capacity);
        assertThat(status(post("/api/events/" + eventId + "/publish", organizer, null))).isEqualTo(200);
        return eventId;
    }

    protected UUID draftEvent(String token, String title, int capacity) {
        MvcTestResult result = post("/api/events", token, eventJson(title, capacity));
        assertThat(status(result)).isEqualTo(201);
        return UUID.fromString(body(result).get("id").asString());
    }

    protected String eventJson(String title, int capacity) {
        Instant startsAt = Instant.now().plus(30, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        return eventJson(title, "Main Hall", startsAt, startsAt.plus(3, ChronoUnit.HOURS), capacity);
    }

    protected String eventJson(String title, String venue, Instant startsAt, Instant endsAt, int capacity) {
        return """
                {"title":"%s","venue":"%s","startsAt":"%s","endsAt":"%s","capacity":%d}
                """.formatted(title, venue, startsAt, endsAt, capacity);
    }

    protected int remainingSeats(UUID eventId) {
        return body(get("/api/events/" + eventId, tokenFor(ADMIN))).get("remainingSeats").asInt();
    }

    protected int status(MvcTestResult result) {
        return result.getResponse().getStatus();
    }

    protected JsonNode body(MvcTestResult result) {
        try {
            return json.readTree(result.getResponse().getContentAsString());
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    protected void assertError(MvcTestResult result, ErrorCode expected) {
        assertThat(status(result)).isEqualTo(expected.getStatus().value());
        JsonNode error = body(result);
        assertThat(error.get("code").asString()).isEqualTo(expected.name());
        assertThat(error.get("status").asInt()).isEqualTo(expected.getStatus().value());
        assertThat(error.get("message").asString()).isNotBlank();
    }
}
