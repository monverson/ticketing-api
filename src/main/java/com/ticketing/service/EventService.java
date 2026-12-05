package com.ticketing.service;

import com.ticketing.dto.EventRequest;
import com.ticketing.entity.Event;
import com.ticketing.exception.ApiException;
import com.ticketing.exception.ErrorCode;
import com.ticketing.repository.EventRepository;
import com.ticketing.security.CurrentUser;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@Transactional
public class EventService {

    private static final Instant FAR_FUTURE = Instant.parse("9999-01-01T00:00:00Z");

    private final EventRepository events;
    private final AuditService auditService;

    public EventService(EventRepository events, AuditService auditService) {
        this.events = events;
        this.auditService = auditService;
    }

    public Event create(EventRequest request, CurrentUser user) {
        validateDates(request);

        Event event = new Event();
        event.setOwnerId(user.id());
        copyFields(request, event);
        events.save(event);

        auditService.log(user.id(), "EVENT_CREATED", "Event", event.getId());
        return event;
    }

    public Event update(UUID id, EventRequest request, CurrentUser user) {
        Event event = findEvent(id);
        checkOwner(event, user);
        if (event.hasStarted()) {
            throw new ApiException(ErrorCode.EVENT_ALREADY_STARTED);
        }
        validateDates(request);
        if (request.capacity() < event.getReservedSeats()) {
            throw new ApiException(ErrorCode.CAPACITY_BELOW_RESERVED);
        }

        copyFields(request, event);
        try {
            events.saveAndFlush(event);
        } catch (DataIntegrityViolationException e) {
            // a reservation came in after we read reserved_seats, the check constraint on the table caught it
            throw new ApiException(ErrorCode.CAPACITY_BELOW_RESERVED);
        }

        auditService.log(user.id(), "EVENT_UPDATED", "Event", id);
        return event;
    }

    public Event publish(UUID id, CurrentUser user) {
        Event event = findEvent(id);
        checkOwner(event, user);
        if (event.isPublished()) {
            return event;
        }
        if (event.hasStarted()) {
            throw new ApiException(ErrorCode.EVENT_ALREADY_STARTED);
        }

        event.setPublished(true);
        auditService.log(user.id(), "EVENT_PUBLISHED", "Event", id);
        return event;
    }

    @Transactional(readOnly = true)
    public Event get(UUID id, CurrentUser user) {
        Event event = findEvent(id);
        // somebody else's draft: answer as if it wasn't there
        if (!event.isPublished() && !isOwnerOrAdmin(event, user)) {
            throw new ApiException(ErrorCode.EVENT_NOT_FOUND);
        }
        return event;
    }

    // Published events plus the caller's own drafts. Admins see everything.
    @Transactional(readOnly = true)
    public List<Event> list(UUID ownerId, CurrentUser user, Pageable pageable) {
        if (ownerId == null) {
            return user.admin() ? events.findAll(pageable).getContent() : events.findVisibleTo(user.id(), pageable);
        }
        if (user.admin() || ownerId.equals(user.id())) {
            return events.findByOwnerId(ownerId, pageable);
        }
        return events.findByOwnerIdAndPublishedTrue(ownerId, pageable);
    }

    @Transactional(readOnly = true)
    public List<Event> searchPublished(Instant from, Instant to, String q, Pageable pageable) {
        Instant start = from != null ? from : Instant.EPOCH;
        Instant end = to != null ? to : FAR_FUTURE;
        String text = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        return events.searchPublished(start, end, "%" + text + "%", pageable);
    }

    private Event findEvent(UUID id) {
        return events.findById(id).orElseThrow(() -> new ApiException(ErrorCode.EVENT_NOT_FOUND));
    }

    private void checkOwner(Event event, CurrentUser user) {
        if (!isOwnerOrAdmin(event, user)) {
            throw new AccessDeniedException("Not the owner of this event");
        }
    }

    private boolean isOwnerOrAdmin(Event event, CurrentUser user) {
        return user.admin() || event.getOwnerId().equals(user.id());
    }

    private void validateDates(EventRequest request) {
        if (!request.startsAt().isAfter(Instant.now())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "startsAt: must be in the future");
        }
        if (!request.endsAt().isAfter(request.startsAt())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "endsAt: must be after startsAt");
        }
    }

    private void copyFields(EventRequest request, Event event) {
        event.setTitle(request.title().trim());
        event.setVenue(request.venue().trim());
        event.setStartsAt(request.startsAt());
        event.setEndsAt(request.endsAt());
        event.setCapacity(request.capacity());
    }
}
