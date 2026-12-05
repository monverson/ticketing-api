package com.ticketing.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketing.IntegrationTest;
import com.ticketing.exception.ErrorCode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

class EventControllerTest extends IntegrationTest {

    @Test
    void organizerCreatesADraft() {
        MvcTestResult result = post("/api/events", tokenFor(ORGANIZER_1), eventJson("Rock Night", 100));

        assertThat(status(result)).isEqualTo(201);
        JsonNode event = body(result);
        assertThat(event.get("title").asString()).isEqualTo("Rock Night");
        assertThat(event.get("published").asBoolean()).isFalse();
        assertThat(event.get("capacity").asInt()).isEqualTo(100);
        assertThat(event.get("remainingSeats").asInt()).isEqualTo(100);
    }

    @Test
    void createValidatesTheBody() {
        String organizer = tokenFor(ORGANIZER_1);

        MvcTestResult blank = post("/api/events", organizer, eventJson("", 0));
        assertError(blank, ErrorCode.VALIDATION_FAILED);
        assertThat(body(blank).get("message").asString()).contains("title").contains("capacity");

        Instant start = Instant.now().plus(5, ChronoUnit.DAYS);
        assertError(post("/api/events", organizer, eventJson("Backwards", "Hall", start, start.minusSeconds(60), 10)),
                ErrorCode.VALIDATION_FAILED);
        assertError(post("/api/events", organizer, "{not json"), ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void customerCannotCreateEvents() {
        assertError(post("/api/events", tokenFor(CUSTOMER_1), eventJson("Nope", 10)), ErrorCode.ACCESS_DENIED);
    }

    @Test
    void onlyTheOwnerOrAnAdminCanUpdate() {
        UUID eventId = draftEvent(tokenFor(ORGANIZER_1), "Before", 50);
        String uri = "/api/events/" + eventId;

        MvcTestResult byOwner = send(HttpMethod.PUT, uri, tokenFor(ORGANIZER_1), eventJson("After", 60));
        assertThat(status(byOwner)).isEqualTo(200);
        assertThat(body(byOwner).get("title").asString()).isEqualTo("After");
        assertThat(body(byOwner).get("capacity").asInt()).isEqualTo(60);

        assertError(send(HttpMethod.PUT, uri, tokenFor(ORGANIZER_2), eventJson("Hijacked", 60)),
                ErrorCode.ACCESS_DENIED);
        assertThat(status(send(HttpMethod.PUT, uri, tokenFor(ADMIN), eventJson("By admin", 60)))).isEqualTo(200);
    }

    @Test
    void onlyTheOwnerOrAnAdminCanPublish() {
        String owner = tokenFor(ORGANIZER_1);
        UUID eventId = draftEvent(owner, "To publish", 50);
        String uri = "/api/events/" + eventId + "/publish";

        assertError(post(uri, tokenFor(ORGANIZER_2), null), ErrorCode.ACCESS_DENIED);

        MvcTestResult published = post(uri, owner, null);
        assertThat(status(published)).isEqualTo(200);
        assertThat(body(published).get("published").asBoolean()).isTrue();
        assertThat(status(post(uri, owner, null))).isEqualTo(200);
    }

    @Test
    void aDraftIsOnlyVisibleToItsOwnerAndAdmins() {
        String title = "Secret " + UUID.randomUUID();
        Instant start = Instant.now().plus(1, ChronoUnit.DAYS);
        MvcTestResult created = post("/api/events", tokenFor(ORGANIZER_1),
                eventJson(title, "Main Hall", start, start.plusSeconds(3600), 50));
        String uri = "/api/events/" + body(created).get("id").asString();

        assertThat(status(get(uri, tokenFor(ORGANIZER_1)))).isEqualTo(200);
        assertThat(status(get(uri, tokenFor(ADMIN)))).isEqualTo(200);
        assertError(get(uri, tokenFor(ORGANIZER_2)), ErrorCode.EVENT_NOT_FOUND);
        assertError(get(uri, tokenFor(CUSTOMER_1)), ErrorCode.EVENT_NOT_FOUND);

        assertThat(titles(get("/api/events/public?q=" + title, null))).isEmpty();
        assertThat(titles(get("/api/events?size=100", tokenFor(CUSTOMER_1)))).doesNotContain(title);
        assertThat(titles(get("/api/events?size=100", tokenFor(ORGANIZER_1)))).contains(title);
    }

    @Test
    void listCanBeFilteredByOwner() {
        String organizer2 = tokenFor(ORGANIZER_2);
        String draft = "Draft " + UUID.randomUUID();
        String live = "Live " + UUID.randomUUID();
        draftEvent(organizer2, draft, 10);
        UUID liveId = draftEvent(organizer2, live, 10);
        post("/api/events/" + liveId + "/publish", organizer2, null);
        String ownerId = body(get("/api/events/" + liveId, organizer2)).get("ownerId").asString();
        String uri = "/api/events?size=100&ownerId=" + ownerId;

        assertThat(titles(get(uri, organizer2))).contains(draft, live);
        assertThat(titles(get(uri, tokenFor(ADMIN)))).contains(draft, live);
        assertThat(titles(get(uri, tokenFor(CUSTOMER_1)))).contains(live).doesNotContain(draft);
    }

    @Test
    void publicSearchFiltersByTextAndDate() {
        String organizer = tokenFor(ORGANIZER_1);
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Instant march = Instant.parse("2031-03-10T18:00:00Z");
        Instant june = Instant.parse("2031-06-10T18:00:00Z");
        publish(organizer, eventJson("Jazz " + tag, "Blue Hall", march, march.plusSeconds(3600), 10));
        publish(organizer, eventJson("Opera " + tag, "Jazz Cafe " + tag, june, june.plusSeconds(3600), 10));
        publish(organizer, eventJson("Football " + tag, "Stadium", june, june.plusSeconds(3600), 10));

        assertThat(titles(get("/api/events/public?q=jazz", null)))
                .contains("Jazz " + tag, "Opera " + tag).doesNotContain("Football " + tag);
        assertThat(titles(get("/api/events/public?q=" + tag + "&from=2031-05-01T00:00:00Z", null)))
                .containsExactlyInAnyOrder("Opera " + tag, "Football " + tag);
        assertThat(titles(get("/api/events/public?q=" + tag + "&to=2031-05-01T00:00:00Z", null)))
                .containsExactly("Jazz " + tag);
    }

    @Test
    void capacityCannotGoBelowTheSeatsAlreadyReserved() {
        UUID eventId = publishedEvent(10);
        assertThat(status(reserve(tokenFor(CUSTOMER_1), eventId, "k-" + eventId, 4))).isEqualTo(201);
        String uri = "/api/events/" + eventId;

        assertError(send(HttpMethod.PUT, uri, tokenFor(ORGANIZER_1), eventJson("Smaller", 3)),
                ErrorCode.CAPACITY_BELOW_RESERVED);

        MvcTestResult ok = send(HttpMethod.PUT, uri, tokenFor(ORGANIZER_1), eventJson("Smaller", 4));
        assertThat(status(ok)).isEqualTo(200);
        assertThat(remainingSeats(eventId)).isZero();
    }

    @Test
    void unknownOrMalformedIdsAreHandled() {
        String admin = tokenFor(ADMIN);

        assertError(get("/api/events/" + UUID.randomUUID(), admin), ErrorCode.EVENT_NOT_FOUND);
        assertError(get("/api/events/not-a-uuid", admin), ErrorCode.VALIDATION_FAILED);
        assertThat(status(get("/api/events?page=-1&size=100000", admin))).isEqualTo(200);
    }

    private void publish(String token, String eventJson) {
        MvcTestResult created = post("/api/events", token, eventJson);
        assertThat(status(created)).isEqualTo(201);
        post("/api/events/" + body(created).get("id").asString() + "/publish", token, null);
    }

    private List<String> titles(MvcTestResult result) {
        assertThat(status(result)).isEqualTo(200);
        List<String> titles = new ArrayList<>();
        for (JsonNode event : body(result)) {
            titles.add(event.get("title").asString());
        }
        return titles;
    }
}
