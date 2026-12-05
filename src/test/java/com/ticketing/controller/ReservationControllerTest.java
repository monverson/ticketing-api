package com.ticketing.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketing.IntegrationTest;
import com.ticketing.entity.Event;
import com.ticketing.exception.ErrorCode;
import com.ticketing.repository.EventRepository;
import com.ticketing.repository.UserRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

class ReservationControllerTest extends IntegrationTest {

    @Autowired
    private EventRepository events;

    @Autowired
    private UserRepository users;

    @Test
    void customerReservesSeats() {
        UUID eventId = publishedEvent(10);

        MvcTestResult result = reserve(tokenFor(CUSTOMER_1), eventId, "first", 3);

        assertThat(status(result)).isEqualTo(201);
        JsonNode reservation = body(result);
        assertThat(reservation.get("status").asString()).isEqualTo("PENDING");
        assertThat(reservation.get("seats").asInt()).isEqualTo(3);
        assertThat(reservation.get("eventId").asString()).isEqualTo(eventId.toString());
        assertThat(result.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("false");
        assertThat(remainingSeats(eventId)).isEqualTo(7);
    }

    @Test
    void theIdempotencyKeyHeaderIsRequired() {
        UUID eventId = publishedEvent(10);

        MvcTestResult result = mvc.post().uri("/api/events/{id}/reservations", eventId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenFor(CUSTOMER_1))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"seats\":1}")
                .exchange();

        assertError(result, ErrorCode.VALIDATION_FAILED);
        assertThat(body(result).get("message").asString()).contains("Idempotency-Key");
        assertThat(remainingSeats(eventId)).isEqualTo(10);
    }

