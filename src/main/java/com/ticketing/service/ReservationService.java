package com.ticketing.service;

import com.ticketing.dto.ReservationResponse;
import com.ticketing.entity.Event;
import com.ticketing.entity.IdempotencyKey;
import com.ticketing.entity.Reservation;
import com.ticketing.entity.ReservationStatus;
import com.ticketing.exception.ApiException;
import com.ticketing.exception.ErrorCode;
import com.ticketing.repository.EventRepository;
import com.ticketing.repository.ReservationRepository;
import com.ticketing.security.CurrentUser;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@Transactional
public class ReservationService {

    private final ReservationRepository reservations;
    private final EventRepository events;
    private final IdempotencyService idempotencyService;
    private final AuditService auditService;

    public ReservationService(ReservationRepository reservations, EventRepository events,
                              IdempotencyService idempotencyService, AuditService auditService) {
        this.reservations = reservations;
        this.events = events;
        this.idempotencyService = idempotencyService;
        this.auditService = auditService;
    }

    // Everything here is one transaction: the idempotency key, the seat counter, the reservation
    // and the audit row are committed together or not at all.
    public Reservation reserve(UUID eventId, int seats, String idempotencyKey, String requestHash, CurrentUser user) {
        IdempotencyKey key = idempotencyService.start(user.id(), idempotencyKey, requestHash);

        // drafts can't be booked, and we don't tell the caller that they exist
        Event event = events.findById(eventId)
                .filter(Event::isPublished)
                .orElseThrow(() -> new ApiException(ErrorCode.EVENT_NOT_FOUND));
        if (event.hasStarted()) {
            throw new ApiException(ErrorCode.EVENT_ALREADY_STARTED);
        }
        if (events.reserveSeats(eventId, seats) == 0) {
            throw new ApiException(ErrorCode.NOT_ENOUGH_SEATS);
        }

        Reservation reservation = reservations.save(new Reservation(eventId, user.id(), seats));
        idempotencyService.complete(key, ReservationResponse.from(reservation));
        auditService.log(user.id(), "RESERVATION_CREATED", "Reservation", reservation.getId());
        return reservation;
    }

    public Reservation confirm(UUID id, CurrentUser user) {
        Reservation reservation = lock(id);
        Event event = events.findById(reservation.getEventId()).orElseThrow();
        checkAccess(reservation, event, user);

        if (reservation.getStatus() == ReservationStatus.CONFIRMED) {
            return reservation;
        }
        if (reservation.getStatus() == ReservationStatus.CANCELLED) {
            throw new ApiException(ErrorCode.INVALID_RESERVATION_STATE);
        }
        if (event.hasStarted()) {
            throw new ApiException(ErrorCode.EVENT_ALREADY_STARTED);
        }

        reservation.setStatus(ReservationStatus.CONFIRMED);
        auditService.log(user.id(), "RESERVATION_CONFIRMED", "Reservation", id);
        return reservation;
    }

    public Reservation cancel(UUID id, CurrentUser user) {
        Reservation reservation = lock(id);
        Event event = events.findById(reservation.getEventId()).orElseThrow();
        checkAccess(reservation, event, user);

        if (reservation.getStatus() == ReservationStatus.CANCELLED) {
            return reservation;
        }

        reservation.setStatus(ReservationStatus.CANCELLED);
        events.releaseSeats(reservation.getEventId(), reservation.getSeats());
        auditService.log(user.id(), "RESERVATION_CANCELLED", "Reservation", id);
        return reservation;
    }

    @Transactional(readOnly = true)
    public Reservation get(UUID id, CurrentUser user) {
        Reservation reservation = reservations.findById(id)
                .orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
        Event event = events.findById(reservation.getEventId()).orElseThrow();
        checkAccess(reservation, event, user);
        return reservation;
    }

    private Reservation lock(UUID id) {
        return reservations.findByIdForUpdate(id)
                .orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
    }

    // the customer who made the reservation, the organizer of the event, or an admin
    private void checkAccess(Reservation reservation, Event event, CurrentUser user) {
        boolean allowed = user.admin()
                || reservation.getUserId().equals(user.id())
                || event.getOwnerId().equals(user.id());
        if (!allowed) {
            throw new AccessDeniedException("Not your reservation");
        }
    }
}
