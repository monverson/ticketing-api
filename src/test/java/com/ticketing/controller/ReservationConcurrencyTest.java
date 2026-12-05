package com.ticketing.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketing.IntegrationTest;
import com.ticketing.entity.Event;
import com.ticketing.entity.Reservation;
import com.ticketing.entity.ReservationStatus;
import com.ticketing.exception.ErrorCode;
import com.ticketing.repository.EventRepository;
import com.ticketing.repository.ReservationRepository;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Many threads hitting the API at the same moment. Not @Transactional: every request has to
 * commit on its own, otherwise there would be nothing to race on.
 */
class ReservationConcurrencyTest extends IntegrationTest {

    @Autowired
    private EventRepository events;

    @Autowired
    private ReservationRepository reservations;

    @Test
    void neverSellsMoreSeatsThanTheEventHas() throws Exception {
        int capacity = 10;
        int threads = 40;
        UUID eventId = publishedEvent(capacity);
        String customer = tokenFor(CUSTOMER_1);

        List<MvcTestResult> results = runTogether(threads, i -> reserve(customer, eventId, "oversell-" + i, 1));

        assertThat(results.stream().filter(r -> status(r) == 201)).hasSize(capacity);
        List<MvcTestResult> rejected = results.stream().filter(r -> status(r) != 201).toList();
        assertThat(rejected).hasSize(threads - capacity);
        rejected.forEach(r -> assertError(r, ErrorCode.NOT_ENOUGH_SEATS));

        assertThat(events.findById(eventId).orElseThrow().getReservedSeats()).isEqualTo(capacity);
        assertThat(activeSeats(eventId)).isEqualTo(capacity);
    }

    @Test
    void theSameIdempotencyKeyInParallelCreatesOneReservation() throws Exception {
        UUID eventId = publishedEvent(50);
        String customer = tokenFor(CUSTOMER_1);

        List<MvcTestResult> results = runTogether(12, i -> reserve(customer, eventId, "parallel-key", 2));

        // a caller either gets the reservation or is told that the first request is still running
        Set<String> reservationIds = new HashSet<>();
        for (MvcTestResult result : results) {
            if (status(result) == 201) {
                reservationIds.add(body(result).get("id").asString());
            } else {
                assertError(result, ErrorCode.IDEMPOTENCY_KEY_IN_PROGRESS);
            }
        }
        assertThat(reservationIds).hasSize(1);
        assertThat(events.findById(eventId).orElseThrow().getReservedSeats()).isEqualTo(2);
        assertThat(activeSeats(eventId)).isEqualTo(2);
    }

    @Test
    void cancellingInParallelReleasesTheSeatsOnce() throws Exception {
        UUID eventId = publishedEvent(10);
        String customer = tokenFor(CUSTOMER_1);
        String reservationId = body(reserve(customer, eventId, "to-cancel", 4)).get("id").asString();

        List<MvcTestResult> results = runTogether(8,
                i -> post("/api/reservations/" + reservationId + "/cancel", customer, null));

        assertThat(results).allMatch(r -> status(r) == 200);
        assertThat(events.findById(eventId).orElseThrow().getReservedSeats()).isZero();
    }

    @Test
    void loweringTheCapacityWhileSeatsAreTakenNeverOverbooks() throws Exception {
        UUID eventId = publishedEvent(20);
        String customer = tokenFor(CUSTOMER_1);
        String organizer = tokenFor(ORGANIZER_1);

        // 19 customers take one seat each while the organizer tries to shrink the event to 5 seats
        runTogether(20, i -> i == 0
                ? send(HttpMethod.PUT, "/api/events/" + eventId, organizer, eventJson("Smaller", 5))
                : reserve(customer, eventId, "shrink-" + i, 1));

        Event event = events.findById(eventId).orElseThrow();
        assertThat(event.getReservedSeats()).isLessThanOrEqualTo(event.getCapacity());
        assertThat(activeSeats(eventId)).isEqualTo(event.getReservedSeats());
    }

    /** Starts all tasks at the same moment and waits for them to finish. */
    private List<MvcTestResult> runTogether(int threads, IntFunction<MvcTestResult> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<MvcTestResult>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.apply(index);
                }));
            }
            start.countDown();

            List<MvcTestResult> results = new ArrayList<>();
            for (Future<MvcTestResult> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private int activeSeats(UUID eventId) {
        return reservations.findAll().stream()
                .filter(r -> r.getEventId().equals(eventId))
                .filter(r -> r.getStatus() != ReservationStatus.CANCELLED)
                .mapToInt(Reservation::getSeats)
                .sum();
    }
}