    @Test
    void seatsMustBeBetweenOneAndTen() {
        UUID eventId = publishedEvent(50);
        String customer = tokenFor(CUSTOMER_1);

        assertError(reserve(customer, eventId, "zero", 0), ErrorCode.VALIDATION_FAILED);
        assertError(reserve(customer, eventId, "eleven", 11), ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void theSameKeyReturnsTheSameReservation() {
        UUID eventId = publishedEvent(10);
        String customer = tokenFor(CUSTOMER_1);

        MvcTestResult first = reserve(customer, eventId, "retry-me", 2);
        MvcTestResult second = reserve(customer, eventId, "retry-me", 2);

        assertThat(status(second)).isEqualTo(201);
        assertThat(second.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(body(second)).isEqualTo(body(first));
        // the seats were only taken once
        assertThat(remainingSeats(eventId)).isEqualTo(8);
    }

    @Test
    void theSameKeyWithADifferentRequestIsRejected() {
        UUID eventId = publishedEvent(10);
        UUID otherEventId = publishedEvent(10);
        String customer = tokenFor(CUSTOMER_1);
        assertThat(status(reserve(customer, eventId, "reused", 2))).isEqualTo(201);

        assertError(reserve(customer, eventId, "reused", 3), ErrorCode.IDEMPOTENCY_KEY_REUSED);
        assertError(reserve(customer, otherEventId, "reused", 2), ErrorCode.IDEMPOTENCY_KEY_REUSED);
        assertThat(remainingSeats(eventId)).isEqualTo(8);
    }

    @Test
    void keysOfDifferentCustomersDoNotClash() {
        UUID eventId = publishedEvent(10);

        MvcTestResult first = reserve(tokenFor(CUSTOMER_1), eventId, "same-key", 1);
        MvcTestResult second = reserve(tokenFor(CUSTOMER_2), eventId, "same-key", 1);

        assertThat(status(second)).isEqualTo(201);
        assertThat(body(second).get("id")).isNotEqualTo(body(first).get("id"));
        assertThat(remainingSeats(eventId)).isEqualTo(8);
    }

    @Test
    void aSoldOutEventAnswers409AndTheKeyCanBeUsedAgainLater() {
        UUID eventId = publishedEvent(2);
        String customer1 = tokenFor(CUSTOMER_1);
        String customer2 = tokenFor(CUSTOMER_2);
        String reservationId = body(reserve(customer1, eventId, "takes-all", 2)).get("id").asString();

        assertError(reserve(customer2, eventId, "too-late", 1), ErrorCode.NOT_ENOUGH_SEATS);

        // nothing was stored for the failed request, so once seats are free the same key works
        post("/api/reservations/" + reservationId + "/cancel", customer1, null);
        assertThat(status(reserve(customer2, eventId, "too-late", 1))).isEqualTo(201);
    }

    @Test
    void draftsAndStartedEventsCannotBeReserved() {
        String customer = tokenFor(CUSTOMER_1);
        UUID draftId = draftEvent(tokenFor(ORGANIZER_1), "Still a draft", 10);
        UUID startedId = startedEvent();

        assertError(reserve(customer, draftId, "draft", 1), ErrorCode.EVENT_NOT_FOUND);
        assertError(reserve(customer, UUID.randomUUID(), "missing", 1), ErrorCode.EVENT_NOT_FOUND);
        assertError(reserve(customer, startedId, "started", 1), ErrorCode.EVENT_ALREADY_STARTED);
    }

    @Test
    void organizersCannotReserve() {
        UUID eventId = publishedEvent(10);

        assertError(reserve(tokenFor(ORGANIZER_1), eventId, "organizer", 1), ErrorCode.ACCESS_DENIED);
    }

    @Test
    void confirmMovesPendingToConfirmed() {
        UUID eventId = publishedEvent(10);
        String customer = tokenFor(CUSTOMER_1);
        String uri = "/api/reservations/" + newReservation(customer, eventId, 2) + "/confirm";

        MvcTestResult confirmed = post(uri, customer, null);

        assertThat(status(confirmed)).isEqualTo(200);
        assertThat(body(confirmed).get("status").asString()).isEqualTo("CONFIRMED");
        // doing it again changes nothing
        assertThat(status(post(uri, customer, null))).isEqualTo(200);
        assertThat(remainingSeats(eventId)).isEqualTo(8);
    }

    @Test
    void cancelGivesTheSeatsBackOnce() {
        UUID eventId = publishedEvent(10);
        String customer = tokenFor(CUSTOMER_1);
        String uri = "/api/reservations/" + newReservation(customer, eventId, 4);
        post(uri + "/confirm", customer, null);
        assertThat(remainingSeats(eventId)).isEqualTo(6);

        MvcTestResult cancelled = post(uri + "/cancel", customer, null);

        assertThat(body(cancelled).get("status").asString()).isEqualTo("CANCELLED");
        assertThat(remainingSeats(eventId)).isEqualTo(10);

        assertThat(status(post(uri + "/cancel", customer, null))).isEqualTo(200);
        assertThat(remainingSeats(eventId)).isEqualTo(10);
        assertError(post(uri + "/confirm", customer, null), ErrorCode.INVALID_RESERVATION_STATE);
    }

    @Test
    void onlyTheCustomerTheEventOwnerOrAnAdminCanTouchAReservation() {
        UUID eventId = publishedEvent(10);
        String uri = "/api/reservations/" + newReservation(tokenFor(CUSTOMER_1), eventId, 1);

        assertError(get(uri, tokenFor(CUSTOMER_2)), ErrorCode.ACCESS_DENIED);
        assertError(post(uri + "/confirm", tokenFor(CUSTOMER_2), null), ErrorCode.ACCESS_DENIED);
        assertError(post(uri + "/cancel", tokenFor(ORGANIZER_2), null), ErrorCode.ACCESS_DENIED);

        assertThat(status(get(uri, tokenFor(CUSTOMER_1)))).isEqualTo(200);
        assertThat(status(post(uri + "/confirm", tokenFor(ORGANIZER_1), null))).isEqualTo(200);
        assertThat(status(post(uri + "/cancel", tokenFor(ADMIN), null))).isEqualTo(200);
        assertError(get("/api/reservations/" + UUID.randomUUID(), tokenFor(ADMIN)), ErrorCode.RESERVATION_NOT_FOUND);
    }

    private String newReservation(String token, UUID eventId, int seats) {
        MvcTestResult result = reserve(token, eventId, UUID.randomUUID().toString(), seats);
        assertThat(status(result)).isEqualTo(201);
        return body(result).get("id").asString();
    }

    // the API doesn't allow creating an event in the past, so this one goes straight into the table
    private UUID startedEvent() {
        Event event = new Event();
        event.setOwnerId(users.findByEmail(ORGANIZER_1).orElseThrow().getId());
        event.setTitle("Already running");
        event.setVenue("Main Hall");
        event.setStartsAt(Instant.now().minusSeconds(600));
        event.setEndsAt(Instant.now().plusSeconds(3600));
        event.setCapacity(10);
        event.setPublished(true);
        return events.save(event).getId();
    }
}
