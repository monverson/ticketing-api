package com.ticketing.controller;

import com.ticketing.dto.ReservationRequest;
import com.ticketing.dto.ReservationResponse;
import com.ticketing.entity.Reservation;
import com.ticketing.exception.ApiException;
import com.ticketing.exception.ErrorCode;
import com.ticketing.security.CurrentUser;
import com.ticketing.service.IdempotencyService;
import com.ticketing.service.ReservationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api")
@Tag(name = "Reservations")
public class ReservationController {

    private final ReservationService reservationService;
    private final IdempotencyService idempotencyService;

    public ReservationController(ReservationService reservationService, IdempotencyService idempotencyService) {
        this.reservationService = reservationService;
        this.idempotencyService = idempotencyService;
    }

    @PostMapping("/events/{eventId}/reservations")
    @Operation(summary = "Reserve seats for a published event (customer, admin)",
            description = "Needs an Idempotency-Key header. Sending the same key again returns the first response "
                    + "with Idempotent-Replayed: true. The same key with a different request is rejected with 422.")
    public ResponseEntity<ReservationResponse> reserve(@PathVariable UUID eventId,
                                                       @RequestHeader("Idempotency-Key") String idempotencyKey,
                                                       @Valid @RequestBody ReservationRequest request,
                                                       @AuthenticationPrincipal Jwt jwt) {
        if (idempotencyKey.isBlank() || idempotencyKey.length() > 128) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Idempotency-Key must be between 1 and 128 characters");
        }
        CurrentUser user = CurrentUser.from(jwt);
        // the event id is part of the hash, so the same key on another event counts as a different request
        String requestHash = IdempotencyService.sha256(eventId + ":" + request.seats());

        Optional<ReservationResponse> stored = idempotencyService.findResponse(user.id(), idempotencyKey, requestHash);
        if (stored.isPresent()) {
            return created(stored.get(), true);
        }

        try {
            Reservation reservation = reservationService.reserve(
                    eventId, request.seats(), idempotencyKey, requestHash, user);
            return created(ReservationResponse.from(reservation), false);
        } catch (DataIntegrityViolationException e) {
            // the same key arrived twice at the same time and the other request won
            ReservationResponse first = idempotencyService.findResponse(user.id(), idempotencyKey, requestHash)
                    .orElseThrow(() -> new ApiException(ErrorCode.IDEMPOTENCY_KEY_IN_PROGRESS));
            return created(first, true);
        }
    }

    @PostMapping("/reservations/{id}/confirm")
    @Operation(summary = "Confirm a pending reservation")
    public ReservationResponse confirm(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return ReservationResponse.from(reservationService.confirm(id, CurrentUser.from(jwt)));
    }

    @PostMapping("/reservations/{id}/cancel")
    @Operation(summary = "Cancel a reservation and give the seats back")
    public ReservationResponse cancel(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return ReservationResponse.from(reservationService.cancel(id, CurrentUser.from(jwt)));
    }

    @GetMapping("/reservations/{id}")
    @Operation(summary = "Get a reservation")
    public ReservationResponse get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return ReservationResponse.from(reservationService.get(id, CurrentUser.from(jwt)));
    }

    private ResponseEntity<ReservationResponse> created(ReservationResponse body, boolean replayed) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("Idempotent-Replayed", String.valueOf(replayed))
                .body(body);
    }
}
