package com.ticketing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ticketing.entity.Event;
import com.ticketing.entity.Reservation;
import com.ticketing.entity.ReservationStatus;
import com.ticketing.exception.ApiException;
import com.ticketing.exception.ErrorCode;
import com.ticketing.repository.EventRepository;
import com.ticketing.repository.ReservationRepository;
import com.ticketing.security.CurrentUser;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

@ExtendWith(MockitoExtension.class)
class ReservationServiceTest {

    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final UUID RESERVATION_ID = UUID.randomUUID();

    @Mock
    private ReservationRepository reservations;

    @Mock
    private EventRepository events;

    @Mock
    private IdempotencyService idempotencyService;

    @Mock
    private AuditService auditService;

    @InjectMocks
    private ReservationService service;

    private final CurrentUser customer = new CurrentUser(UUID.randomUUID(), false);
    private final CurrentUser organizer = new CurrentUser(UUID.randomUUID(), false);
    private Event event;

    @BeforeEach
    void setUp() {
        event = new Event();
        event.setOwnerId(organizer.id());
        event.setStartsAt(Instant.now().plusSeconds(3600));
        event.setCapacity(10);
        event.setPublished(true);
    }

    @Test
    void reserveFailsWhenTheSeatsDoNotFit() {
        when(events.findById(EVENT_ID)).thenReturn(Optional.of(event));
        when(events.reserveSeats(EVENT_ID, 3)).thenReturn(0);

        assertCode(() -> service.reserve(EVENT_ID, 3, "key", "hash", customer), ErrorCode.NOT_ENOUGH_SEATS);
        verify(reservations, never()).save(any());
    }

    @Test
    void reserveTreatsADraftAsNotFound() {
        event.setPublished(false);
        when(events.findById(EVENT_ID)).thenReturn(Optional.of(event));

        assertCode(() -> service.reserve(EVENT_ID, 1, "key", "hash", customer), ErrorCode.EVENT_NOT_FOUND);
        verify(events, never()).reserveSeats(any(), anyInt());
    }

    @Test
    void reserveFailsOnceTheEventHasStarted() {
        event.setStartsAt(Instant.now().minusSeconds(1));
        when(events.findById(EVENT_ID)).thenReturn(Optional.of(event));

        assertCode(() -> service.reserve(EVENT_ID, 1, "key", "hash", customer), ErrorCode.EVENT_ALREADY_STARTED);
        verify(events, never()).reserveSeats(any(), anyInt());
    }

    @Test
    void confirmIsANoOpTheSecondTime() {
        Reservation reservation = existingReservation();

        service.confirm(RESERVATION_ID, customer);
        service.confirm(RESERVATION_ID, customer);

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        verify(auditService, times(1)).log(customer.id(), "RESERVATION_CONFIRMED", "Reservation", RESERVATION_ID);
    }

    @Test
    void aCancelledReservationCannotBeConfirmed() {
        existingReservation().setStatus(ReservationStatus.CANCELLED);

        assertCode(() -> service.confirm(RESERVATION_ID, customer), ErrorCode.INVALID_RESERVATION_STATE);
    }

    @Test
    void cancelReleasesTheSeatsOnlyOnce() {
        Reservation reservation = existingReservation();

        service.cancel(RESERVATION_ID, customer);
        service.cancel(RESERVATION_ID, customer);

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
        verify(events, times(1)).releaseSeats(EVENT_ID, 2);
    }

    @Test
    void theEventOwnerMayConfirmButAStrangerMayNot() {
        Reservation reservation = existingReservation();
        CurrentUser stranger = new CurrentUser(UUID.randomUUID(), false);

        assertThatThrownBy(() -> service.confirm(RESERVATION_ID, stranger)).isInstanceOf(AccessDeniedException.class);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.PENDING);

        service.confirm(RESERVATION_ID, organizer);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
    }

    private Reservation existingReservation() {
        Reservation reservation = new Reservation(EVENT_ID, customer.id(), 2);
        when(reservations.findByIdForUpdate(RESERVATION_ID)).thenReturn(Optional.of(reservation));
        when(events.findById(EVENT_ID)).thenReturn(Optional.of(event));
        return reservation;
    }

    private void assertCode(Runnable call, ErrorCode expected) {
        assertThatThrownBy(call::run)
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getCode())
                .isEqualTo(expected);
    }
}
